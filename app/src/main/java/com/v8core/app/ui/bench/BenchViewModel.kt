package com.v8core.app.ui.bench

import com.v8core.app.V8CoreApplication
import com.v8core.app.bench.BenchmarkConfig
import com.v8core.app.bench.BenchmarkModelGroup
import com.v8core.app.bench.BenchmarkPreset
import com.v8core.app.bench.BenchmarkProgress
import com.v8core.app.bench.BenchmarkRecord
import com.v8core.app.bench.BenchmarkRepository
import com.v8core.app.bench.BenchmarkSort
import com.v8core.app.data.InstalledModel
import com.v8core.app.data.ModelKind
import com.v8core.app.engine.KvCacheQuant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BenchUiState(
    val config: BenchmarkConfig = BenchmarkConfig(),
    val availableModels: List<InstalledModel> = emptyList(),
    val selectedModel: InstalledModel? = null,
    val records: List<BenchmarkRecord> = emptyList(),
    val sort: BenchmarkSort = BenchmarkSort.FASTEST_TG,
    val expandedGroupKeys: Set<String> = emptySet(),
    val expandedRecordId: String? = null,
    val progress: BenchmarkProgress = BenchmarkProgress(),
    val lastError: String? = null,
    val toastMessage: String? = null
) {
    val sortedRecords: List<BenchmarkRecord>
        get() = BenchmarkRepository.sortRecords(records, sort)

    val groupedModels: List<BenchmarkModelGroup>
        get() = BenchmarkRepository.groupBenchmarkRecords(records, sort)

    val isRunning: Boolean
        get() = progress.isActive

    val maxTgTps: Float
        get() = groupedModels.maxOfOrNull { it.bestTgRun.avgTgTps }?.takeIf { it > 0f } ?: 1f

    val maxPpTps: Float
        get() = groupedModels.maxOfOrNull { it.bestPpRun.avgPpTps }?.takeIf { it > 0f } ?: 1f
}

