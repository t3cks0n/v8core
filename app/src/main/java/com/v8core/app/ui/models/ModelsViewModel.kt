package com.v8core.app.ui.models

import android.net.Uri
import com.v8core.app.V8CoreApplication
import com.v8core.app.data.InstalledModel
import com.v8core.app.data.ModelKind
import com.v8core.app.data.ModelRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

enum class ModelFilter(val label: String) {
    ALL("All"),
    LLM("LLM"),
    DIFFUSION("Diffusion")
}

data class ModelsUiState(
    val models: List<InstalledModel> = emptyList(),
    val filter: ModelFilter = ModelFilter.ALL,
    val adbPath: String = "",
    val hasAllFilesAccess: Boolean = false,
    val customRoots: Set<String> = emptySet(),
    val isImporting: Boolean = false,
    val importFileName: String = "",
    val importProgress: Float = 0f,
    val statusMessage: String? = null
) {
    val filteredModels: List<InstalledModel>
        get() = when (filter) {
            ModelFilter.ALL -> models
            ModelFilter.LLM -> models.filter { it.kind == ModelKind.LLM }
            ModelFilter.DIFFUSION -> models.filter { it.kind == ModelKind.DIFFUSION }
        }
}

class ModelsViewModel(
    private val app: V8CoreApplication,
    private val scope: CoroutineScope
) {
    private val _uiState = MutableStateFlow(
        ModelsUiState(
            adbPath = app.modelRepository.adbPushPath(),
            hasAllFilesAccess = app.hasAllFilesAccess()
        )
    )
    val uiState: StateFlow<ModelsUiState> = _uiState.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) {
            app.settingsRepository.customModelRootsFlow.collect { roots ->
                _uiState.update { it.copy(customRoots = roots) }
                rescanInternal(roots)
            }
        }
    }

    fun setFilter(filter: ModelFilter) {
        _uiState.update { it.copy(filter = filter) }
    }

    fun clearStatus() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun rescan() {
        scope.launch(Dispatchers.IO) {
            val roots = app.settingsRepository.customModelRootsFlow.first()
            rescanInternal(roots)
        }
    }

    private fun rescanInternal(customRoots: Set<String>) {
        val granted = app.hasAllFilesAccess()
        val found = app.modelRepository.scanModels(
            customRoots = customRoots,
            hasAllFilesAccess = granted
        )
        _uiState.update {
            it.copy(
                models = found,
                adbPath = app.modelRepository.adbPushPath(),
                hasAllFilesAccess = granted,
                customRoots = customRoots
            )
        }
    }

    fun linkFolderFromUri(treeUri: Uri): Boolean {
        val resolved = app.modelRepository.resolveTreeUriToPath(treeUri)
        if (resolved == null) {
            _uiState.update {
                it.copy(statusMessage = "Not a shared /storage path. Use 'Copy via SAF' or enter path manually.")
            }
            return false
        }
        addCustomRootPath(resolved)
        return true
    }

    fun addCustomRootPath(path: String) {
        val cleaned = path.trim().trimEnd('/')
        if (cleaned.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            val dir = File(cleaned)
            if (!dir.exists() || !dir.isDirectory) {
                _uiState.update { it.copy(statusMessage = "Folder not found: $cleaned") }
                return@launch
            }
            app.settingsRepository.addCustomModelRoot(cleaned)
            _uiState.update { it.copy(statusMessage = "Linked in-place root: $cleaned") }
        }
    }

    fun removeCustomRoot(path: String) {
        scope.launch(Dispatchers.IO) {
            app.settingsRepository.removeCustomModelRoot(path)
            _uiState.update { it.copy(statusMessage = "Unlinked root: $path") }
        }
    }

    fun loadModel(model: InstalledModel, onLoaded: (ModelKind) -> Unit = {}) {
        if (model.backendTag == "GGUF") {
            _uiState.update { it.copy(statusMessage = "sd.cpp / llama.cpp backend pending") }
            return
        }
        if (!model.validation.isValid) {
            _uiState.update { it.copy(statusMessage = "Cannot load: ${model.validation.summary}") }
            return
        }
        scope.launch {
            _uiState.update { it.copy(statusMessage = "Loading ${model.name}...") }
            val ok = app.loadModel(model)
            _uiState.update {
                it.copy(
                    statusMessage = if (ok) "Loaded ${model.name}" else "Failed to load ${model.name}"
                )
            }
            if (ok) onLoaded(model.kind)
        }
    }

    fun unload() {
        scope.launch {
            app.unloadActiveModel()
            _uiState.update { it.copy(statusMessage = "Native engine unloaded") }
        }
    }

    fun deleteModel(model: InstalledModel) {
        scope.launch(Dispatchers.IO) {
            if (app.activeModel.value?.id == model.id) {
                app.unloadActiveModel()
            }
            val deleted = app.modelRepository.deleteModel(model)
            val roots = app.settingsRepository.customModelRootsFlow.first()
            rescanInternal(roots)
            _uiState.update {
                it.copy(
                    statusMessage = if (deleted) "Deleted ${model.name}" else "Failed to delete ${model.name}"
                )
            }
        }
    }

    fun importFolder(treeUri: Uri, kind: ModelKind) {
        if (_uiState.value.isImporting) return
        _uiState.update {
            it.copy(
                isImporting = true,
                importProgress = 0f,
                importFileName = "Scanning folder...",
                statusMessage = null
            )
        }
        scope.launch(Dispatchers.IO) {
            val imported = runCatching {
                app.modelRepository.importFromTreeUri(treeUri, kind) { fileName, copied, total ->
                    val frac = if (total > 0L) (copied.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                    _uiState.update {
                        it.copy(importFileName = fileName, importProgress = frac)
                    }
                }
            }.getOrNull()

            val roots = app.settingsRepository.customModelRootsFlow.first()
            rescanInternal(roots)
            _uiState.update {
                it.copy(
                    isImporting = false,
                    importProgress = 0f,
                    importFileName = "",
                    statusMessage = imported?.let { m ->
                        "Copied ${m.name} (${m.validation.summary})"
                    } ?: "Import failed"
                )
            }
        }
    }

    fun defaultSharedRoot(): String = ModelRepository.DEFAULT_SHARED_ROOT
}
