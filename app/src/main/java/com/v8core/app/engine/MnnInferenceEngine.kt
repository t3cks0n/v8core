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
 * Pure isolated-worker engine controller (zero in-process JNI):
 * - MNN LLM: `libmnn_server.so` (localhost HTTP/SSE)
 * - GGUF LLM: `libllama_server.so` (localhost HTTP/SSE)
 * - Diffusion: `libsd_cli.so` (`stable-diffusion.cpp`, 0 MB idle RAM)
 * Strict mutual exclusion is enforced across all 3 workers.
 */
class MnnInferenceEngine(
    context: Context,
    private val configProvider: () -> RuntimeConfig = { RuntimeConfig() }
) : InferenceEngine {
    private val mnnClient = MnnServerProcessClient(context.applicationContext)
    private val llamaClient = LlamaServerProcessClient(context.applicationContext)
    private val sdClient = SdCliProcessClient(context.applicationContext)

    private val nativeExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "v8core-engine").apply { isDaemon = true }
    }
    private val engineDispatcher = nativeExecutor.asCoroutineDispatcher()

    private val _mode = MutableStateFlow(EngineMode.IDLE)
    override val mode: StateFlow<EngineMode> = _mode.asStateFlow()

    private val _loadState = MutableStateFlow<EngineLoadState?>(null)
    override val loadState: StateFlow<EngineLoadState?> = _loadState.asStateFlow()

    private val _supportsVision = MutableStateFlow(false)
    override val supportsVision: StateFlow<Boolean> = _supportsVision.asStateFlow()

    private val _sdUpdate = MutableStateFlow<SdCliRunUpdate?>(null)
    val sdUpdate: StateFlow<SdCliRunUpdate?> = _sdUpdate.asStateFlow()

    private val _sdPreview = MutableStateFlow<SdPreviewUpdate?>(null)
    val sdPreview: StateFlow<SdPreviewUpdate?> = _sdPreview.asStateFlow()

    @Volatile private var activeLlmBackend: String? = null
    @Volatile private var activeSdModelPath: String? = null
    @Volatile private var lastErrorMessage: String? = null

    fun lastError(): String? = lastErrorMessage
        ?: when (activeLlmBackend) {
            "GGUF" -> llamaClient.lastServerError()
            "MNN" -> mnnClient.lastServerError()
            else -> sdClient.lastError() ?: llamaClient.lastServerError() ?: mnnClient.lastServerError()
        }

    fun lastSdSamplingSec(): Float = sdClient.lastSamplingSeconds()
    fun lastSdVaeDecodeSec(): Float = sdClient.lastVaeDecodeSeconds()
    fun lastSdPreviewCount(): Int = sdClient.lastPreviewCount()
    fun lastSdPreviewBytes(): Long = sdClient.lastPreviewBytes()
    fun lastSdEphemeralBitmap(): android.graphics.Bitmap? = sdClient.lastEphemeralBitmap()
    fun lastSdEphemeralBytes(): Long = sdClient.lastEphemeralBytes()
    fun lastSdTempCleaned(): Boolean = sdClient.lastTempCleaned()
    fun clearSdEphemeralBitmap() = sdClient.clearEphemeralBitmap()

    fun workerPid(): Int = when {
        llamaClient.isRunning -> llamaClient.currentPid
        mnnClient.isRunning -> mnnClient.currentPid
        sdClient.isRunning -> sdClient.currentPid()
        else -> -1
    }

    override suspend fun loadLlm(
        configPath: String,
        config: RuntimeConfig,
        modelSizeMb: Float,
        tmpPath: String
    ): Boolean = loadLlm(
        configPath = configPath,
        config = config,
        modelSizeMb = modelSizeMb,
        tmpPath = tmpPath,
        backendTag = if (configPath.endsWith(".gguf", ignoreCase = true)) "GGUF" else "MNN",
        modelName = File(configPath).let { if (it.isFile) it.nameWithoutExtension else it.parentFile?.name ?: it.name }
    )

    override suspend fun loadLlm(
        configPath: String,
        config: RuntimeConfig,
        modelSizeMb: Float,
        tmpPath: String,
        backendTag: String,
        modelName: String,
        pairedMmprojPath: String?
    ): Boolean = withContext(engineDispatcher) {
        val isGguf = backendTag.equals("GGUF", ignoreCase = true) || configPath.endsWith(".gguf", ignoreCase = true)
        val displayName = modelName.ifBlank {
            File(configPath).let { f ->
                if (f.name.equals("config.json", ignoreCase = true)) f.parentFile?.name ?: "MNN" else f.nameWithoutExtension
            }
        }
        lastErrorMessage = null
        _supportsVision.value = false
        _loadState.value = EngineLoadState(
            modelName = displayName,
            backend = if (isGguf) "llama.cpp" else "MNN",
            phase = "Unloading previous",
            expectedSizeMb = modelSizeMb
        )

        sdClient.cancel()
        activeSdModelPath = null
        mnnClient.unload()
        llamaClient.unload()
        activeLlmBackend = null

        val ok = if (isGguf) {
            llamaClient.load(
                modelPath = configPath,
                modelName = displayName,
                expectedSizeMb = modelSizeMb,
                config = config,
                pairedMmprojPath = pairedMmprojPath,
                onLoadState = { st -> _loadState.value = st }
            )
        } else {
            mnnClient.load(
                configPath = configPath,
                config = config,
                expectedSizeMb = modelSizeMb,
                onLoadState = { st -> _loadState.value = st }
            )
        }

        _loadState.value = null
        if (ok) {
            activeLlmBackend = if (isGguf) "GGUF" else "MNN"
            _supportsVision.value = isGguf && llamaClient.supportsVision
            _mode.value = EngineMode.LLM
        } else {
            lastErrorMessage = if (isGguf) llamaClient.lastServerError() else mnnClient.lastServerError()
            _supportsVision.value = false
            _mode.value = EngineMode.IDLE
        }
        ok
    }

    override fun cancelLoad() {
        mnnClient.cancelLoad()
        llamaClient.cancelLoad()
        _loadState.value = null
        _supportsVision.value = false
        if (_mode.value != EngineMode.DIFFUSION) {
            activeLlmBackend = null
            _mode.value = EngineMode.IDLE
        }
    }

    override suspend fun updateLlmConfig(overrideJson: String): Boolean =
        withContext(engineDispatcher) { _mode.value == EngineMode.LLM }

    override suspend fun loadDiffusion(
        modelDir: String,
        modelType: Int,
        memoryMode: Int
    ): Boolean = withContext(engineDispatcher) {
        // Kill any active LLM worker immediately; SD keeps 0 MB idle RAM until Generate.
        mnnClient.unload()
        llamaClient.unload()
        activeLlmBackend = null
        _supportsVision.value = false
        _loadState.value = null
        lastErrorMessage = null

        val exists = File(modelDir).exists()
        if (!exists) {
            lastErrorMessage = "SD model not found: $modelDir"
            activeSdModelPath = null
            _mode.value = EngineMode.IDLE
            return@withContext false
        }
        activeSdModelPath = modelDir
        _mode.value = EngineMode.DIFFUSION
        true
    }

    override fun generateLlm(prompt: String, maxNewTokens: Int): Flow<LlmEvent> =
        generateLlm(prompt = prompt, maxNewTokens = maxNewTokens, history = emptyList())

    override fun generateLlm(
        prompt: String,
        maxNewTokens: Int,
        history: List<Pair<String, String>>,
        imageBase64Jpeg: String?
    ): Flow<LlmEvent> = callbackFlow {
        val backend = activeLlmBackend
        val ready = (backend == "GGUF" && llamaClient.isRunning) || (backend == "MNN" && mnnClient.isRunning)
        if (_mode.value != EngineMode.LLM || !ready) {
            trySend(LlmEvent.Failed(lastError() ?: "LLM engine is not loaded"))
            close()
            return@callbackFlow
        }

        val job = launch(engineDispatcher) {
            val stats = if (backend == "GGUF") {
                llamaClient.generateStream(
                    prompt = prompt,
                    history = history,
                    maxNewTokens = maxNewTokens,
                    config = configProvider(),
                    imageBase64Jpeg = imageBase64Jpeg,
                    onEvent = { ev -> trySend(ev) }
                )
            } else {
                mnnClient.generateStream(
                    prompt = prompt,
                    history = history,
                    maxNewTokens = maxNewTokens,
                    config = configProvider(),
                    onEvent = { ev -> trySend(ev) }
                )
            }
            trySend(LlmEvent.Completed(stats))
            close()
        }

        awaitClose {
            if (job.isActive) {
                if (backend == "GGUF") llamaClient.stop() else mnnClient.stop()
            }
        }
    }

    override fun stopLlm() {
        mnnClient.stop()
        llamaClient.stop()
    }

    override suspend fun resetLlm() = withContext(engineDispatcher) {
        if (_mode.value == EngineMode.LLM && activeLlmBackend == "MNN") {
            mnnClient.reset()
        }
    }

    override suspend fun runDiffusion(
        request: DiffusionRunRequest,
        onProgress: (Int) -> Unit
    ): Boolean = withContext(engineDispatcher) {
        val modelPath = activeSdModelPath
        if (modelPath.isNullOrBlank() || !File(modelPath).exists()) {
            lastErrorMessage = "Select a Diffusion model in Models tab first"
            return@withContext false
        }
        // Strictly unload LLM workers before invoking sd-cli.
        mnnClient.unload()
        llamaClient.unload()
        activeLlmBackend = null
        _supportsVision.value = false
        _mode.value = EngineMode.DIFFUSION
        lastErrorMessage = null
        _sdPreview.value = null

        val cfg = configProvider()
        val ok = sdClient.run(
            modelPath = modelPath,
            request = request,
            threads = cfg.threads,
            memoryMode = cfg.diffusionMemoryMode,
            pinBigCores = cfg.pinBigCores,
            onPreview = { prev -> _sdPreview.value = prev },
            onUpdate = { upd ->
                _sdUpdate.value = upd
                onProgress(upd.percent)
            }
        )
        if (!ok) {
            lastErrorMessage = sdClient.lastError()
        }
        _sdUpdate.value = null
        _sdPreview.value = null
        ok
    }

    override fun cancelDiffusion() {
        sdClient.cancel()
        _sdUpdate.value = null
        _sdPreview.value = null
    }

    override suspend fun unloadAll() = withContext(engineDispatcher) {
        mnnClient.unload()
        llamaClient.unload()
        sdClient.cancel()
        activeLlmBackend = null
        activeSdModelPath = null
        _supportsVision.value = false
        _loadState.value = null
        _sdUpdate.value = null
        _sdPreview.value = null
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
