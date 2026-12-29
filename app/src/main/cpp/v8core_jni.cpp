#include <jni.h>
#include <android/log.h>

#include <atomic>
#include <cstdio>
#include <cstring>
#include <mutex>
#include <ostream>
#include <streambuf>
#include <string>

#include <MNN/MNNForwardType.h>
#include <MNN/expr/ExprCreator.hpp>
#include <llm/llm.hpp>
#include <diffusion/diffusion.hpp>
#include <diffusion/sana_llm.hpp>

#define LOG_TAG "v8core_jni"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

std::mutex g_engine_mutex;
std::atomic<bool> g_cancel{false};
MNN::Transformer::Llm* g_llm = nullptr;
MNN::DIFFUSION::Diffusion* g_diffusion = nullptr;
int g_diffusion_type = -1;
std::string g_diffusion_dir;
std::string g_last_token_summary;

bool fileExists(const std::string& path) {
    FILE* f = std::fopen(path.c_str(), "rb");
    if (!f) {
        return false;
    }
    std::fclose(f);
    return true;
}

std::string jstringToStdString(JNIEnv* env, jstring jstr) {
    if (!jstr) {
        return {};
    }
    const char* chars = env->GetStringUTFChars(jstr, nullptr);
    if (!chars) {
        return {};
    }
    std::string result(chars);
    env->ReleaseStringUTFChars(jstr, chars);
    return result;
}

void unloadAllLocked() {
    g_cancel.store(true, std::memory_order_release);
    if (g_llm) {
        MNN::Transformer::Llm::destroy(g_llm);
        g_llm = nullptr;
    }
    if (g_diffusion) {
        delete g_diffusion;
        g_diffusion = nullptr;
    }
    g_diffusion_type = -1;
    g_diffusion_dir.clear();
}

int roundToMultiple32Clamped(int value) {
    if (value < 256) return 256;
    if (value > 2048) return 2048;
    const int rounded = (value / 32) * 32;
    return rounded < 256 ? 256 : rounded;
}

void emitProgress(JNIEnv* env, jobject callback, jmethodID onProgress, int progress) {
    if (!callback || !onProgress || g_cancel.load(std::memory_order_acquire)) {
        return;
    }
    env->CallVoidMethod(callback, onProgress, static_cast<jint>(progress));
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        g_cancel.store(true, std::memory_order_release);
    }
}

class TokenBytesStreamBuf final : public std::streambuf {
public:
    TokenBytesStreamBuf(
        JNIEnv* env,
        jobject callback,
        jmethodID method,
        const MNN::Transformer::LlmContext* ctx)
        : mEnv(env), mCallback(callback), mMethod(method), mCtx(ctx) {}

protected:
    std::streamsize xsputn(const char* s, std::streamsize count) override {
        if (count > 0) {
            emitBytes(s, count);
        }
        return count;
    }

    int_type overflow(int_type ch) override {
        if (ch != traits_type::eof()) {
            const char c = traits_type::to_char_type(ch);
            emitBytes(&c, 1);
        }
        return ch;
    }

private:
    void markUserCancel() {
        g_cancel.store(true, std::memory_order_release);
        if (mCtx) {
            const_cast<MNN::Transformer::LlmContext*>(mCtx)->status =
                MNN::Transformer::LlmStatus::USER_CANCEL;
        }
    }

    void emitBytes(const char* data, std::streamsize count) {
        if (g_cancel.load(std::memory_order_acquire)) {
            markUserCancel();
            return;
        }
        if (!mCallback || !mMethod || count <= 0) {
            return;
        }
        const jsize len = static_cast<jsize>(count);
        jbyteArray arr = mEnv->NewByteArray(len);
        if (!arr) {
            if (mEnv->ExceptionCheck()) {
                mEnv->ExceptionClear();
            }
            markUserCancel();
            return;
        }
        mEnv->SetByteArrayRegion(arr, 0, len, reinterpret_cast<const jbyte*>(data));
        mEnv->CallVoidMethod(mCallback, mMethod, arr);
        if (mEnv->ExceptionCheck()) {
            mEnv->ExceptionClear();
            markUserCancel();
        } else if (g_cancel.load(std::memory_order_acquire)) {
            markUserCancel();
        }
        mEnv->DeleteLocalRef(arr);
    }

    JNIEnv* mEnv;
    jobject mCallback;
    jmethodID mMethod;
    const MNN::Transformer::LlmContext* mCtx;
};

