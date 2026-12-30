package com.v8core.app.ui.diffusion

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.v8core.app.data.DiffusionGalleryRepository
import com.v8core.app.data.GalleryImageItem
import com.v8core.app.data.InstalledModel
import com.v8core.app.data.ModelRepository
import java.util.UUID
import com.v8core.app.engine.DiffusionModelTypes
import com.v8core.app.engine.DiffusionRunRequest
import com.v8core.app.engine.DiffusionSampler
import com.v8core.app.engine.EngineMode
import com.v8core.app.engine.InferenceEngine
import com.v8core.app.engine.MemoryMode
import com.v8core.app.engine.ProcessMemory
import com.v8core.app.engine.SdCliRunUpdate
import com.v8core.app.engine.SdPreviewMode
import com.v8core.app.engine.SdPreviewUpdate
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.random.Random

data class DiffusionUiState(
    val prompt: String = "",
    val negativePrompt: String = "",
    val steps: Int = 4,
    val samplerId: Int = DiffusionSampler.LCM,
    val clipSkip: Int = 1,
    val seedText: String = "-1",
    val lockSeed: Boolean = false,
    val batchCount: Int = 1,
    val outputFormat: String = "PNG",
    val memoryMode: Int = MemoryMode.LOW_RAM,
    val modelType: Int = DiffusionModelTypes.SD_1_5,
    val mode: String = "text2img",
    val inputImagePath: String = "",
    val supportsImg2Img: Boolean = false,
    val width: Int = 512,
    val height: Int = 512,
    val useCfg: Boolean = false,
    val cfgScale: Float = 1.0f,
    val isGenerating: Boolean = false,
    val progress: Int = 0,
    val progressLabel: String = "",
    val currentStep: Int = 0,
    val secPerStep: Float = 0f,
    val etaSeconds: Int = 0,
    val rssMb: Int = 0,
    val elapsedSeconds: Int = 0,
    val useTaesd: Boolean = true,
    val isIncognito: Boolean = false,
    val incognitoResultReady: Boolean = false,
    val galleryItems: List<GalleryImageItem> = emptyList(),
    val selectedGalleryItem: GalleryImageItem? = null,
    val previewMode: SdPreviewMode = SdPreviewMode.PROJ,
    val isShowingPreview: Boolean = false,
    val previewCount: Int = 0,
    val taesdInstalled: Boolean = false,
    val taesdDownloading: Boolean = false,
    val taesdProgress: Float = 0f,
    val latestImagePath: String? = null,
    val latestLogLine: String = "",
    val previewBitmap: ImageBitmap? = null,
    val historyImages: List<String> = emptyList(),
    val thumbnails: Map<String, ImageBitmap> = emptyMap(),
    val statusMessage: String? = null
)

