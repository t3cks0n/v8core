package com.v8core.app.engine

fun interface TokenBytesCallback {
    fun onTokenBytes(bytes: ByteArray)
}

fun interface DiffusionProgressCallback {
    fun onProgress(progress: Int)
}

object NativeBridge {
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
                break
            }
        }
        isLoaded = loaded
        loadError = error
    }

    external fun nativeLoadLlm(configPath: String, overrideJson: String): Boolean
    external fun nativeUnloadAll()
    external fun nativeLlmReset()
    external fun nativeLlmStop()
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

    external fun nativeDiffusionRun(
        prompt: String,
        outputPath: String,
        steps: Int,
        seed: Int,
        callback: DiffusionProgressCallback
    ): Boolean
}
