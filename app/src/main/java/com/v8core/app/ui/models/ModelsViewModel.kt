package com.v8core.app.ui.models

import android.net.Uri
import com.v8core.app.V8CoreApplication
import com.v8core.app.data.InstalledModel
import com.v8core.app.data.ModelKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ModelFilter(val label: String) {
    ALL("All"),
    LLM("LLM"),
    DIFFUSION("Diffusion")
}

data class ModelsUiState(
    val models: List<InstalledModel> = emptyList(),
    val filter: ModelFilter = ModelFilter.ALL,
    val adbPath: String = "",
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
        ModelsUiState(adbPath = app.modelRepository.adbPushPath())
    )
    val uiState: StateFlow<ModelsUiState> = _uiState.asStateFlow()

    init {
        rescan()
    }

    fun setFilter(filter: ModelFilter) {
        _uiState.update { it.copy(filter = filter) }
    }

    fun clearStatus() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun rescan() {
        scope.launch(Dispatchers.IO) {
            val found = app.modelRepository.scanModels()
            _uiState.update {
                it.copy(
                    models = found,
                    adbPath = app.modelRepository.adbPushPath()
                )
            }
        }
    }

    fun loadModel(model: InstalledModel, onLoaded: (ModelKind) -> Unit = {}) {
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
            val updated = app.modelRepository.scanModels()
            _uiState.update {
                it.copy(
                    models = updated,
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

            val updated = app.modelRepository.scanModels()
            _uiState.update {
                it.copy(
                    isImporting = false,
                    importProgress = 0f,
                    importFileName = "",
                    models = updated,
                    statusMessage = imported?.let { m ->
                        "Imported ${m.name} (${m.validation.summary})"
                    } ?: "Import failed"
                )
            }
        }
    }
}
