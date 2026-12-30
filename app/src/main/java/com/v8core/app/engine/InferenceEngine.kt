package com.v8core.app.engine

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

interface InferenceEngine {
    val mode: StateFlow<EngineMode>
    val loadState: StateFlow<EngineLoadState?>
        get() = MutableStateFlow(null)
    val supportsVision: StateFlow<Boolean>
        get() = MutableStateFlow(false)

    suspend fun loadLlm(
        configPath: String,
        config: RuntimeConfig = RuntimeConfig(),
        modelSizeMb: Float = 0f,
        tmpPath: String = ""
    ): Boolean

    suspend fun loadLlm(
        configPath: String,
        config: RuntimeConfig = RuntimeConfig(),
        modelSizeMb: Float = 0f,
        tmpPath: String = "",
        backendTag: String = "MNN",
        modelName: String = "",
        pairedMmprojPath: String? = null
    ): Boolean = loadLlm(configPath, config, modelSizeMb, tmpPath)

    fun cancelLoad() {}

    fun cancelDiffusion() {}

    suspend fun updateLlmConfig(overrideJson: String): Boolean = false

    suspend fun loadDiffusion(
        modelDir: String,
        modelType: Int = DiffusionModelTypes.SD_1_5,
        memoryMode: Int = MemoryMode.LOW_RAM
    ): Boolean

    fun generateLlm(prompt: String, maxNewTokens: Int = 512): Flow<LlmEvent>

    fun generateLlm(
        prompt: String,
        maxNewTokens: Int = 512,
        history: List<Pair<String, String>> = emptyList(),
        imageBase64Jpeg: String? = null
    ): Flow<LlmEvent> = generateLlm(prompt, maxNewTokens)

    fun stopLlm()

    suspend fun resetLlm()

    suspend fun runDiffusion(
        request: DiffusionRunRequest,
        onProgress: (Int) -> Unit = {}
    ): Boolean

    suspend fun runDiffusion(
        prompt: String,
        outputPath: String,
        steps: Int = 4,
        seed: Int = -1,
        samplerId: Int = DiffusionSampler.LCM,
        onProgress: (Int) -> Unit = {}
    ): Boolean = runDiffusion(
        DiffusionRunRequest(
            prompt = prompt,
            outputPath = outputPath,
            steps = steps,
            seed = seed,
            samplerId = samplerId
        ),
        onProgress = onProgress
    )

    suspend fun unloadAll()
}
