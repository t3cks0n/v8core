package com.v8core.app.engine

import android.util.Log

fun interface TokenBytesCallback {
    fun onTokenBytes(bytes: ByteArray)
}

fun interface DiffusionProgressCallback {
    fun onProgress(progress: Int)
}

object NativeBridge {
    private const val TAG = "v8core_bridge"

    private val libraryOrder = listOf(
        "c++_shared",
        "MNN",
        "MNN_Express",
        "MNNOpenCV",
        "llm",
        "diffusion",
        "v8core_jni"
    )

    val isLoaded: Boolean
    val loadError: String?

    init {
        var loaded = true
        var error: String? = null
        for (lib in libraryOrder) {
            try {
                System.loadLibrary(lib)
            } catch (t: Throwable) {
                loaded = false
                error = "Failed to load lib$lib.so: ${t.message}"
                Log.e(TAG, error, t)
                break
            }
        }
        if (loaded) {
            Log.i(TAG, "Loaded all ${libraryOrder.size} native libraries OK")
        }
        isLoaded = loaded
        loadError = error
    }

    external fun nativeLoadLlm(configPath: String, overrideJson: String): Boolean
    external fun nativeLlmSetConfig(overrideJson: String): Boolean
    external fun nativeUnloadAll()
    external fun nativeLlmReset()
    external fun nativeLlmStop()
    external fun nativeLlmLastTokenSummary(): String
    external fun nativeLlmGenerate(
        prompt: String,
        maxNewTokens: Int,
        callback: TokenBytesCallback
    ): LongArray

    external fun nativeLoadDiffusion(
        modelDir: String,
        modelType: Int,
        memoryMode: Int
    ): Boolean

    external fun nativeDiffusionSetSampler(samplerId: Int)

    external fun nativeDiffusionConfigure(
        samplerId: Int,
        cfgScale: Float,
        clipSkip: Int,
        negativePrompt: String,
        width: Int,
        height: Int
    )

    external fun nativeDiffusionRun(
        prompt: String,
        outputPath: String,
        steps: Int,
        seed: Int,
        callback: DiffusionProgressCallback
    ): Boolean

    external fun nativeDiffusionRunEx(
        prompt: String,
        mode: String,
        inputImagePath: String,
        outputPath: String,
        width: Int,
        height: Int,
        steps: Int,
        seed: Int,
        useCfg: Boolean,
        cfgScale: Float,
        callback: DiffusionProgressCallback
    ): Boolean
}
