package com.v8core.app.engine

import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class ModelProbe(
    val supportsThinking: Boolean,
    val allowReuseKv: Boolean,
    val allowKvCacheMmap: Boolean
)

class MnnInferenceEngine : InferenceEngine {
    private val nativeExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "v8core-mnn").apply { isDaemon = true }
    }
    private val nativeDispatcher = nativeExecutor.asCoroutineDispatcher()

    private val _mode = MutableStateFlow(EngineMode.IDLE)
    override val mode: StateFlow<EngineMode> = _mode.asStateFlow()

    @Volatile
    private var activeModelSupportsThinking: Boolean = true

    override suspend fun loadLlm(
        configPath: String,
        config: RuntimeConfig,
        modelSizeMb: Float,
        tmpPath: String
    ): Boolean = withContext(nativeDispatcher) {
        if (!NativeBridge.isLoaded) {
            _mode.value = EngineMode.IDLE
            return@withContext false
        }
        val probe = probeModelConfig(configPath)
        activeModelSupportsThinking = probe.supportsThinking
        val overrideJson = config.toMnnOverrideJson(
            modelSizeMb = modelSizeMb,
            tmpPath = tmpPath,
            supportsThinking = probe.supportsThinking,
            allowReuseKv = probe.allowReuseKv,
            allowKvCacheMmap = probe.allowKvCacheMmap,
            useCachedMmap = false
        )
        val ok = NativeBridge.nativeLoadLlm(configPath, overrideJson)
        _mode.value = if (ok) EngineMode.LLM else EngineMode.IDLE
        ok
    }

    override suspend fun updateLlmConfig(overrideJson: String): Boolean =
        withContext(nativeDispatcher) {
            if (!NativeBridge.isLoaded || _mode.value != EngineMode.LLM) {
                return@withContext false
            }
            if (overrideJson.contains("enable_thinking") && !activeModelSupportsThinking) {
                return@withContext true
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

        val startNs = System.nanoTime()
        val firstTokenNs = AtomicLong(0L)
        val genChunks = AtomicInteger(0)
        val inThinking = AtomicBoolean(false)
        val promptChars = prompt.length

        val telemetryJob = launch {
            while (isActive) {
                delay(250L)
                val nowNs = System.nanoTime()
                val elapsedMs = (nowNs - startNs) / 1_000_000L
                val ftNs = firstTokenNs.get()
                val ttftMs = if (ftNs > 0L) (ftNs - startNs) / 1_000_000L else 0L
                val chunks = genChunks.get()
                val decodeSec = if (ftNs > 0L) ((nowNs - ftNs) / 1_000_000_000f).coerceAtLeast(0.05f) else 0f
                val tokPerSec = if (chunks > 0 && decodeSec > 0f) chunks / decodeSec else 0f
                val etaSec = if (tokPerSec > 0.1f && maxNewTokens > chunks) {
                    ((maxNewTokens - chunks) / tokPerSec).toInt()
                } else {
                    0
                }
                val phase = when {
                    ftNs == 0L -> "PREFILL"
                    inThinking.get() -> "THINKING"
                    else -> "DECODING"
                }
                trySend(
                    LlmEvent.Progress(
                        phase = phase,
                        generatedTokens = chunks,
                        promptChars = promptChars,
                        ttftMs = ttftMs,
                        elapsedMs = elapsedMs,
                        decodeTokPerSec = tokPerSec,
                        etaSec = etaSec,
                        rssMb = ProcessMemory.readRssMb()
                    )
                )
            }
        }

        val job = launch(nativeDispatcher) {
            val decoder = Utf8StreamDecoder()
            val parser = ThinkBlockParser()
            var emittedThinking = ""
            var emittedAnswer = ""

            fun emitSnapshot(snap: ThinkBlockParser.Snapshot) {
                inThinking.set(snap.isThinkingActive)
                if (snap.answer.length < emittedAnswer.length ||
                    !snap.answer.startsWith(emittedAnswer) ||
                    snap.thinking.length < emittedThinking.length ||
                    !snap.thinking.startsWith(emittedThinking)
                ) {
                    trySend(LlmEvent.ContentReplaced(snap.thinking, snap.answer, snap.isThinkingActive))
                } else {
                    val thinkDelta = snap.thinking.substring(emittedThinking.length)
                    val ansDelta = snap.answer.substring(emittedAnswer.length)
                    if (thinkDelta.isNotEmpty()) {
                        trySend(LlmEvent.ThinkingDelta(thinkDelta))
                    }
                    if (ansDelta.isNotEmpty()) {
                        trySend(LlmEvent.AnswerDelta(ansDelta))
                    }
                }
                emittedThinking = snap.thinking
                emittedAnswer = snap.answer
            }

            val rawStats = NativeBridge.nativeLlmGenerate(
                prompt = prompt,
                maxNewTokens = maxNewTokens,
                callback = TokenBytesCallback { bytes ->
                    firstTokenNs.compareAndSet(0L, System.nanoTime())
                    genChunks.incrementAndGet()
                    val text = decoder.feed(bytes)
                    if (text.isNotEmpty()) {
                        emitSnapshot(parser.append(text))
                    }
                }
            )

            telemetryJob.cancel()

            val tailText = decoder.flush()
            if (tailText.isNotEmpty()) {
                emitSnapshot(parser.append(tailText))
            }
            emitSnapshot(parser.finish())

            val rssMb = ProcessMemory.readRssMb()
            val tokSummary = runCatching { NativeBridge.nativeLlmLastTokenSummary() }.getOrDefault("")
            val stats = if (rawStats.size >= 7) {
                val cancelled = rawStats[5] != 0L
                GenerationStats(
                    promptTokens = rawStats[0].toInt(),
                    generatedTokens = rawStats[1].toInt(),
                    prefillUs = rawStats[2],
                    decodeUs = rawStats[3],
                    sampleUs = rawStats[4],
                    cancelled = cancelled,
                    stopReason = StopReason.fromCode(rawStats[6].toInt()),
                    rssMb = rssMb,
                    firstTokenSummary = tokSummary
                )
            } else {
                GenerationStats(rssMb = rssMb, firstTokenSummary = tokSummary)
            }
            trySend(LlmEvent.Completed(stats))
            close()
        }

        awaitClose {
            telemetryJob.cancel()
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
        NativeBridge.nativeDiffusionConfigure(
            samplerId = request.samplerId,
            cfgScale = request.cfgScale,
            clipSkip = request.clipSkip,
            negativePrompt = request.negativePrompt,
            width = request.width,
            height = request.height
        )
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

    companion object {
        fun probeModelConfig(configPath: String): ModelProbe {
            val dir = File(configPath).parentFile
                ?: return ModelProbe(supportsThinking = true, allowReuseKv = true, allowKvCacheMmap = false)
            val cfgText = runCatching { File(dir, "config.json").readText() }.getOrDefault("")
            val llmCfgText = runCatching { File(dir, "llm_config.json").readText() }.getOrDefault("")
            val combined = "$cfgText\n$llmCfgText"
            val supportsThinking = combined.contains("enable_thinking")
            val isMixAttention = combined.contains("\"attention_type\"") && combined.contains("\"mix\"")
            val isGemma4 = combined.contains("\"gemma4\"")
            // Disable kvcache_mmap on gemma4/mix and keep use_cached_mmap=false because tmp_path is fresh per load.
            return ModelProbe(
                supportsThinking = supportsThinking,
                allowReuseKv = !(isMixAttention || isGemma4),
                allowKvCacheMmap = false
            )
        }
    }
}
