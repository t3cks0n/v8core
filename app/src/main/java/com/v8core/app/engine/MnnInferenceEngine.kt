package com.v8core.app.engine

import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

class MnnInferenceEngine : InferenceEngine {
    private val nativeExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "v8core-mnn").apply { isDaemon = true }
    }
    private val nativeDispatcher = nativeExecutor.asCoroutineDispatcher()

    private val _mode = MutableStateFlow(EngineMode.IDLE)
    override val mode: StateFlow<EngineMode> = _mode.asStateFlow()

    override suspend fun loadLlm(configPath: String, config: RuntimeConfig): Boolean =
        withContext(nativeDispatcher) {
            if (!NativeBridge.isLoaded) {
                _mode.value = EngineMode.IDLE
                return@withContext false
            }
            val ok = NativeBridge.nativeLoadLlm(configPath, config.toMnnOverrideJson())
            _mode.value = if (ok) EngineMode.LLM else EngineMode.IDLE
            ok
        }

    override suspend fun updateLlmConfig(overrideJson: String): Boolean =
        withContext(nativeDispatcher) {
            if (!NativeBridge.isLoaded || _mode.value != EngineMode.LLM) {
                return@withContext false
            }
            NativeBridge.nativeLlmSetConfig(overrideJson)
        }

    override suspend fun loadDiffusion(
        modelDir: String,
        modelType: Int,
        memoryMode: Int
    ): Boolean = withContext(nativeDispatcher) {
        if (!NativeBridge.isLoaded) {
            _mode.value = EngineMode.IDLE
            return@withContext false
        }
        val ok = NativeBridge.nativeLoadDiffusion(modelDir, modelType, memoryMode)
        _mode.value = if (ok) EngineMode.DIFFUSION else EngineMode.IDLE
        ok
    }

    override fun generateLlm(prompt: String, maxNewTokens: Int): Flow<LlmEvent> = callbackFlow {
        if (!NativeBridge.isLoaded) {
            trySend(LlmEvent.Failed(NativeBridge.loadError ?: "Native bridge not loaded"))
            close()
            return@callbackFlow
        }
        if (_mode.value != EngineMode.LLM) {
            trySend(LlmEvent.Failed("LLM engine is not loaded"))
            close()
            return@callbackFlow
        }

        val job = launch(nativeDispatcher) {
            val decoder = Utf8StreamDecoder()
            val parser = ThinkBlockParser()

            fun emitParsed(parsed: ParsedThinkChunk) {
                if (parsed.thinking.isNotEmpty()) {
                    trySend(LlmEvent.ThinkingDelta(parsed.thinking))
                }
                if (parsed.answer.isNotEmpty()) {
                    trySend(LlmEvent.AnswerDelta(parsed.answer))
                }
            }

            val rawStats = NativeBridge.nativeLlmGenerate(
                prompt = prompt,
                maxNewTokens = maxNewTokens,
                callback = TokenBytesCallback { bytes ->
                    val text = decoder.feed(bytes)
                    if (text.isNotEmpty()) {
                        emitParsed(parser.feed(text))
                    }
                }
            )

            val tailText = decoder.flush()
            if (tailText.isNotEmpty()) {
                emitParsed(parser.feed(tailText))
            }
            emitParsed(parser.finish())

            val stats = if (rawStats.size >= 5) {
                GenerationStats(
                    promptTokens = rawStats[0].toInt(),
                    generatedTokens = rawStats[1].toInt(),
                    prefillUs = rawStats[2],
                    decodeUs = rawStats[3],
                    cancelled = rawStats[4] != 0L
                )
            } else {
                GenerationStats()
            }
            trySend(LlmEvent.Completed(stats))
            close()
        }

        awaitClose {
            if (job.isActive) {
                NativeBridge.nativeLlmStop()
            }
        }
    }

    override fun stopLlm() {
        if (NativeBridge.isLoaded) {
            NativeBridge.nativeLlmStop()
        }
    }

    override suspend fun resetLlm() = withContext(nativeDispatcher) {
        if (NativeBridge.isLoaded && _mode.value == EngineMode.LLM) {
            NativeBridge.nativeLlmReset()
        }
    }

    override suspend fun runDiffusion(
        request: DiffusionRunRequest,
        onProgress: (Int) -> Unit
    ): Boolean = withContext(nativeDispatcher) {
        if (!NativeBridge.isLoaded || _mode.value != EngineMode.DIFFUSION) {
            return@withContext false
        }
        NativeBridge.nativeDiffusionRunEx(
            prompt = request.prompt,
            mode = request.mode,
            inputImagePath = request.inputImagePath,
            outputPath = request.outputPath,
            width = request.width,
            height = request.height,
            steps = request.steps,
            seed = request.seed,
            useCfg = request.useCfg,
            cfgScale = request.cfgScale,
            callback = DiffusionProgressCallback { progress ->
                onProgress(progress)
            }
        )
    }

    override suspend fun unloadAll() = withContext(nativeDispatcher) {
        if (NativeBridge.isLoaded) {
            NativeBridge.nativeUnloadAll()
        }
        _mode.value = EngineMode.IDLE
    }
}
