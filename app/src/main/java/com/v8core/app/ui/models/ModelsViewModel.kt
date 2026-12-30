package com.v8core.app.ui.models

import android.net.Uri
import com.v8core.app.V8CoreApplication
import com.v8core.app.data.InstalledModel
import com.v8core.app.data.ModelKind
import com.v8core.app.data.ModelRepository
import com.v8core.app.engine.RuntimeConfig
import com.v8core.app.hf.HfBrowseCategory
import com.v8core.app.hf.HfDownloadManager
import com.v8core.app.hf.HfDownloadState
import com.v8core.app.hf.HfFileEntry
import com.v8core.app.hf.HfParamFilter
import com.v8core.app.hf.HfRepoDetail
import com.v8core.app.hf.HfRepoKind
import com.v8core.app.hf.HfRepoSummary
import com.v8core.app.hf.HfRepoTree
import com.v8core.app.hf.HfSortOrder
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
    MNN("MNN"),
    GGUF("GGUF"),
    SD("SD")
}

enum class ModelsPane(val label: String) {
    LOCAL("Local"),
    HUB("Hub")
}

data class ModelsUiState(
    val pane: ModelsPane = ModelsPane.LOCAL,
    val models: List<InstalledModel> = emptyList(),
    val filter: ModelFilter = ModelFilter.ALL,
    val adbPath: String = "",
    val hasAllFilesAccess: Boolean = false,
    val customRoots: Set<String> = emptySet(),
    val isImporting: Boolean = false,
    val importFileName: String = "",
    val importProgress: Float = 0f,
    val statusMessage: String? = null,
    // Hugging Face Hub state
    val hfCategory: HfBrowseCategory = HfBrowseCategory.MNN,
    val hfParamFilter: HfParamFilter = HfParamFilter.UNDER_4B,
    val hfSortOrder: HfSortOrder = HfSortOrder.DOWNLOADS,
    val hfQuery: String = "",
    val hfToken: String = "",
    val hfEndpoint: String = "https://huggingface.co",
    val hfLoading: Boolean = false,
    val hfError: String? = null,
    val hfResults: List<HfRepoSummary> = emptyList(),
    val hfDetailRepo: HfRepoSummary? = null,
    val hfLoadingDetailRepoId: String? = null,
    val hfDetails: Map<String, HfRepoDetail> = emptyMap(),
    val hfExpandedRepoId: String? = null,
    val hfLoadingTreeRepoId: String? = null,
    val hfTrees: Map<String, HfRepoTree> = emptyMap(),
    val hfDownloads: Map<String, HfDownloadState> = emptyMap()
) {
    val filteredModels: List<InstalledModel>
        get() = when (filter) {
            ModelFilter.ALL -> models
            ModelFilter.MNN -> models.filter { it.kind == ModelKind.LLM && it.backendTag.equals("MNN", ignoreCase = true) }
            ModelFilter.GGUF -> models.filter { it.kind == ModelKind.LLM && it.backendTag.equals("GGUF", ignoreCase = true) }
            ModelFilter.SD -> models.filter { it.kind == ModelKind.DIFFUSION }
        }
}