class DiffusionViewModel(
    private val engine: InferenceEngine,
    private val modelRepository: ModelRepository,
    private val scope: CoroutineScope,
    private val sdUpdateFlow: StateFlow<SdCliRunUpdate?>? = null,
    private val sdPreviewFlow: StateFlow<SdPreviewUpdate?>? = null,
    private val previewCacheDir: File? = null,
    private val ephemeralCacheDir: File? = null,
    private val galleryRepository: DiffusionGalleryRepository? = null,
    private val lastEphemeralBitmapProvider: () -> Bitmap? = { null },
    private val clearEphemeralBitmap: () -> Unit = {},
    private val initialPreviewMode: SdPreviewMode = SdPreviewMode.PROJ,
    private val taesdManager: com.v8core.app.engine.TaesdManager? = null,
    private val taesdPathProvider: () -> String? = { null },
    private val onUseTaesdChanged: (Boolean) -> Unit = {},
    private val onPreviewModeChanged: (SdPreviewMode) -> Unit = {},
    private val onIncognitoChanged: (Boolean) -> Unit = {},
    private val onBusyChanged: (Boolean) -> Unit = {},
    private val onMemoryModeChanged: (Int) -> Unit = {},
    private val onSamplerChanged: (Int) -> Unit = {},
    private val onStepsChanged: (Int) -> Unit = {},
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val _uiState = MutableStateFlow(DiffusionUiState(previewMode = initialPreviewMode))
    val uiState: StateFlow<DiffusionUiState> = _uiState.asStateFlow()

    private val previewCache = LruCache<String, ImageBitmap>(2)
    private val thumbnailCache = LruCache<String, ImageBitmap>(24)
    private var timerJob: Job? = null
    @Volatile private var incognitoRawBitmap: Bitmap? = null

    fun currentIncognitoBitmap(): Bitmap? = incognitoRawBitmap

    init {
        refreshHistory()
        refreshGallery()
        refreshTaesdStatus()
        if (sdPreviewFlow != null) {
            scope.launch {
                sdPreviewFlow.collect { prev ->
                    if (prev != null) {
                        val img = prev.bitmap.asImageBitmap()
                        _uiState.update { st ->
                            st.copy(
                                previewBitmap = img,
                                isShowingPreview = true,
                                previewCount = st.previewCount + 1,
                                currentStep = maxOf(st.currentStep, prev.step)
                            )
                        }
                    }
                }
            }
        }
        if (sdUpdateFlow != null) {
            scope.launch {
                sdUpdateFlow.collect { upd ->
                    if (upd != null) {
                        _uiState.update { st ->
                            st.copy(
                                currentStep = upd.step,
                                progress = upd.percent,
                                secPerStep = if (upd.secPerStep > 0f) upd.secPerStep else st.secPerStep,
                                etaSeconds = upd.etaSeconds,
                                rssMb = if (upd.rssMb > 0) upd.rssMb else st.rssMb,
                                latestLogLine = upd.latestLogLine,
                                progressLabel = formatLiveStatus(
                                    imageIndex = 1,
                                    batch = st.batchCount,
                                    step = upd.step,
                                    totalSteps = upd.totalSteps,
                                    secPerStep = if (upd.secPerStep > 0f) upd.secPerStep else st.secPerStep,
                                    elapsedSec = st.elapsedSeconds,
                                    etaSec = upd.etaSeconds,
                                    rssMb = if (upd.rssMb > 0) upd.rssMb else st.rssMb
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    fun refreshTaesdStatus() {
        val installed = taesdPathProvider() != null
        _uiState.update { it.copy(taesdInstalled = installed) }
    }

    fun toggleUseTaesd(enabled: Boolean) {
        _uiState.update { it.copy(useTaesd = enabled) }
        onUseTaesdChanged(enabled)
    }

    fun toggleIncognito() {
        setIncognito(!_uiState.value.isIncognito)
    }

    fun setIncognito(enabled: Boolean) {
        val current = _uiState.value
        if (current.isIncognito == enabled) return
        if (enabled) {
            _uiState.update {
                it.copy(
                    isIncognito = true,
                    incognitoResultReady = false,
                    selectedGalleryItem = null,
                    previewBitmap = null,
                    latestImagePath = null,
                    prompt = "",
                    negativePrompt = "",
                    statusMessage = null
                )
            }
            onIncognitoChanged(true)
        } else {
            burnIncognitoImage(exitIncognito = true)
        }
    }

    fun burnIncognitoImage(exitIncognito: Boolean = false) {
        if (_uiState.value.isGenerating) {
            cancelGeneration()
        }
        incognitoRawBitmap = null
        clearEphemeralBitmap()
        ephemeralCacheDir?.let { dir ->
            if (dir.exists()) {
                dir.listFiles()?.forEach { f ->
                    runCatching { if (f.isDirectory) f.deleteRecursively() else f.delete() }
                }
            }
        }
        _uiState.update { st ->
            st.copy(
                isIncognito = if (exitIncognito) false else st.isIncognito,
                incognitoResultReady = false,
                previewBitmap = null,
                latestImagePath = null,
                prompt = "",
                negativePrompt = "",
                statusMessage = if (exitIncognito) null else "Wiped incognito image & prompts"
            )
        }
        if (exitIncognito) {
            onIncognitoChanged(false)
            refreshHistory()
            refreshGallery()
        }
    }

    fun refreshGallery() {
        val repo = galleryRepository ?: return
        scope.launch(ioDispatcher) {
            val items = repo.listGalleryImages()
            _uiState.update { st -> st.copy(galleryItems = items) }
            for (item in items.take(12)) {
                val key = item.filePath.ifBlank { item.uriString }
                if (key.isNotBlank() && thumbnailCache.get(key) == null) {
                    val bmp = decodeGalleryBitmap(item, MAX_THUMB_PX)
                    if (bmp != null) {
                        thumbnailCache.put(key, bmp)
                        _uiState.update { st -> st.copy(thumbnails = st.thumbnails + (key to bmp)) }
                    }
                }
            }
        }
    }

    fun selectGalleryItem(item: GalleryImageItem) {
        val key = item.filePath.ifBlank { item.uriString }
        val cached = previewCache.get(key)
        _uiState.update {
            it.copy(
                selectedGalleryItem = item,
                latestImagePath = item.filePath.ifBlank { null },
                previewBitmap = cached ?: it.previewBitmap,
                incognitoResultReady = false
            )
        }
        if (cached == null) {
            scope.launch(ioDispatcher) {
                val bmp = decodeGalleryBitmap(item, MAX_PREVIEW_PX)
                if (bmp != null) {
                    previewCache.put(key, bmp)
                    _uiState.update { st ->
                        if (st.selectedGalleryItem?.id == item.id) st.copy(previewBitmap = bmp) else st
                    }
                }
            }
        }
    }

    fun deleteGalleryItem(item: GalleryImageItem) {
        val repo = galleryRepository ?: return
        scope.launch(ioDispatcher) {
            val ok = repo.delete(item)
            val remaining = repo.listGalleryImages()
            _uiState.update { st ->
                val wasSelected = st.selectedGalleryItem?.id == item.id
                st.copy(
                    galleryItems = remaining,
                    selectedGalleryItem = if (wasSelected) null else st.selectedGalleryItem,
                    latestImagePath = if (wasSelected) null else st.latestImagePath,
                    previewBitmap = if (wasSelected) null else st.previewBitmap,
                    statusMessage = if (ok) "Deleted ${item.displayName}" else "Delete failed"
                )
            }
        }
    }

    fun ensureGalleryThumbnail(context: Context, item: GalleryImageItem) {
        val key = item.filePath.ifBlank { item.uriString }
        if (key.isBlank() || thumbnailCache.get(key) != null || _uiState.value.thumbnails.containsKey(key)) return
        scope.launch(ioDispatcher) {
            val bmp = decodeGalleryBitmap(item, MAX_THUMB_PX, context) ?: return@launch
            thumbnailCache.put(key, bmp)
            _uiState.update { st -> st.copy(thumbnails = st.thumbnails + (key to bmp)) }
        }
    }

    fun updatePreviewMode(mode: SdPreviewMode) {
        val effective = if (mode == SdPreviewMode.TAE && !_uiState.value.taesdInstalled) {
            SdPreviewMode.PROJ
        } else {
            mode
        }
        _uiState.update { it.copy(previewMode = effective) }
        onPreviewModeChanged(effective)
    }

    fun downloadTaesd() {
        val mgr = taesdManager ?: return
        if (_uiState.value.taesdDownloading) return
        _uiState.update { it.copy(taesdDownloading = true, taesdProgress = 0f, statusMessage = "Downloading TAESD 1.3...") }
        scope.launch(ioDispatcher) {
            val res = mgr.download { done, total ->
                val frac = if (total > 0L) (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                _uiState.update { it.copy(taesdProgress = frac) }
            }
            res.onSuccess {
                _uiState.update {
                    it.copy(
                        taesdInstalled = true,
                        taesdDownloading = false,
                        taesdProgress = 1f,
                        useTaesd = true,
                        statusMessage = "TAESD 1.3 ready"
                    )
                }
                onUseTaesdChanged(true)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        taesdDownloading = false,
                        taesdProgress = 0f,
                        statusMessage = "TAESD download failed: ${err.message}"
                    )
                }
            }
        }
    }

    fun cancelGeneration() {
        engine.cancelDiffusion()
        timerJob?.cancel()
        _uiState.update { it.copy(isGenerating = false, isShowingPreview = false, statusMessage = "Generation cancelled") }
        onBusyChanged(false)
    }

    fun syncWithActiveModel(model: InstalledModel?) {
        if (model == null) return
        val detectedType = model.autoDiffusionType ?: _uiState.value.modelType
        _uiState.update { state ->
            state.copy(
                modelType = detectedType,
                supportsImg2Img = model.supportsImg2Img,
                mode = if (detectedType == DiffusionModelTypes.SANA && model.supportsImg2Img) state.mode else "text2img"
            )
        }
    }

    fun updatePrompt(value: String) = _uiState.update { it.copy(prompt = value, statusMessage = null) }
    fun updateNegativePrompt(value: String) = _uiState.update { it.copy(negativePrompt = value) }
    fun updateSteps(value: Int) {
        val clamped = value.coerceIn(1, 20)
        _uiState.update { it.copy(steps = clamped) }
        onStepsChanged(clamped)
    }
    fun updateSampler(samplerId: Int) {
        val clamped = samplerId.coerceIn(0, 5)
        _uiState.update { state ->
            val nextCfg = if (clamped == DiffusionSampler.LCM && state.cfgScale > 1.5f) 1.0f else state.cfgScale
            state.copy(samplerId = clamped, cfgScale = nextCfg)
        }
        onSamplerChanged(clamped)
    }
    fun updateClipSkip(clipSkip: Int) = _uiState.update { it.copy(clipSkip = clipSkip.coerceIn(1, 3)) }
    fun updateSeedText(value: String) = _uiState.update { it.copy(seedText = value) }
    fun toggleLockSeed() = _uiState.update { it.copy(lockSeed = !it.lockSeed) }
    fun randomizeSeed() = _uiState.update {
        if (it.lockSeed) it else it.copy(seedText = Random.nextInt(1, Int.MAX_VALUE).toString())
    }
    fun updateBatchCount(count: Int) = _uiState.update { it.copy(batchCount = count.coerceIn(1, 4)) }
    fun updateOutputFormat(fmt: String) = _uiState.update { it.copy(outputFormat = if (fmt == "JPG") "JPG" else "PNG") }
    fun updateMemoryMode(mode: Int) {
        val valid = if (mode == MemoryMode.BALANCED || mode == MemoryMode.FAST) mode else MemoryMode.LOW_RAM
        _uiState.update { it.copy(memoryMode = valid) }
        onMemoryModeChanged(valid)
    }
    fun updateModelType(type: Int) = _uiState.update {
        val valid = type.coerceIn(0, 2)
        it.copy(
            modelType = valid,
            mode = if (valid == DiffusionModelTypes.SANA && it.supportsImg2Img) it.mode else "text2img"
        )
    }
    fun updateMode(mode: String) = _uiState.update { it.copy(mode = if (mode == "img2img") "img2img" else "text2img") }
    fun updateResolution(width: Int, height: Int) = _uiState.update { it.copy(width = width, height = height) }
    fun updateUseCfg(useCfg: Boolean) = _uiState.update { it.copy(useCfg = useCfg) }
    fun updateCfgScale(scale: Float) = _uiState.update { it.copy(cfgScale = scale.coerceIn(1.0f, 15.0f)) }

    fun attachInputImage(uri: Uri) {
        scope.launch(ioDispatcher) {
            val cachedPath = modelRepository.copyUriToCacheFile(uri, prefix = "sd_ref")
            _uiState.update {
                if (cachedPath != null) it.copy(inputImagePath = cachedPath, mode = "img2img", statusMessage = "Reference image ready")
                else it.copy(statusMessage = "Failed to load reference image")
            }
        }
    }

    fun selectHistoryImage(path: String) {
        val cached = previewCache.get(path)
        _uiState.update { it.copy(latestImagePath = path, previewBitmap = cached ?: it.previewBitmap) }
        if (cached == null) {
            scope.launch(ioDispatcher) {
                val decoded = decodeSampledBitmap(path, MAX_PREVIEW_PX)
                if (decoded != null) {
                    previewCache.put(path, decoded)
                    _uiState.update { state ->
                        if (state.latestImagePath == path) state.copy(previewBitmap = decoded) else state
                    }
                }
            }
        }
    }

    fun ensureThumbnail(path: String) {
        if (thumbnailCache.get(path) != null || _uiState.value.thumbnails.containsKey(path)) return
        scope.launch(ioDispatcher) {
            val decoded = decodeSampledBitmap(path, MAX_THUMB_PX) ?: return@launch
            thumbnailCache.put(path, decoded)
            _uiState.update { state ->
                if (state.thumbnails.containsKey(path)) state
                else state.copy(thumbnails = state.thumbnails + (path to decoded))
            }
        }
    }

    fun refreshHistory() {
        scope.launch(ioDispatcher) {
            val paths = modelRepository.listGeneratedImages().map { it.absolutePath }
            val targetPath = _uiState.value.latestImagePath?.takeIf { File(it).exists() } ?: paths.firstOrNull()
            val preview = targetPath?.let { path ->
                previewCache.get(path) ?: decodeSampledBitmap(path, MAX_PREVIEW_PX)?.also {
                    previewCache.put(path, it)
                }
            }
            val thumbs = buildMap<String, ImageBitmap> {
                for (path in paths.take(12)) {
                    val bmp = thumbnailCache.get(path) ?: decodeSampledBitmap(path, MAX_THUMB_PX)?.also {
                        thumbnailCache.put(path, it)
                    }
                    if (bmp != null) put(path, bmp)
                }
            }
            _uiState.update { state ->
                state.copy(
                    historyImages = paths,
                    latestImagePath = targetPath,
                    previewBitmap = preview ?: state.previewBitmap,
                    thumbnails = state.thumbnails + thumbs
                )
            }
        }
    }

    fun generate() {
        val snapshot = _uiState.value
        if (snapshot.isGenerating) return
        val prompt = snapshot.prompt.trim()
        if (prompt.isEmpty()) {
            _uiState.update { it.copy(statusMessage = "Enter a prompt first.") }
            return
        }
        if (engine.mode.value != EngineMode.DIFFUSION) {
            _uiState.update { it.copy(statusMessage = "Load a Diffusion model in Models tab first.") }
            return
        }
        if (snapshot.mode == "img2img" && snapshot.inputImagePath.isBlank()) {
            _uiState.update { it.copy(statusMessage = "Pick a reference image for img2img.") }
            return
        }

        val baseSeed = snapshot.seedText.trim().toIntOrNull() ?: -1
        val resolvedBaseSeed = if (baseSeed < 0) Random.nextInt(1, Int.MAX_VALUE) else baseSeed
        val isIncognitoRun = snapshot.isIncognito
        val batch = if (isIncognitoRun) 1 else snapshot.batchCount.coerceIn(1, 4)
        val totalSteps = snapshot.steps.coerceIn(1, 20)

        _uiState.update {
            it.copy(
                isGenerating = true,
                isShowingPreview = false,
                incognitoResultReady = false,
                selectedGalleryItem = if (isIncognitoRun) null else it.selectedGalleryItem,
                previewCount = 0,
                progress = 0,
                currentStep = 0,
                secPerStep = 0f,
                etaSeconds = 0,
                rssMb = ProcessMemory.readRssMb(),
                progressLabel = "Step 0/$totalSteps · 0s · RSS ${ProcessMemory.readRssMb()} MB",
                elapsedSeconds = 0,
                statusMessage = null
            )
        }
        onBusyChanged(true)

        timerJob = scope.launch {
            var seconds = 0
            while (true) {
                delay(1_000L)
                seconds++
                val rss = ProcessMemory.readRssMb()
                _uiState.update { state ->
                    val label = formatLiveStatus(
                        imageIndex = 1,
                        batch = batch,
                        step = state.currentStep,
                        totalSteps = totalSteps,
                        secPerStep = state.secPerStep,
                        elapsedSec = seconds,
                        etaSec = state.etaSeconds,
                        rssMb = rss
                    )
                    state.copy(elapsedSeconds = seconds, rssMb = rss, progressLabel = label)
                }
            }
        }

        scope.launch {
            var succeeded = 0
            try {
                for (i in 0 until batch) {
                    val currentSeed = if (snapshot.lockSeed) {
                        resolvedBaseSeed
                    } else {
                        ((resolvedBaseSeed.toLong() + i) % Int.MAX_VALUE).toInt()
                    }
                    val ts = System.currentTimeMillis()
                    val tempPng = if (isIncognitoRun) {
                        val ephDir = (ephemeralCacheDir ?: File(modelRepository.outputsDir.parentFile, "cache/sd_ephemeral")).apply { mkdirs() }
                        File(ephDir, "tmp_${UUID.randomUUID()}.png")
                    } else {
                        File(modelRepository.outputsDir, "sd_${ts}_$i.png")
                    }
                    val denoiseStartNs = System.nanoTime()
                    var lastStepCount = 0

                    val resolvedTaesd = if (snapshot.useTaesd) taesdPathProvider() else null
                    val effectivePreview = if (snapshot.previewMode == SdPreviewMode.TAE && resolvedTaesd == null) {
                        SdPreviewMode.PROJ
                    } else {
                        snapshot.previewMode
                    }
                    val previewPath = if (effectivePreview != SdPreviewMode.OFF && previewCacheDir != null) {
                        previewCacheDir.mkdirs()
                        File(previewCacheDir, "live_preview.png").absolutePath
                    } else {
                        null
                    }
                    val request = DiffusionRunRequest(
                        prompt = prompt,
                        mode = snapshot.mode,
                        inputImagePath = if (snapshot.mode == "img2img") snapshot.inputImagePath else "",
                        outputPath = tempPng.absolutePath,
                        width = snapshot.width,
                        height = snapshot.height,
                        steps = totalSteps,
                        seed = currentSeed,
                        useCfg = snapshot.modelType == DiffusionModelTypes.SANA && snapshot.cfgScale > 1.0f,
                        cfgScale = snapshot.cfgScale,
                        clipSkip = snapshot.clipSkip,
                        negativePrompt = snapshot.negativePrompt.trim(),
                        batchCount = batch,
                        outputFormat = snapshot.outputFormat,
                        samplerId = snapshot.samplerId,
                        taesdPath = resolvedTaesd,
                        previewMode = effectivePreview,
                        previewPath = previewPath,
                        incognito = isIncognitoRun
                    )

                    val ok = engine.runDiffusion(request) { pct ->
                        val clamped = pct.coerceIn(0, 100)
                        val estStep = ((clamped * (totalSteps + 3)) / 100 - 1).coerceIn(0, totalSteps)
                        val elapsedSec = ((System.nanoTime() - denoiseStartNs) / 1_000_000_000f).coerceAtLeast(0.01f)
                        val stepForRate = maxOf(estStep, lastStepCount)
                        lastStepCount = stepForRate
                        val sPerStep = if (stepForRate > 0) elapsedSec / stepForRate else 0f
                        val remainingSteps = (totalSteps - stepForRate).coerceAtLeast(0)
                        val eta = (remainingSteps * sPerStep).toInt()
                        val rss = ProcessMemory.readRssMb()

                        _uiState.update { state ->
                            state.copy(
                                progress = clamped,
                                currentStep = stepForRate,
                                secPerStep = sPerStep,
                                etaSeconds = eta,
                                rssMb = rss,
                                progressLabel = formatLiveStatus(
                                    imageIndex = i + 1,
                                    batch = batch,
                                    step = stepForRate,
                                    totalSteps = totalSteps,
                                    secPerStep = sPerStep,
                                    elapsedSec = state.elapsedSeconds,
                                    etaSec = eta,
                                    rssMb = rss
                                )
                            )
                        }
                    }

                    if (ok && isIncognitoRun) {
                        val ramBmp = lastEphemeralBitmapProvider()
                        incognitoRawBitmap = ramBmp
                        succeeded++
                        val totalSec = _uiState.value.elapsedSeconds
                        val sps = _uiState.value.secPerStep
                        _uiState.update { state ->
                            state.copy(
                                latestImagePath = null,
                                selectedGalleryItem = null,
                                previewBitmap = ramBmp?.asImageBitmap() ?: state.previewBitmap,
                                isShowingPreview = false,
                                incognitoResultReady = ramBmp != null,
                                progress = 100,
                                currentStep = totalSteps,
                                etaSeconds = 0,
                                statusMessage = String.format(
                                    Locale.US,
                                    "RAM only · %.1fs/step · %ds · Not saved",
                                    sps,
                                    totalSec
                                )
                            )
                        }
                    } else if (ok && tempPng.exists()) {
                        val finalFile = withContext(ioDispatcher) {
                            if (snapshot.outputFormat == "JPG") {
                                convertPngToJpg(tempPng) ?: tempPng
                            } else {
                                tempPng
                            }
                        }
                        val path = finalFile.absolutePath
                        val preview = withContext(ioDispatcher) {
                            decodeSampledBitmap(path, MAX_PREVIEW_PX)?.also { previewCache.put(path, it) }
                        }
                        val thumb = withContext(ioDispatcher) {
                            decodeSampledBitmap(path, MAX_THUMB_PX)?.also { thumbnailCache.put(path, it) }
                        }
                        succeeded++
                        val totalSec = _uiState.value.elapsedSeconds
                        val sps = _uiState.value.secPerStep
                        _uiState.update { state ->
                            state.copy(
                                latestImagePath = path,
                                previewBitmap = preview ?: state.previewBitmap,
                                isShowingPreview = false,
                                incognitoResultReady = false,
                                historyImages = listOf(path) + state.historyImages.filterNot { p -> p == path },
                                thumbnails = if (thumb != null) state.thumbnails + (path to thumb) else state.thumbnails,
                                progress = 100,
                                currentStep = totalSteps,
                                etaSeconds = 0,
                                statusMessage = String.format(
                                    Locale.US,
                                    "Saved %d/%d · %.1fs/step · %ds · %d MB",
                                    succeeded,
                                    batch,
                                    sps,
                                    totalSec,
                                    ProcessMemory.readRssMb()
                                )
                            )
                        }
                        refreshGallery()
                    } else {
                        _uiState.update { it.copy(statusMessage = "Image ${i + 1}/$batch failed.") }
                        break
                    }
                }
            } finally {
                timerJob?.cancel()
                _uiState.update { it.copy(isGenerating = false, isShowingPreview = false) }
                onBusyChanged(false)
            }
        }
    }

    private fun formatLiveStatus(
        imageIndex: Int,
        batch: Int,
        step: Int,
        totalSteps: Int,
        secPerStep: Float,
        elapsedSec: Int,
        etaSec: Int,
        rssMb: Int
    ): String {
        val batchPrefix = if (batch > 1) "$imageIndex/$batch · " else ""
        val rate = if (secPerStep > 0f) String.format(Locale.US, "%.1fs/step · ", secPerStep) else ""
        val eta = if (etaSec > 0) "ETA ${etaSec}s · " else ""
        return "${batchPrefix}Step $step/$totalSteps · $rate${elapsedSec}s · $eta$rssMb MB"
    }

    fun saveLatestToGallery(context: Context) {
        val rawIncognito = incognitoRawBitmap
        if (_uiState.value.isIncognito && rawIncognito != null) {
            scope.launch(ioDispatcher) {
                val saved = runCatching {
                    val name = "v8core_${System.currentTimeMillis()}.png"
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, name)
                        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/v8core")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching false
                    resolver.openOutputStream(uri)?.use { out ->
                        rawIncognito.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    true
                }.getOrDefault(false)
                withContext(Dispatchers.Main) {
                    _uiState.update {
                        it.copy(statusMessage = if (saved) "Saved copy to Pictures/v8core" else "Save failed")
                    }
                }
            }
            return
        }
        val path = _uiState.value.latestImagePath ?: return
        val file = File(path)
        if (!file.exists()) return
        val isJpg = file.extension.equals("jpg", ignoreCase = true) || file.extension.equals("jpeg", ignoreCase = true)
        val mime = if (isJpg) "image/jpeg" else "image/png"

        scope.launch(ioDispatcher) {
            val saved = runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
                    put(MediaStore.Images.Media.MIME_TYPE, mime)
                    put(
                        MediaStore.Images.Media.RELATIVE_PATH,
                        "${Environment.DIRECTORY_PICTURES}/v8core"
                    )
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return@runCatching false
                resolver.openOutputStream(uri)?.use { out ->
                    file.inputStream().use { inp -> inp.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                true
            }.getOrDefault(false)

            withContext(Dispatchers.Main) {
                _uiState.update {
                    it.copy(
                        statusMessage = if (saved) "Saved to Pictures/v8core" else "Failed to save image"
                    )
                }
            }
            if (saved) refreshGallery()
        }
    }

    private fun decodeGalleryBitmap(
        item: GalleryImageItem,
        maxDim: Int,
        context: Context? = null
    ): ImageBitmap? {
        if (item.filePath.isNotBlank() && File(item.filePath).exists()) {
            return decodeSampledBitmap(item.filePath, maxDim)
        }
        if (context != null && item.uriString.isNotBlank()) {
            return runCatching {
                val uri = Uri.parse(item.uriString)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDim)
                }
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, opts)?.asImageBitmap()
                }
            }.getOrNull()
        }
        return null
    }

    private fun convertPngToJpg(pngFile: File): File? {
        return runCatching {
            val bmp = BitmapFactory.decodeFile(pngFile.absolutePath) ?: return@runCatching null
            val jpgFile = File(pngFile.parentFile, pngFile.nameWithoutExtension + ".jpg")
            FileOutputStream(jpgFile).use { out ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
            }
            bmp.recycle()
            pngFile.delete()
            jpgFile
        }.getOrNull()
    }

    private fun decodeSampledBitmap(path: String, maxDimensionPx: Int): ImageBitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            val opts = BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(
                    rawWidth = bounds.outWidth,
                    rawHeight = bounds.outHeight,
                    maxDim = maxDimensionPx
                )
            }
            BitmapFactory.decodeFile(path, opts)?.asImageBitmap()
        }.getOrNull()
    }

    private fun calculateInSampleSize(rawWidth: Int, rawHeight: Int, maxDim: Int): Int {
        var inSampleSize = 1
        val largest = maxOf(rawWidth, rawHeight)
        while ((largest / inSampleSize) > maxDim) {
            inSampleSize *= 2
        }
        return inSampleSize
    }

    private companion object {
        const val MAX_PREVIEW_PX = 1024
        const val MAX_THUMB_PX = 192
    }
}
