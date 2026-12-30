package com.v8core.app.engine

import android.content.Context
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

data class ModelProbe(
    val supportsThinking: Boolean,
    val allowReuseKv: Boolean,
    val allowKvCacheMmap: Boolean
)

/**
 * Dual-engine controller:
 * - LLM runs strictly out-of-process in `libmnn_server.so` (Cortex-A53 tuned, 100% RAM reclaim on kill).
 * - Diffusion runs in-process via `NativeBridge` (`libdiffusion.so`).
 * Strict mutual exclusion is enforced on every load.
 */
class MnnInferenceEngine(
    context: Context,
    private val configProvider: () -> RuntimeConfig = { RuntimeConfig() }
) : InferenceEngine {
    private val serverClient = MnnServerProcessClient(context.applicationContext)

    private val nativeExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "v8core-mnn").apply { isDaemon = true }
    }
    private val nativeDispatcher = nativeExecutor.asCoroutineDispatcher()

    private val _mode = MutableStateFlow(EngineMode.IDLE)
    override val mode: StateFlow<EngineMode> = _mode.asStateFlow()

    fun lastError(): String? = serverClient.lastServerError()

    fun workerPid(): Int = if (serverClient.isRunning) serverClient.currentPid else -1

    override suspend fun loadLlm(
        configPath: String,
        config: RuntimeConfig,
        modelSizeMb: Float,
        tmpPath: String
    ): Boolean = withContext(nativeDispatcher) {
        // Always unload in-process Diffusion before spawning the LLM worker.
        if (NativeBridge.isLoaded) {
            NativeBridge.nativeUnloadAll()
        }
        val ok = serverClient.load(configPath = configPath, config = config)
        _mode.value = if (ok) EngineMode.LLM else EngineMode.IDLE
        ok
    }

    override suspend fun updateLlmConfig(overrideJson: String): Boolean =
        withContext(nativeDispatcher) {
            // Runtime config changes (threads, dyo, pin, no-think) are applied on mnn-server restart.
            _mode.value == EngineMode.LLM
        }

    override suspend fun loadDiffusion(
        modelDir: String,
        modelType: Int,
        memoryMode: Int
    ): Boolean = withContext(nativeDispatcher) {
        // Always kill out-of-process LLM worker before loading in-process Diffusion.
        serverClient.unload()
        if (!NativeBridge.isLoaded) {
            _mode.value = EngineMode.IDLE
            return@withContext false
        }
        val ok = NativeBridge.nativeLoadDiffusion(modelDir, modelType, memoryMode)
        _mode.value = if (ok) EngineMode.DIFFUSION else EngineMode.IDLE
        ok
    }

    override fun generateLlm(prompt: String, maxNewTokens: Int): Flow<LlmEvent> =
        generateLlm(prompt = prompt, maxNewTokens = maxNewTokens, history = emptyList())

    override fun generateLlm(
        prompt: String,
        maxNewTokens: Int,
        history: List<Pair<String, String>>
    ): Flow<LlmEvent> = callbackFlow {
        if (_mode.value != EngineMode.LLM || !serverClient.isRunning) {
            trySend(LlmEvent.Failed(serverClient.lastServerError() ?: "LLM engine is not loaded"))
            close()
            return@callbackFlow
        }

        val job = launch(nativeDispatcher) {
            val stats = serverClient.generateStream(
                prompt = prompt,
                history = history,
                maxNewTokens = maxNewTokens,
                config = configProvider(),
                onEvent = { ev -> trySend(ev) }
            )
            trySend(LlmEvent.Completed(stats))
            close()
        }

        awaitClose {
            if (job.isActive) {
                serverClient.stop()
            }
        }
    }

    override fun stopLlm() {
        serverClient.stop()
    }

    override suspend fun resetLlm() = withContext(nativeDispatcher) {
        if (_mode.value == EngineMode.LLM) {
            serverClient.reset()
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
        serverClient.unload()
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
            return ModelProbe(
                supportsThinking = supportsThinking,
                allowReuseKv = !(isMixAttention || isGemma4),
                allowKvCacheMmap = false
            )
        }
    }
}