class ModelsViewModel(
    private val app: V8CoreApplication,
    private val scope: CoroutineScope
) {
    private val _uiState = MutableStateFlow(
        ModelsUiState(
            adbPath = app.modelRepository.adbPushPath(),
            hasAllFilesAccess = app.hasAllFilesAccess(),
            hfToken = app.latestHfToken,
            hfEndpoint = app.latestHfEndpoint
        )
    )
    val uiState: StateFlow<ModelsUiState> = _uiState.asStateFlow()

    private var initialHubLoaded = false

    init {
        scope.launch(Dispatchers.IO) {
            app.settingsRepository.customModelRootsFlow.collect { roots ->
                _uiState.update { it.copy(customRoots = roots) }
                rescanInternal(roots)
            }
        }
        scope.launch {
            app.settingsRepository.hfTokenFlow.collect { tok ->
                _uiState.update { it.copy(hfToken = tok) }
            }
        }
        scope.launch {
            app.settingsRepository.hfEndpointFlow.collect { ep ->
                _uiState.update { it.copy(hfEndpoint = ep) }
            }
        }
        scope.launch {
            app.hfDownloadManager.downloads.collect { map ->
                _uiState.update { it.copy(hfDownloads = map) }
            }
        }
        scope.launch(Dispatchers.IO) {
            app.modelsRefreshTrigger.collect { tick ->
                if (tick > 0) {
                    val roots = app.settingsRepository.customModelRootsFlow.first()
                    rescanInternal(roots)
                }
            }
        }
    }

    fun setPane(pane: ModelsPane) {
        _uiState.update { it.copy(pane = pane) }
        if (pane == ModelsPane.HUB && !initialHubLoaded) {
            initialHubLoaded = true
            searchHub()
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
        if (!model.validation.isValid) {
            _uiState.update { it.copy(statusMessage = "Cannot load: ${model.validation.summary}") }
            return
        }
        scope.launch {
            _uiState.update { it.copy(statusMessage = null) }
            val ok = app.loadModel(model)
            _uiState.update {
                it.copy(
                    statusMessage = if (ok) {
                        if (model.kind == ModelKind.DIFFUSION) "Selected ${model.name}" else "Loaded ${model.name}"
                    } else {
                        app.engine.lastError() ?: "Failed to load ${model.name}"
                    }
                )
            }
            if (ok) onLoaded(model.kind)
        }
    }

    fun reloadActiveLlm(newConfig: RuntimeConfig) {
        val active = app.activeModel.value ?: return
        scope.launch {
            _uiState.update { it.copy(statusMessage = "Reloading ${active.name}...") }
            val ok = app.reloadActiveLlm(newConfig)
            _uiState.update {
                it.copy(
                    statusMessage = if (ok) "Reloaded ${active.name}" else "Failed to reload ${active.name}"
                )
            }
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

    // ---- Hugging Face Hub ----

    fun updateHfQuery(query: String) {
        _uiState.update { it.copy(hfQuery = query) }
    }

    fun setHfCategory(category: HfBrowseCategory) {
        _uiState.update { it.copy(hfCategory = category) }
        initialHubLoaded = true
        searchHub()
    }

    fun setHfParamFilter(filter: HfParamFilter) {
        _uiState.update { it.copy(hfParamFilter = filter) }
        initialHubLoaded = true
        searchHub()
    }

    fun setHfSortOrder(sort: HfSortOrder) {
        _uiState.update { it.copy(hfSortOrder = sort) }
        initialHubLoaded = true
        searchHub()
    }

    fun saveHfSettings(token: String, endpoint: String) {
        scope.launch(Dispatchers.IO) {
            app.settingsRepository.saveHfSettings(token, endpoint)
            _uiState.update { it.copy(statusMessage = "Saved Hub settings") }
        }
    }

    fun searchHub() {
        val snap = _uiState.value
        _uiState.update { it.copy(hfLoading = true, hfError = null) }
        scope.launch(Dispatchers.IO) {
            val result = runCatching {
                app.hfHubClient.searchModels(
                    category = snap.hfCategory,
                    query = snap.hfQuery,
                    paramFilter = snap.hfParamFilter,
                    sortOrder = snap.hfSortOrder
                )
            }
            result.onSuccess { list ->
                _uiState.update {
                    it.copy(hfLoading = false, hfResults = list, hfError = null)
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(hfLoading = false, hfError = err.message ?: "Hub request failed")
                }
            }
        }
    }

    fun toggleInspectRepo(repoId: String) {
        val current = _uiState.value.hfExpandedRepoId
        if (current == repoId) {
            _uiState.update { it.copy(hfExpandedRepoId = null) }
            return
        }
        _uiState.update { it.copy(hfExpandedRepoId = repoId, hfError = null) }
        if (_uiState.value.hfTrees.containsKey(repoId)) return
        _uiState.update { it.copy(hfLoadingTreeRepoId = repoId) }
        scope.launch(Dispatchers.IO) {
            val res = runCatching { app.hfHubClient.fetchRepoTree(repoId) }
            res.onSuccess { tree ->
                _uiState.update { state ->
                    state.copy(
                        hfLoadingTreeRepoId = null,
                        hfTrees = state.hfTrees + (repoId to tree)
                    )
                }
            }.onFailure { err ->
                _uiState.update { state ->
                    state.copy(
                        hfLoadingTreeRepoId = null,
                        hfError = err.message ?: "Failed to inspect repo"
                    )
                }
            }
        }
    }

    fun destinationRootForDownload(): File {
        return if (app.hasAllFilesAccess()) {
            File(ModelRepository.DEFAULT_SHARED_ROOT)
        } else {
            app.modelRepository.externalModelsRoot ?: app.modelRepository.internalModelsRoot
        }
    }

    fun openRepoDetail(repo: HfRepoSummary) {
        _uiState.update { it.copy(hfDetailRepo = repo, hfError = null) }
        if (_uiState.value.hfDetails.containsKey(repo.repoId)) return
        _uiState.update { it.copy(hfLoadingDetailRepoId = repo.repoId) }
        scope.launch(Dispatchers.IO) {
            val res = runCatching { app.hfHubClient.fetchRepoDetail(repo.repoId) }
            res.onSuccess { detail ->
                _uiState.update { state ->
                    state.copy(
                        hfLoadingDetailRepoId = null,
                        hfDetails = state.hfDetails + (repo.repoId to detail),
                        hfTrees = state.hfTrees + (repo.repoId to detail.tree)
                    )
                }
            }.onFailure { err ->
                _uiState.update { state ->
                    state.copy(
                        hfLoadingDetailRepoId = null,
                        hfError = err.message ?: "Failed to load repo details"
                    )
                }
            }
        }
    }

    fun closeRepoDetail() {
        _uiState.update { it.copy(hfDetailRepo = null) }
    }

    fun destinationDirForRepo(kind: HfRepoKind): File {
        val base = destinationRootForDownload()
        return when (kind) {
            HfRepoKind.SD_CHECKPOINT -> File(base, "imagemodels")
            else -> base
        }
    }

    fun startHfSelectedDownload(
        repoId: String,
        repoKind: HfRepoKind,
        files: List<HfFileEntry>,
        singleFileMode: Boolean
    ) {
        val destDir = destinationDirForRepo(repoKind)
        app.hfDownloadManager.startSelectedFilesDownload(
            repoId = repoId,
            files = files,
            destDir = destDir,
            singleFileMode = singleFileMode
        )
    }

    fun startHfDownload(tree: HfRepoTree) {
        val destRoot = destinationDirForRepo(tree.repoKind)
        app.hfDownloadManager.startDownload(tree, destRoot)
    }

    fun pauseHfDownload(repoId: String) = app.hfDownloadManager.pauseDownload(repoId)
    fun resumeHfDownload(repoId: String) = app.hfDownloadManager.resumeDownload(repoId)
    fun cancelHfDownload(repoId: String) = app.hfDownloadManager.cancelDownload(repoId)

    fun findInstalledForRepo(repoId: String): InstalledModel? {
        val folder = HfDownloadManager.safeFolderName(repoId)
        return _uiState.value.models.firstOrNull {
            it.name.equals(folder, ignoreCase = true)
        }
    }

    fun defaultSharedRoot(): String = ModelRepository.DEFAULT_SHARED_ROOT
}