class BenchViewModel(
    private val app: V8CoreApplication,
    private val scope: CoroutineScope
) {
    private val _uiState = MutableStateFlow(BenchUiState())
    val uiState: StateFlow<BenchUiState> = _uiState.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) {
            val loaded = app.benchmarkRepository.loadAll()
            _uiState.update { it.copy(records = loaded) }
        }
        scope.launch(Dispatchers.IO) {
            refreshModels()
        }
        scope.launch(Dispatchers.IO) {
            app.modelsRefreshTrigger.collect { tick ->
                if (tick > 0) refreshModels()
            }
        }
        scope.launch {
            app.benchmarkRunner.progress.collect { prog ->
                val prevPhase = _uiState.value.progress.phase
                _uiState.update { it.copy(progress = prog) }
                if (prog.phase == com.v8core.app.bench.BenchmarkPhase.DONE && prevPhase != prog.phase) {
                    val refreshed = app.benchmarkRepository.loadAll()
                    _uiState.update { it.copy(records = refreshed) }
                }
            }
        }
        scope.launch {
            app.benchmarkRunner.lastError.collect { err ->
                _uiState.update { it.copy(lastError = err) }
            }
        }
    }

    fun refreshModels() {
        scope.launch(Dispatchers.IO) {
            val roots = app.settingsRepository.customModelRootsFlow.first()
            val models = app.modelRepository.scanModels(
                customRoots = roots,
                hasAllFilesAccess = app.hasAllFilesAccess()
            ).filter {
                it.kind == ModelKind.LLM &&
                    it.validation.isValid &&
                    !it.backendTag.equals("SAFETENSORS", ignoreCase = true) &&
                    !it.backendTag.equals("CKPT", ignoreCase = true)
            }.sortedWith(
                compareBy<InstalledModel> { it.backendTag.equals("GGUF", ignoreCase = true) }
                    .thenBy { it.validation.sizeMb }
            )

            _uiState.update { state ->
                val stillPresent = models.firstOrNull { it.path == state.selectedModel?.path }
                val fallback = models.firstOrNull { it.name.contains("DAN-Qwen3-1.7B", ignoreCase = true) }
                    ?: models.firstOrNull()
                state.copy(
                    availableModels = models,
                    selectedModel = stillPresent ?: fallback
                )
            }
        }
    }

    fun selectModel(model: InstalledModel) {
        _uiState.update { it.copy(selectedModel = model) }
    }

    fun selectPreset(preset: BenchmarkPreset) {
        _uiState.update {
            it.copy(
                config = it.config.copy(
                    preset = preset,
                    ppTarget = preset.ppTarget,
                    tgTarget = preset.tgTarget
                )
            )
        }
    }

    fun setRepeats(repeats: Int) {
        _uiState.update { it.copy(config = it.config.copy(repeats = repeats.coerceIn(1, 3))) }
    }

    fun setThreads(threads: Int) {
        val clamped = threads.coerceIn(1, 8)
        _uiState.update { it.copy(config = it.config.copy(threads = clamped, prefillThreads = maxOf(clamped, it.config.prefillThreads).coerceAtMost(8))) }
    }

    fun setDynamicOption(dyo: Int) {
        _uiState.update { it.copy(config = it.config.copy(dynamicOption = if (dyo == 0) 0 else 8)) }
    }

    fun setKvCacheQuant(quant: KvCacheQuant) {
        _uiState.update {
            it.copy(
                config = it.config.copy(
                    kvCacheQuant = quant.cliArg,
                    flashAttention = if (quant != KvCacheQuant.F16) true else it.config.flashAttention
                )
            )
        }
    }

    fun toggleFlashAttention() {
        _uiState.update { st ->
            val nextFa = !st.config.flashAttention
            st.copy(
                config = st.config.copy(
                    flashAttention = nextFa,
                    kvCacheQuant = if (!nextFa) KvCacheQuant.F16.cliArg else st.config.kvCacheQuant
                )
            )
        }
    }

    fun togglePinBigCores() {
        _uiState.update { it.copy(config = it.config.copy(pinBigCores = !it.config.pinBigCores)) }
    }

    fun setSort(sort: BenchmarkSort) {
        _uiState.update { it.copy(sort = sort) }
    }

    fun toggleGroupExpanded(modelName: String) {
        _uiState.update { st ->
            val next = if (modelName in st.expandedGroupKeys) st.expandedGroupKeys - modelName else st.expandedGroupKeys + modelName
            st.copy(expandedGroupKeys = next)
        }
    }

    fun toggleExpanded(id: String) {
        _uiState.update {
            it.copy(expandedRecordId = if (it.expandedRecordId == id) null else id)
        }
    }

    fun deleteGroup(group: BenchmarkModelGroup) {
        scope.launch {
            var latest = _uiState.value.records
            for (r in group.runs) {
                latest = app.benchmarkRepository.delete(r.id)
            }
            _uiState.update { st ->
                st.copy(
                    records = latest,
                    expandedGroupKeys = st.expandedGroupKeys - group.modelName,
                    expandedRecordId = if (group.runs.any { it.id == st.expandedRecordId }) null else st.expandedRecordId
                )
            }
        }
    }

    fun runSelected() {
        val model = _uiState.value.selectedModel
        if (model == null) {
            _uiState.update { it.copy(toastMessage = "No valid MNN LLM model selected") }
            return
        }
        app.benchmarkRunner.start(listOf(model), _uiState.value.config)
    }

    fun runAllSmall() {
        val targets = _uiState.value.availableModels.filter { it.validation.sizeMb <= 1536f }
        if (targets.isEmpty()) {
            _uiState.update { it.copy(toastMessage = "No MNN LLMs <= 1.5 GB found") }
            return
        }
        app.benchmarkRunner.start(targets, _uiState.value.config)
    }

    fun stopBenchmark() {
        app.benchmarkRunner.cancel()
    }

    fun deleteRecord(id: String) {
        scope.launch {
            val updated = app.benchmarkRepository.delete(id)
            _uiState.update {
                it.copy(
                    records = updated,
                    expandedRecordId = if (it.expandedRecordId == id) null else it.expandedRecordId
                )
            }
        }
    }

    fun restoreDeletedRecord(record: BenchmarkRecord) {
        scope.launch {
            val updated = app.benchmarkRepository.save(record)
            _uiState.update { it.copy(records = updated) }
        }
    }

    fun clearAllRecords() {
        scope.launch {
            val updated = app.benchmarkRepository.clearAll()
            _uiState.update { it.copy(records = updated, expandedRecordId = null) }
        }
    }

    fun exportMarkdown(): String =
        BenchmarkRepository.exportMarkdownTable(_uiState.value.sortedRecords)

    fun showToast(msg: String) {
        _uiState.update { it.copy(toastMessage = msg) }
    }

    fun clearToast() {
        _uiState.update { it.copy(toastMessage = null) }
    }

    fun dismissError() {
        app.benchmarkRunner.clearError()
        _uiState.update { it.copy(lastError = null) }
    }
}
