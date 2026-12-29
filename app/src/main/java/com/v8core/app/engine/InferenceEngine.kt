package com.v8core.app.engine

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface InferenceEngine {
    val mode: StateFlow<EngineMode>

    suspend fun loadLlm(configPath: String, config: RuntimeConfig = RuntimeConfig()): Boolean

    suspend fun loadDiffusion(
        modelDir: String,
        modelType: Int = 0,
        memoryMode: Int = 0
    ): Boolean

    fun generateLlm(prompt: String, maxNewTokens: Int = 512): Flow<LlmEvent>

    fun stopLlm()

    suspend fun resetLlm()

    suspend fun runDiffusion(
        prompt: String,
        outputPath: String,
        steps: Int = 6,
        seed: Int = -1,
        onProgress: (Int) -> Unit = {}
    ): Boolean

    suspend fun unloadAll()
}
