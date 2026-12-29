package com.v8core.app.ui.diffusion

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import com.v8core.app.data.ModelRepository
import com.v8core.app.engine.EngineMode
import com.v8core.app.engine.InferenceEngine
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
import kotlin.random.Random

data class DiffusionUiState(
    val prompt: String = "",
    val steps: Int = 6,
    val seedText: String = "-1",
    val memoryMode: Int = 0,
    val modelType: Int = 0,
    val isGenerating: Boolean = false,
    val progress: Int = 0,
    val elapsedSeconds: Int = 0,
    val latestImagePath: String? = null,
    val historyImages: List<String> = emptyList(),
    val statusMessage: String? = null
)

class DiffusionViewModel(
    private val engine: InferenceEngine,
    private val modelRepository: ModelRepository,
    private val scope: CoroutineScope,
    private val onBusyChanged: (Boolean) -> Unit = {}
) {
    private val _uiState = MutableStateFlow(DiffusionUiState())
    val uiState: StateFlow<DiffusionUiState> = _uiState.asStateFlow()

    private var timerJob: Job? = null

    init {
        refreshHistory()
    }

    fun updatePrompt(value: String) = _uiState.update { it.copy(prompt = value, statusMessage = null) }
    fun updateSteps(value: Int) = _uiState.update { it.copy(steps = value.coerceIn(1, 30)) }
    fun updateSeedText(value: String) = _uiState.update { it.copy(seedText = value) }
    fun randomizeSeed() = _uiState.update { it.copy(seedText = Random.nextInt(1, Int.MAX_VALUE).toString()) }
    fun updateMemoryMode(mode: Int) = _uiState.update { it.copy(memoryMode = mode.coerceIn(0, 1)) }
    fun updateModelType(type: Int) = _uiState.update { it.copy(modelType = type.coerceIn(0, 2)) }
    fun selectHistoryImage(path: String) = _uiState.update { it.copy(latestImagePath = path) }

    fun refreshHistory() {
        val paths = modelRepository.listGeneratedImages().map { it.absolutePath }
        _uiState.update { state ->
            state.copy(
                historyImages = paths,
                latestImagePath = state.latestImagePath ?: paths.firstOrNull()
            )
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
            _uiState.update { it.copy(statusMessage = "Load a Diffusion model in the Models tab first.") }
            return
        }

        val seed = snapshot.seedText.trim().toIntOrNull() ?: -1
        val outFile = File(modelRepository.outputsDir, "sd_${System.currentTimeMillis()}.png")

        _uiState.update {
            it.copy(
                isGenerating = true,
                progress = 0,
                elapsedSeconds = 0,
                statusMessage = "Generating..."
            )
        }
        onBusyChanged(true)

        timerJob = scope.launch {
            var seconds = 0
            while (true) {
                delay(1_000L)
                seconds++
                _uiState.update { it.copy(elapsedSeconds = seconds) }
            }
        }

        scope.launch {
            try {
                val ok = engine.runDiffusion(
                    prompt = prompt,
                    outputPath = outFile.absolutePath,
                    steps = snapshot.steps,
                    seed = seed,
                    onProgress = { pct ->
                        _uiState.update { it.copy(progress = pct.coerceIn(0, 100)) }
                    }
                )
                if (ok && outFile.exists()) {
                    _uiState.update {
                        it.copy(
                            latestImagePath = outFile.absolutePath,
                            progress = 100,
                            statusMessage = "Saved preview: ${outFile.name}"
                        )
                    }
                    refreshHistory()
                } else {
                    _uiState.update { it.copy(statusMessage = "Diffusion run failed.") }
                }
            } finally {
                timerJob?.cancel()
                _uiState.update { it.copy(isGenerating = false) }
                onBusyChanged(false)
            }
        }
    }

    fun saveLatestToGallery(context: Context) {
        val path = _uiState.value.latestImagePath ?: return
        val file = File(path)
        if (!file.exists()) return

        scope.launch(Dispatchers.IO) {
            val saved = runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, file.name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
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
        }
    }
}
