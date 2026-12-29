#include <jni.h>
#include <android/log.h>

#include <atomic>
#include <cstring>
#include <mutex>
#include <ostream>
#include <streambuf>
#include <string>

#include <MNN/MNNForwardType.h>
#include <llm/llm.hpp>
#include <diffusion/diffusion.hpp>

#define LOG_TAG "v8core_jni"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

std::mutex g_engine_mutex;
std::atomic<bool> g_cancel{false};
MNN::Transformer::Llm* g_llm = nullptr;
MNN::DIFFUSION::Diffusion* g_diffusion = nullptr;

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
}

class TokenBytesStreamBuf final : public std::streambuf {
public:
    TokenBytesStreamBuf(JNIEnv* env, jobject callback, jmethodID method)
        : mEnv(env), mCallback(callback), mMethod(method) {}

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
    void emitBytes(const char* data, std::streamsize count) {
        if (!mCallback || !mMethod || count <= 0 || g_cancel.load(std::memory_order_acquire)) {
            return;
        }
        const jsize len = static_cast<jsize>(count);
        jbyteArray arr = mEnv->NewByteArray(len);
        if (!arr) {
            if (mEnv->ExceptionCheck()) {
                mEnv->ExceptionClear();
            }
            g_cancel.store(true, std::memory_order_release);
            return;
        }
        mEnv->SetByteArrayRegion(arr, 0, len, reinterpret_cast<const jbyte*>(data));
        mEnv->CallVoidMethod(mCallback, mMethod, arr);
        if (mEnv->ExceptionCheck()) {
            mEnv->ExceptionClear();
            g_cancel.store(true, std::memory_order_release);
        }
        mEnv->DeleteLocalRef(arr);
    }

    JNIEnv* mEnv;
    jobject mCallback;
    jmethodID mMethod;
};

jlongArray makeStatsArray(JNIEnv* env, jlong promptLen, jlong genLen, jlong prefillUs, jlong decodeUs, jlong cancelled) {
    jlongArray out = env->NewLongArray(5);
    if (!out) {
        return nullptr;
    }
    const jlong values[5] = {promptLen, genLen, prefillUs, decodeUs, cancelled};
    env->SetLongArrayRegion(out, 0, 5, values);
    return out;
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
        LOGE("nativeLoadLlm: load() failed");
        MNN::Transformer::Llm::destroy(llm);
        return JNI_FALSE;
    }
    g_llm = llm;
    LOGI("nativeLoadLlm: loaded %s", configPath.c_str());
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
        return makeStatsArray(env, 0, 0, 0, 0, 0);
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
            return makeStatsArray(env, 0, 0, 0, 0, 0);
        }
    }

    g_cancel.store(false, std::memory_order_release);
    const std::string prompt = jstringToStdString(env, jPrompt);
    const int limit = maxNewTokens < 0 ? 512 : static_cast<int>(maxNewTokens);

    TokenBytesStreamBuf buf(env, callback, onTokenBytes);
    std::ostream os(&buf);

    if (limit == 0) {
        g_llm->response(prompt, &os, "", 0);
    } else {
        g_llm->response(prompt, &os, "", 1);
        int generated = 1;
        while (generated < limit &&
               !g_cancel.load(std::memory_order_acquire) &&
               !g_llm->stoped()) {
            const auto* ctx = g_llm->getContext();
            if (!ctx || ctx->status != MNN::Transformer::LlmStatus::MAX_TOKENS_FINISHED) {
                break;
            }
            g_llm->generate(1);
            ++generated;
        }
    }

    const auto* ctx = g_llm->getContext();
    const jlong cancelled = g_cancel.load(std::memory_order_acquire) ? 1L : 0L;
    if (!ctx) {
        return makeStatsArray(env, 0, 0, 0, 0, cancelled);
    }
    return makeStatsArray(
        env,
        static_cast<jlong>(ctx->prompt_len),
        static_cast<jlong>(ctx->gen_seq_len),
        static_cast<jlong>(ctx->prefill_us),
        static_cast<jlong>(ctx->decode_us),
        cancelled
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
    LOGI("nativeLoadDiffusion: loaded %s", modelDir.c_str());
    return JNI_TRUE;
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
    if (!g_diffusion) {
        LOGE("nativeDiffusionRun: Diffusion not loaded");
        return JNI_FALSE;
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
            LOGE("nativeDiffusionRun: callback missing onProgress(int)");
            return JNI_FALSE;
        }
    }

    g_cancel.store(false, std::memory_order_release);
    const std::string prompt = jstringToStdString(env, jPrompt);
    const std::string outputPath = jstringToStdString(env, jOutputPath);

    auto progressLambda = [env, callback, onProgress](int progress) {
        if (!callback || !onProgress || g_cancel.load(std::memory_order_acquire)) {
            return;
        }
        env->CallVoidMethod(callback, onProgress, static_cast<jint>(progress));
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            g_cancel.store(true, std::memory_order_release);
        }
    };

    const bool ok = g_diffusion->run(
        prompt,
        outputPath,
        static_cast<int>(steps),
        static_cast<int>(seed),
        progressLambda
    );
    return ok ? JNI_TRUE : JNI_FALSE;
}

} // extern "C"
