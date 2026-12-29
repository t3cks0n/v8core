package com.v8core.app.engine

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import java.util.concurrent.atomic.AtomicBoolean

class FakeInferenceEngine(
    private val scriptedChunks: List<String> = listOf(
        "<thi", "nk>Analyzing ", "prompt.</th", "ink>",
        "Hello ", "from ", "v8core ", "🚀"
    ),
    private val chunkDelayMs: Long = 5L
) : InferenceEngine {
    private val _mode = MutableStateFlow(EngineMode.IDLE)
    override val mode: StateFlow<EngineMode> = _mode.asStateFlow()

    private val cancelRequested = AtomicBoolean(false)
    var resetCount: Int = 0
        private set
    var lastConfigJson: String? = null
        private set
    var lastSamplerId: Int = DiffusionSampler.LCM
        private set

    override suspend fun loadLlm(
        configPath: String,
        config: RuntimeConfig,
        modelSizeMb: Float,
        tmpPath: String
    ): Boolean {
        cancelRequested.set(true)
        _mode.value = EngineMode.IDLE
        cancelRequested.set(false)
        lastConfigJson = config.toMnnOverrideJson(modelSizeMb = modelSizeMb, tmpPath = tmpPath)
        _mode.value = EngineMode.LLM
        return true
    }

    override suspend fun updateLlmConfig(overrideJson: String): Boolean {
        if (_mode.value != EngineMode.LLM) return false
        lastConfigJson = overrideJson
        return true
    }

    override suspend fun loadDiffusion(
        modelDir: String,
        modelType: Int,
        memoryMode: Int
    ): Boolean {
        cancelRequested.set(true)
        _mode.value = EngineMode.IDLE
        cancelRequested.set(false)
        _mode.value = EngineMode.DIFFUSION
        return true
    }

    override fun generateLlm(prompt: String, maxNewTokens: Int): Flow<LlmEvent> = flow {
        if (_mode.value != EngineMode.LLM) {
            emit(LlmEvent.Failed("LLM engine is not loaded"))
            return@flow
        }
        cancelRequested.set(false)
        val decoder = Utf8StreamDecoder()
        val parser = ThinkBlockParser()
        var emittedThinking = ""
        var emittedAnswer = ""
        var emitted = 0
        var cancelled = false

        suspend fun emitSnap(snap: ThinkBlockParser.Snapshot) {
            if (snap.answer.length < emittedAnswer.length ||
                !snap.answer.startsWith(emittedAnswer) ||
                snap.thinking.length < emittedThinking.length ||
                !snap.thinking.startsWith(emittedThinking)
            ) {
                emit(LlmEvent.ContentReplaced(snap.thinking, snap.answer, snap.isThinkingActive))
            } else {
                val td = snap.thinking.substring(emittedThinking.length)
                val ad = snap.answer.substring(emittedAnswer.length)
                if (td.isNotEmpty()) emit(LlmEvent.ThinkingDelta(td))
                if (ad.isNotEmpty()) emit(LlmEvent.AnswerDelta(ad))
            }
            emittedThinking = snap.thinking
            emittedAnswer = snap.answer
        }

        for (chunk in scriptedChunks) {
            if (cancelRequested.get() || emitted >= maxNewTokens) {
                cancelled = cancelRequested.get()
                break
            }
            if (chunkDelayMs > 0L) delay(chunkDelayMs)
            val decoded = decoder.feed(chunk.toByteArray(Charsets.UTF_8))
            if (decoded.isNotEmpty()) emitSnap(parser.append(decoded))
            emitted++
        }

        val tail = decoder.flush()
        if (tail.isNotEmpty()) emitSnap(parser.append(tail))
        emitSnap(parser.finish())

        emit(
            LlmEvent.Completed(
                GenerationStats(
                    promptTokens = prompt.length.coerceAtLeast(1),
                    generatedTokens = emitted,
                    prefillUs = 12_000L,
                    decodeUs = emitted * 50_000L,
                    cancelled = cancelled,
                    stopReason = if (cancelled) StopReason.USER_CANCEL else StopReason.EOS,
                    rssMb = 256
                )
            )
        )
    }

    override fun stopLlm() {
        cancelRequested.set(true)
    }

    override suspend fun resetLlm() {
        resetCount++
    }

    override suspend fun runDiffusion(
        request: DiffusionRunRequest,
        onProgress: (Int) -> Unit
    ): Boolean {
        if (_mode.value != EngineMode.DIFFUSION) return false
        lastSamplerId = request.samplerId
        val total = request.steps.coerceAtLeast(1)
        for (i in 1..total) {
            if (chunkDelayMs > 0L) delay(chunkDelayMs)
            onProgress((i * 100) / total)
        }
        return true
    }

    override suspend fun unloadAll() {
        cancelRequested.set(true)
        _mode.value = EngineMode.IDLE
    }
}
