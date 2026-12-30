package com.v8core.app

import android.app.Application
import android.content.ComponentCallbacks2
import android.os.Build
import android.os.Environment
import android.util.Log
import com.v8core.app.bench.BenchmarkRepository
import com.v8core.app.bench.BenchmarkRunner
import com.v8core.app.debug.DebugControlServer
import com.v8core.app.data.ChatRepository
import com.v8core.app.data.DiffusionGalleryRepository
import com.v8core.app.data.InstalledModel
import com.v8core.app.data.ModelKind
import com.v8core.app.data.ModelRepository
import com.v8core.app.data.SettingsRepository
import com.v8core.app.engine.EngineMode
import com.v8core.app.engine.MnnInferenceEngine
import com.v8core.app.engine.RuntimeConfig
import com.v8core.app.engine.TaesdManager
import com.v8core.app.hf.HfDownloadManager
import com.v8core.app.hf.HfHubClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

class V8CoreApplication : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var engine: MnnInferenceEngine
        private set
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var modelRepository: ModelRepository
        private set
    lateinit var chatRepository: ChatRepository
        private set
    lateinit var galleryRepository: DiffusionGalleryRepository
        private set
    lateinit var hfHubClient: HfHubClient
        private set
    lateinit var hfDownloadManager: HfDownloadManager
        private set
    lateinit var benchmarkRepository: BenchmarkRepository
        private set
    lateinit var benchmarkRunner: BenchmarkRunner
        private set
    lateinit var debugControlServer: DebugControlServer
        private set
    lateinit var taesdManager: TaesdManager
        private set

    @Volatile
    var currentTabIndex: Int = 0

    private val _navRequests = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    val navRequests: SharedFlow<Int> = _navRequests.asSharedFlow()

    @Volatile
    var latestConfig: RuntimeConfig = RuntimeConfig()
        set(value) { field = value }

    @Volatile
    var latestHfToken: String = ""
        private set

    @Volatile
    var latestHfEndpoint: String = "https://huggingface.co"
        private set

    private val _modelsRefreshTrigger = MutableStateFlow(0)
    val modelsRefreshTrigger: StateFlow<Int> = _modelsRefreshTrigger.asStateFlow()

    private val _activeModel = MutableStateFlow<InstalledModel?>(null)
    val activeModel: StateFlow<InstalledModel?> = _activeModel.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _isLoadingModel = MutableStateFlow(false)
    val isLoadingModel: StateFlow<Boolean> = _isLoadingModel.asStateFlow()

    val chatIncognito = MutableStateFlow(false)
    val diffusionIncognito = MutableStateFlow(false)
    val burnChatSignal = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    val burnDiffusionSignal = MutableSharedFlow<Int>(extraBufferCapacity = 4)
    @Volatile var slashCommandHandler: ((String) -> String)? = null

    override fun onCreate() {
        super.onCreate()
        engine = MnnInferenceEngine(context = this, configProvider = { latestConfig })
        settingsRepository = SettingsRepository(this)
        modelRepository = ModelRepository(this)
        chatRepository = ChatRepository(this)
        galleryRepository = DiffusionGalleryRepository(this)
        hfHubClient = HfHubClient(
            endpointProvider = { latestHfEndpoint },
            tokenProvider = { latestHfToken }
        )
        taesdManager = TaesdManager(this, hfHubClient)
        hfDownloadManager = HfDownloadManager(
            context = this,
            client = hfHubClient,
            scope = appScope,
            onDownloadCompleted = { _modelsRefreshTrigger.value += 1 }
        )
        benchmarkRepository = BenchmarkRepository(this)
        benchmarkRunner = BenchmarkRunner(
            context = this,
            repository = benchmarkRepository,
            scope = appScope,
            unloadActiveEngine = { unloadActiveModel() },
            onBusyChanged = { busy -> setBusy(busy) }
        )
        debugControlServer = DebugControlServer(this)

        appScope.launch {
            modelRepository.ensureDirectories()
            Log.i(TAG, "Isolated workers ready (mnn-server, llama-server, sd-cli)")
        }
        appScope.launch {
            runCatching {
                settingsRepository.configFlow.collect { cfg ->
                    latestConfig = cfg
                    Log.i("v8core_dbg", "configFlow emit debugServerEnabled=${cfg.debugServerEnabled} kv=${cfg.kvCacheQuant.cliArg} fa=${cfg.flashAttention} tb=${cfg.prefillThreads}")
                    setDebugServerEnabled(cfg.debugServerEnabled)
                }
            }.onFailure { err ->
                Log.e("v8core_dbg", "configFlow crashed: ${err.message}; forcing debug bridge start", err)
                setDebugServerEnabled(true)
            }
        }
        appScope.launch {
            settingsRepository.hfTokenFlow.collect { tok ->
                latestHfToken = tok
            }
        }
        appScope.launch {
            settingsRepository.hfEndpointFlow.collect { ep ->
                latestHfEndpoint = ep
            }
        }
    }

    fun resolveTaesdPath(): String? {
        val extras = mutableListOf<File>()
        if (hasAllFilesAccess()) {
            extras += File(ModelRepository.DEFAULT_SHARED_ROOT)
        }
        modelRepository.externalModelsRoot?.let { extras += it }
        return taesdManager.resolveTaesdPath(extras)
    }

    fun liveSdPreviewFile(): File =
        File(cacheDir, "sd_out/live_preview.png").also { it.parentFile?.mkdirs() }

    fun ephemeralSdDir(): File =
        File(cacheDir, "sd_ephemeral").also { it.mkdirs() }

    fun wipeEphemeralSdDir() {
        val dir = File(cacheDir, "sd_ephemeral")
        if (dir.exists()) {
            dir.listFiles()?.forEach { f ->
                runCatching { if (f.isDirectory) f.deleteRecursively() else f.delete() }
            }
        }
    }

    fun requestNavigateTab(tabIndex: Int) {
        _navRequests.tryEmit(tabIndex)
    }

    fun triggerModelsRefresh() {
        _modelsRefreshTrigger.value += 1
    }

    fun setDebugServerEnabled(enabled: Boolean) {
        if (enabled) debugControlServer.start() else debugControlServer.stop()
    }

    fun hasAllFilesAccess(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()

    fun setBusy(busy: Boolean) {
        _isBusy.value = busy
    }

    suspend fun loadModel(
        model: InstalledModel,
        overrideConfig: RuntimeConfig? = null,
        diffusionModelType: Int? = null,
        diffusionMemoryMode: Int? = null
    ): Boolean {
        if (benchmarkRunner.isRunning) {
            Log.w(TAG, "Refusing loadModel while benchmark is running")
            return false
        }
        _isLoadingModel.value = true
        _isBusy.value = true
        return try {
            val cfg = overrideConfig ?: settingsRepository.configFlow.first()
            latestConfig = cfg
            val ok = when (model.kind) {
                ModelKind.LLM -> {
                    val isGguf = model.backendTag.equals("GGUF", ignoreCase = true)
                    val targetPath = if (isGguf) model.path else model.configPath
                    Log.i(
                        TAG,
                        "loadLlm(${if (isGguf) "llama.cpp" else "MNN"}) ${model.name} (${String.format("%.1f", model.validation.sizeMb)} MB)"
                    )
                    engine.loadLlm(
                        configPath = targetPath,
                        config = cfg,
                        modelSizeMb = model.validation.sizeMb,
                        tmpPath = "",
                        backendTag = model.backendTag,
                        modelName = model.name,
                        pairedMmprojPath = if (isGguf) model.pairedMmprojPath else null
                    )
                }
                ModelKind.DIFFUSION -> engine.loadDiffusion(
                    modelDir = model.path,
                    modelType = diffusionModelType ?: model.autoDiffusionType ?: cfg.diffusionModelType,
                    memoryMode = diffusionMemoryMode ?: cfg.diffusionMemoryMode
                )
            }
            _activeModel.value = if (ok) model else null
            ok
        } finally {
            _isLoadingModel.value = false
            _isBusy.value = false
        }
    }

    suspend fun reloadActiveLlm(newConfig: RuntimeConfig): Boolean {
        val current = _activeModel.value ?: return false
        if (current.kind != ModelKind.LLM) return false
        engine.unloadAll()
        _activeModel.value = null
        return loadModel(current, overrideConfig = newConfig)
    }

    fun cancelActiveLoad() {
        engine.cancelLoad()
        _isLoadingModel.value = false
        _isBusy.value = false
    }

    suspend fun unloadActiveModel() {
        _isBusy.value = true
        try {
            engine.unloadAll()
            _activeModel.value = null
        } finally {
            _isBusy.value = false
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE) {
            Log.w(TAG, "onTrimMemory level=$level mode=${engine.mode.value} busy=${_isBusy.value}")
        }
        if (level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL &&
            !_isBusy.value &&
            engine.mode.value != EngineMode.IDLE
        ) {
            Log.w(TAG, "Idle on TRIM_MEMORY_RUNNING_CRITICAL; unloading native engine")
            appScope.launch {
                unloadActiveModel()
            }
        }
    }

    private fun prepareMmapTmpDir(modelPath: String): String {
        val hash = modelPath.hashCode().toUInt().toString(16)
        val dir = File(cacheDir, "mnn_mmap/$hash")
        if (dir.exists()) {
            dir.listFiles()?.forEach { f ->
                if (f.isDirectory) f.deleteRecursively() else f.delete()
            }
        }
        dir.mkdirs()
        return dir.absolutePath
    }

    private companion object {
        const val TAG = "V8CoreApp"
    }
}