jlongArray makeStatsArray(
    JNIEnv* env,
    jlong promptLen,
    jlong genLen,
    jlong prefillUs,
    jlong decodeUs,
    jlong sampleUs,
    jlong cancelled,
    jlong stopReason) {
    jlongArray out = env->NewLongArray(7);
    if (!out) {
        return nullptr;
    }
    const jlong values[7] = {promptLen, genLen, prefillUs, decodeUs, sampleUs, cancelled, stopReason};
    env->SetLongArrayRegion(out, 0, 7, values);
    return out;
}

bool runDiffusionInternal(
    JNIEnv* env,
    const std::string& prompt,
    const std::string& mode,
    const std::string& inputImagePath,
    const std::string& outputPath,
    int width,
    int height,
    int steps,
    int seed,
    bool useCfg,
    float cfgScale,
    jobject callback) {
    if (!g_diffusion) {
        LOGE("runDiffusionInternal: Diffusion not loaded");
        return false;
    }

    jmethodID onProgress = nullptr;
    if (callback) {
        jclass cls = env->GetObjectClass(callback);
        if (cls) {
            onProgress = env->GetMethodID(cls, "onProgress", "(I)V");
            env->DeleteLocalRef(cls);
        }
        if (!onProgress) {
            if (env->ExceptionCheck()) {
                env->ExceptionClear();
            }
            LOGE("runDiffusionInternal: callback missing onProgress(int)");
            return false;
        }
    }

    g_cancel.store(false, std::memory_order_release);

    auto progressLambda = [env, callback, onProgress](int progress) {
        emitProgress(env, callback, onProgress, progress);
    };

    if (g_diffusion_type == MNN::DIFFUSION::SANA_DIFFUSION) {
        const std::string llmDir = g_diffusion_dir + "/llm";
        if (!fileExists(llmDir + "/config.json") || !fileExists(llmDir + "/meta_queries.mnn")) {
            LOGE("SANA requires %s/config.json and meta_queries.mnn", llmDir.c_str());
            return false;
        }

        emitProgress(env, callback, onProgress, 5);

        MNN::Express::VARP materializedEmbeds;
        {
            MNN::DIFFUSION::SanaLlm sanaLlm(llmDir);
            auto rawOut = sanaLlm.process(prompt, useCfg, "");
            if (rawOut.get() == nullptr) {
                LOGE("SanaLlm::process returned null");
                return false;
            }
            auto info = rawOut->getInfo();
            auto data = rawOut->readMap<float>();
            if (!info || !data) {
                LOGE("SanaLlm output tensor could not be mapped");
                return false;
            }
            // Materialize before SanaLlm is destroyed to reclaim Qwen3-0.6B RAM on 32-bit.
            materializedEmbeds = MNN::Express::_Const(data, info->dim, MNN::Express::NCHW, info->type);
        }

        emitProgress(env, callback, onProgress, 25);

        const int safeW = roundToMultiple32Clamped(width);
        const int safeH = roundToMultiple32Clamped(height);
        // sana_diffusion.cpp divides by (num_inference_steps - 1), so enforce >= 2.
        const int safeSteps = steps < 2 ? 2 : (steps > 50 ? 50 : steps);
        const std::string safeMode = (mode == "img2img" || mode == "image_edit") ? "img2img" : "text2img";

        const bool ok = g_diffusion->run(
            materializedEmbeds,
            safeMode,
            inputImagePath,
            outputPath,
            safeW,
            safeH,
            safeSteps,
            seed,
            useCfg,
            cfgScale,
            progressLambda
        );
        if (ok) {
            emitProgress(env, callback, onProgress, 100);
        }
        return ok;
    }

    const int safeSteps = steps < 1 ? 1 : (steps > 50 ? 50 : steps);
    return g_diffusion->run(prompt, outputPath, safeSteps, seed, progressLambda);
}

} // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_v8core_app_engine_NativeBridge_nativeLoadLlm(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring jConfigPath,
    jstring jOverrideJson) {
    g_cancel.store(true, std::memory_order_release);
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    unloadAllLocked();
    g_cancel.store(false, std::memory_order_release);

    const std::string configPath = jstringToStdString(env, jConfigPath);
    const std::string overrideJson = jstringToStdString(env, jOverrideJson);
    if (configPath.empty()) {
        LOGE("nativeLoadLlm: empty configPath");
        return JNI_FALSE;
    }

    MNN::Transformer::Llm* llm = MNN::Transformer::Llm::createLLM(configPath);
    if (!llm) {
        LOGE("nativeLoadLlm: createLLM failed for %s", configPath.c_str());
        return JNI_FALSE;
    }
    if (!overrideJson.empty()) {
        if (!llm->set_config(overrideJson)) {
            LOGE("nativeLoadLlm: set_config returned false");
        }
    }
    if (!llm->load()) {
        const std::string llmLog = llm->getLog();
        LOGE("nativeLoadLlm: load() failed for %s | log=%s", configPath.c_str(), llmLog.c_str());
        MNN::Transformer::Llm::destroy(llm);
        return JNI_FALSE;
    }
    g_llm = llm;
    const std::string dumped = llm->dump_config();
    LOGI("nativeLoadLlm: loaded %s | cfg=%.500s", configPath.c_str(), dumped.c_str());
    const std::string llmLog = llm->getLog();
    if (!llmLog.empty()) {
        LOGI("nativeLoadLlm: log=%.500s", llmLog.c_str());
    }
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_v8core_app_engine_NativeBridge_nativeUnloadAll(
    JNIEnv* /*env*/,
    jobject /*thiz*/) {
    g_cancel.store(true, std::memory_order_release);
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    unloadAllLocked();
    LOGI("nativeUnloadAll: complete");
}

JNIEXPORT void JNICALL
Java_com_v8core_app_engine_NativeBridge_nativeLlmReset(
    JNIEnv* /*env*/,
    jobject /*thiz*/) {
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    if (g_llm) {
        g_llm->reset();
    }
}

JNIEXPORT jboolean JNICALL
Java_com_v8core_app_engine_NativeBridge_nativeLlmSetConfig(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring jOverrideJson) {
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    if (!g_llm) {
        return JNI_FALSE;
    }
    const std::string overrideJson = jstringToStdString(env, jOverrideJson);
    if (overrideJson.empty()) {
        return JNI_FALSE;
    }
    return g_llm->set_config(overrideJson) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_v8core_app_engine_NativeBridge_nativeLlmLastTokenSummary(
    JNIEnv* env,
    jobject /*thiz*/) {
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    return env->NewStringUTF(g_last_token_summary.c_str());
}

JNIEXPORT void JNICALL
Java_com_v8core_app_engine_NativeBridge_nativeLlmStop(
    JNIEnv* /*env*/,
    jobject /*thiz*/) {
    g_cancel.store(true, std::memory_order_release);
}

JNIEXPORT jlongArray JNICALL
Java_com_v8core_app_engine_NativeBridge_nativeLlmGenerate(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring jPrompt,
    jint maxNewTokens,
    jobject callback) {
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    if (!g_llm) {
        LOGE("nativeLlmGenerate: LLM not loaded");
        return makeStatsArray(env, 0, 0, 0, 0, 0, 0, 3);
    }

    jmethodID onTokenBytes = nullptr;
    if (callback) {
        jclass cls = env->GetObjectClass(callback);
        if (cls) {
            onTokenBytes = env->GetMethodID(cls, "onTokenBytes", "([B)V");
            env->DeleteLocalRef(cls);
        }
        if (!onTokenBytes) {
            if (env->ExceptionCheck()) {
                env->ExceptionClear();
            }
            LOGE("nativeLlmGenerate: callback missing onTokenBytes(byte[])");
            return makeStatsArray(env, 0, 0, 0, 0, 0, 0, 3);
        }
    }

    g_cancel.store(false, std::memory_order_release);
    const std::string prompt = jstringToStdString(env, jPrompt);
    const int limit = maxNewTokens < 0 ? 512 : static_cast<int>(maxNewTokens);

    TokenBytesStreamBuf buf(env, callback, onTokenBytes, g_llm->getContext());
    std::ostream os(&buf);

    // Continuous response() avoids per-token generate(1) saveCheckpoint/re-entry overhead.
    // Mid-stream cancellation sets mContext->status = USER_CANCEL on this decode thread
    // inside TokenBytesStreamBuf, causing forwardVec() to abort immediately.
    g_llm->response(prompt, &os, "", limit);

    const auto* ctx = g_llm->getContext();
    const bool cancelledFlag = g_cancel.load(std::memory_order_acquire);
    const jlong cancelled = cancelledFlag ? 1L : 0L;
    if (!ctx) {
        return makeStatsArray(env, 0, 0, 0, 0, 0, cancelled, cancelledFlag ? 2L : 3L);
    }
    jlong stopReason = 3L;
    if (cancelledFlag || ctx->status == MNN::Transformer::LlmStatus::USER_CANCEL) {
        stopReason = 2L;
    } else if (ctx->status == MNN::Transformer::LlmStatus::NORMAL_FINISHED) {
        stopReason = 0L;
    } else if (ctx->status == MNN::Transformer::LlmStatus::MAX_TOKENS_FINISHED) {
        stopReason = 1L;
    }
    std::string tokPreview;
    g_last_token_summary.clear();
    const size_t nPreview = ctx->output_tokens.size() < 3 ? ctx->output_tokens.size() : 3;
    for (size_t i = 0; i < nPreview; ++i) {
        const int tid = ctx->output_tokens[i];
        const std::string dec = g_llm->tokenizer_decode(tid);
        tokPreview += std::to_string(tid) + "(\"" + dec + "\") ";
        if (i == 0) {
            g_last_token_summary = "tok0=" + std::to_string(tid) + " " + dec;
        }
    }
    std::string renderedPreview;
    std::string idsPreview;
    if (ctx->gen_seq_len <= 1 || stopReason == 3L) {
        const std::string rendered = g_llm->apply_chat_template(prompt);
        for (char c : rendered) {
            renderedPreview += (c == '\n') ? "\\n" : std::string(1, c);
            if (renderedPreview.size() > 240) break;
        }
        const auto encIds = g_llm->tokenizer_encode(rendered, false);
        const size_t maxIds = encIds.size() < 28 ? encIds.size() : 28;
        for (size_t i = 0; i < maxIds; ++i) {
            if (i > 0) idsPreview += ",";
            idsPreview += std::to_string(encIds[i]);
        }
        LOGI("nativeLlmDiag: rendered=\"%s\" ids=[%s] (total=%zu)",
             renderedPreview.c_str(), idsPreview.c_str(), encIds.size());
        const auto outs = g_llm->getOutputs();
        if (!outs.empty() && outs[0].get() != nullptr) {
            const auto* info = outs[0]->getInfo();
            const float* lp = outs[0]->readMap<float>();
            if (info && lp && info->size > 0 && !info->dim.empty()) {
                const int vocab = info->dim.back();
                const int offset = (info->size >= vocab) ? (info->size - vocab) : 0;
                const float* row = lp + offset;
                int nanCount = 0;
                float minV = 1e30f, maxV = -1e30f;
                int bestIds[3] = {-1, -1, -1};
                float bestVals[3] = {-1e30f, -1e30f, -1e30f};
                for (int v = 0; v < vocab; ++v) {
                    const float x = row[v];
                    if (x != x) { ++nanCount; continue; }
                    if (x < minV) minV = x;
                    if (x > maxV) maxV = x;
                    if (x > bestVals[0]) {
                        bestVals[2] = bestVals[1]; bestIds[2] = bestIds[1];
                        bestVals[1] = bestVals[0]; bestIds[1] = bestIds[0];
                        bestVals[0] = x; bestIds[0] = v;
                    } else if (x > bestVals[1]) {
                        bestVals[2] = bestVals[1]; bestIds[2] = bestIds[1];
                        bestVals[1] = x; bestIds[1] = v;
                    } else if (x > bestVals[2]) {
                        bestVals[2] = x; bestIds[2] = v;
                    }
                }
                LOGI("nativeLlmLogits: vocab=%d nans=%d min=%.3f max=%.3f top3=[%d:%.3f, %d:%.3f, %d:%.3f]",
                     vocab, nanCount, minV, maxV,
                     bestIds[0], bestVals[0], bestIds[1], bestVals[1], bestIds[2], bestVals[2]);
            }
        }
    }
    LOGI("nativeLlmGenerate: status=%d stop=%lld prompt=%d gen=%d prefillUs=%lld decodeUs=%lld toks=[%s]",
         static_cast<int>(ctx->status),
         static_cast<long long>(stopReason),
         ctx->prompt_len,
         ctx->gen_seq_len,
         static_cast<long long>(ctx->prefill_us),
         static_cast<long long>(ctx->decode_us),
         tokPreview.c_str());
    const std::string llmLog = g_llm->getLog();
    if (!llmLog.empty()) {
        LOGE("nativeLlmGenerate: llmLog=%.500s", llmLog.c_str());
    }
    return makeStatsArray(
        env,
        static_cast<jlong>(ctx->prompt_len),
        static_cast<jlong>(ctx->gen_seq_len),
        static_cast<jlong>(ctx->prefill_us),
        static_cast<jlong>(ctx->decode_us),
        static_cast<jlong>(ctx->sample_us),
        cancelled,
        stopReason
    );
}

JNIEXPORT jboolean JNICALL
Java_com_v8core_app_engine_NativeBridge_nativeLoadDiffusion(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring jModelDir,
    jint modelType,
    jint memoryMode) {
    g_cancel.store(true, std::memory_order_release);
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    unloadAllLocked();
    g_cancel.store(false, std::memory_order_release);

    const std::string modelDir = jstringToStdString(env, jModelDir);
    if (modelDir.empty()) {
        LOGE("nativeLoadDiffusion: empty modelDir");
        return JNI_FALSE;
    }

    const auto type = static_cast<MNN::DIFFUSION::DiffusionModelType>(modelType);
    MNN::DIFFUSION::Diffusion* diffusion = MNN::DIFFUSION::Diffusion::createDiffusion(
        modelDir, type, MNN_FORWARD_CPU, static_cast<int>(memoryMode)
    );
    if (!diffusion) {
        LOGE("nativeLoadDiffusion: createDiffusion failed for %s", modelDir.c_str());
        return JNI_FALSE;
    }
    if (!diffusion->load()) {
        LOGE("nativeLoadDiffusion: load() failed");
        delete diffusion;
        return JNI_FALSE;
    }
    g_diffusion = diffusion;
    g_diffusion_type = static_cast<int>(modelType);
    g_diffusion_dir = modelDir;
    LOGI("nativeLoadDiffusion: loaded %s (type=%d mem=%d)", modelDir.c_str(), g_diffusion_type, static_cast<int>(memoryMode));
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_v8core_app_engine_NativeBridge_nativeDiffusionSetSampler(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jint samplerId) {
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    if (g_diffusion) {
        g_diffusion->setSampler(static_cast<int>(samplerId));
    }
}

JNIEXPORT void JNICALL
Java_com_v8core_app_engine_NativeBridge_nativeDiffusionConfigure(
    JNIEnv* env,
    jobject /*thiz*/,
    jint samplerId,
    jfloat cfgScale,
    jint clipSkip,
    jstring jNegativePrompt,
    jint width,
    jint height) {
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    if (g_diffusion) {
        g_diffusion->setSampler(static_cast<int>(samplerId));
        g_diffusion->setCfgScale(static_cast<float>(cfgScale));
        g_diffusion->setClipSkip(static_cast<int>(clipSkip));
        g_diffusion->setNegativePrompt(jstringToStdString(env, jNegativePrompt));
        g_diffusion->setResolution(static_cast<int>(width), static_cast<int>(height));
    }
}

JNIEXPORT jboolean JNICALL
Java_com_v8core_app_engine_NativeBridge_nativeDiffusionRun(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring jPrompt,
    jstring jOutputPath,
    jint steps,
    jint seed,
    jobject callback) {
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    const bool ok = runDiffusionInternal(
        env,
        jstringToStdString(env, jPrompt),
        "text2img",
        "",
        jstringToStdString(env, jOutputPath),
        512,
        512,
        static_cast<int>(steps),
        static_cast<int>(seed),
        false,
        4.5f,
        callback
    );
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_v8core_app_engine_NativeBridge_nativeDiffusionRunEx(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring jPrompt,
    jstring jMode,
    jstring jInputImagePath,
    jstring jOutputPath,
    jint width,
    jint height,
    jint steps,
    jint seed,
    jboolean useCfg,
    jfloat cfgScale,
    jobject callback) {
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    const bool ok = runDiffusionInternal(
        env,
        jstringToStdString(env, jPrompt),
        jstringToStdString(env, jMode),
        jstringToStdString(env, jInputImagePath),
        jstringToStdString(env, jOutputPath),
        static_cast<int>(width),
        static_cast<int>(height),
        static_cast<int>(steps),
        static_cast<int>(seed),
        useCfg == JNI_TRUE,
        static_cast<float>(cfgScale),
        callback
    );
    return ok ? JNI_TRUE : JNI_FALSE;
}

} // extern "C"
