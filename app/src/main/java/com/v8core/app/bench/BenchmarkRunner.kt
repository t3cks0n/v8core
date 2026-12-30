package com.v8core.app.bench

import android.content.Context
import android.util.Log
import com.v8core.app.data.InstalledModel
import com.v8core.app.engine.KvCacheQuant
import com.v8core.app.engine.LlamaServerProcessClient
import com.v8core.app.engine.LlmEvent
import com.v8core.app.engine.MnnServerProcessClient
import com.v8core.app.engine.ProcessMemory
import com.v8core.app.engine.RuntimeConfig
import com.v8core.app.engine.StopReason
import com.v8core.app.service.InferenceForegroundService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Runs deterministic isolated-worker benchmarks on one or more MNN LLM models.
 * Shares zero native memory with Chat or Diffusion by unloading the active engine first.
 */
class BenchmarkRunner(
    private val context: Context,
    private val repository: BenchmarkRepository,
    private val scope: CoroutineScope,
    private val unloadActiveEngine: suspend () -> Unit,
    private val onBusyChanged: (Boolean) -> Unit,
    private val onRecordSaved: (BenchmarkRecord) -> Unit = {}
) {
    private val appContext = context.applicationContext
    private val worker = MnnServerProcessClient(appContext)
    private val llamaWorker = LlamaServerProcessClient(appContext)
    private val cancelRequested = AtomicBoolean(false)
    private var activeJob: Job? = null

    private val _progress = MutableStateFlow(BenchmarkProgress())
    val progress: StateFlow<BenchmarkProgress> = _progress.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    val isRunning: Boolean
        get() = _progress.value.isActive

    fun start(models: List<InstalledModel>, config: BenchmarkConfig) {
        if (models.isEmpty() || isRunning) return
        cancelRequested.set(false)
        _lastError.value = null
        // Transition synchronously so callers polling progress right after start() never see stale DONE.
        _progress.value = BenchmarkProgress(
            modelName = models.first().name,
            phase = BenchmarkPhase.UNLOADING,
            totalModels = models.size,
            totalRepeats = config.repeats.coerceIn(1, 3),
            targetTgTokens = config.tgTarget,
            statusLine = "Reclaiming active engine memory..."
        )
        onBusyChanged(true)

        activeJob = scope.launch(Dispatchers.IO) {
            InferenceForegroundService.start(
                appContext,
                title = "v8core Benchmark",
                detail = "Running ${models.first().name}",
                incognito = false
            )
            try {
                _progress.value = BenchmarkProgress(
                    modelName = models.first().name,
                    phase = BenchmarkPhase.UNLOADING,
                    totalModels = models.size,
                    totalRepeats = config.repeats.coerceIn(1, 3),
                    targetTgTokens = config.tgTarget,
                    statusLine = "Reclaiming active engine memory..."
                )
                unloadActiveEngine()

                val safeRepeats = config.repeats.coerceIn(1, 3)
                val prompt = BenchmarkPromptBuilder.buildPrompt(config.ppTarget)
                val runtimeCfg = RuntimeConfig(
                    threads = config.threads.coerceIn(1, 8),
                    prefillThreads = config.prefillThreads.coerceIn(1, 8),
                    dynamicOption = if (config.dynamicOption == 0) 0 else 8,
                    kvCacheQuant = KvCacheQuant.fromCliArg(config.kvCacheQuant),
                    flashAttention = config.flashAttention,
                    kvPrefixReuse = false,
                    pinBigCores = config.pinBigCores,
                    maxNewTokens = config.tgTarget.coerceIn(16, 512),
                    temperature = 0.0f,
                    topP = 1.0f,
                    systemPrompt = "",
                    enableThinking = false
                )

                for ((idx, model) in models.withIndex()) {
                    if (cancelRequested.get()) throw CancellationException("Cancelled")
                    InferenceForegroundService.update(
                        appContext,
                        title = "v8core Benchmark (${idx + 1}/${models.size})",
                        detail = model.name,
                        incognito = false
                    )
                    runSingleModel(
                        model = model,
                        config = config,
                        runtimeCfg = runtimeCfg,
                        prompt = prompt,
                        modelIdx = idx + 1,
                        totalModels = models.size,
                        repeats = safeRepeats
                    )
                }

                _progress.value = _progress.value.copy(
                    phase = BenchmarkPhase.DONE,
                    statusLine = "Completed ${models.size} model${if (models.size > 1) "s" else ""}"
                )
                Log.i(TAG, "Benchmark suite DONE (${models.size} model(s))")
            } catch (_: CancellationException) {
                worker.unload()
                llamaWorker.unload()
                _progress.value = _progress.value.copy(
                    phase = BenchmarkPhase.CANCELLED,
                    statusLine = "Benchmark cancelled"
                )
                Log.i(TAG, "Benchmark cancelled")
            } catch (t: Throwable) {
                worker.unload()
                llamaWorker.unload()
                val msg = t.message ?: "Benchmark failed"
                _lastError.value = msg
                _progress.value = _progress.value.copy(
                    phase = BenchmarkPhase.ERROR,
                    statusLine = msg
                )
                Log.e(TAG, "Benchmark error: $msg", t)
            } finally {
                worker.unload()
                llamaWorker.unload()
                InferenceForegroundService.stop(appContext)
                onBusyChanged(false)
            }
        }
    }

    fun cancel() {
        cancelRequested.set(true)
        worker.stop()
        llamaWorker.stop()
        worker.unload()
        llamaWorker.unload()
        activeJob?.cancel()
        onBusyChanged(false)
        _progress.value = _progress.value.copy(
            phase = BenchmarkPhase.CANCELLED,
            statusLine = "Benchmark cancelled"
        )
    }

    fun clearError() {
        _lastError.value = null
    }

    private suspend fun runSingleModel(
        model: InstalledModel,
        config: BenchmarkConfig,
        runtimeCfg: RuntimeConfig,
        prompt: String,
        modelIdx: Int,
        totalModels: Int,
        repeats: Int
    ) {
        val isGguf = model.backendTag.equals("GGUF", ignoreCase = true)
        val startLoadNs = System.nanoTime()
        val tickerJob = scope.launch(Dispatchers.IO) {
            while (isActive) {
                val elapsedSec = (System.nanoTime() - startLoadNs) / 1_000_000_000f
                val pid = if (isGguf) llamaWorker.currentPid else worker.currentPid
                _progress.value = BenchmarkProgress(
                    modelName = model.name,
                    phase = BenchmarkPhase.LOADING,
                    currentRepeat = 0,
                    totalRepeats = repeats,
                    currentModelIdx = modelIdx,
                    totalModels = totalModels,
                    loadMs = ((System.nanoTime() - startLoadNs) / 1_000_000L),
                    liveRssMb = ProcessMemory.readRssMb(pid),
                    liveVszMb = ProcessMemory.readVmSizeMb(pid),
                    targetTgTokens = config.tgTarget,
                    statusLine = String.format(Locale.US, "LOADING (%s) · %.1fs", if (isGguf) "llama.cpp" else "MNN", elapsedSec)
                )
                delay(250L)
            }
        }

        val loaded = try {
            if (isGguf) {
                llamaWorker.load(
                    modelPath = model.path,
                    modelName = model.name,
                    expectedSizeMb = model.validation.sizeMb,
                    config = runtimeCfg,
                    isBenchmark = true
                )
            } else {
                worker.load(
                    configPath = model.configPath,
                    config = runtimeCfg,
                    kvReuseOverride = config.kvReuse,
                    expectedSizeMb = model.validation.sizeMb
                )
            }
        } finally {
            tickerJob.cancel()
        }

        if (cancelRequested.get()) throw CancellationException("Cancelled")
        if (!loaded) {
            val err = (if (isGguf) llamaWorker.lastServerError() else worker.lastServerError()) ?: "Failed to load ${model.name}"
            throw IllegalStateException(err)
        }

        val loadMs = if (isGguf) llamaWorker.lastLoadDurationMs() else worker.lastLoadDurationMs()
        val samples = mutableListOf<BenchmarkRunSample>()
        fun activePid() = if (isGguf) llamaWorker.currentPid else worker.currentPid
        var overallPeakRss = ProcessMemory.readRssMb(activePid())
        var overallPeakVsz = ProcessMemory.readVmSizeMb(activePid())

        try {
            for (r in 1..repeats) {
                if (cancelRequested.get()) throw CancellationException("Cancelled")
                if (!isGguf && (!config.kvReuse || r > 1)) {
                    worker.reset()
                }

                val runPeakRss = AtomicInteger(ProcessMemory.readRssMb(activePid()))
                val runPeakVsz = AtomicInteger(ProcessMemory.readVmSizeMb(activePid()))

                _progress.value = BenchmarkProgress(
                    modelName = model.name,
                    phase = BenchmarkPhase.RUNNING_PREFILL,
                    currentRepeat = r,
                    totalRepeats = repeats,
                    currentModelIdx = modelIdx,
                    totalModels = totalModels,
                    loadMs = loadMs,
                    liveRssMb = runPeakRss.get(),
                    liveVszMb = runPeakVsz.get(),
                    genTokensSoFar = 0,
                    targetTgTokens = config.tgTarget,
                    statusLine = "RUN $r/$repeats · PREFILL"
                )

                val onEv: (LlmEvent) -> Unit = { ev ->
                    if (ev is LlmEvent.Progress) {
                        val pid = activePid()
                        val rss = maxOf(ev.rssMb, ProcessMemory.readRssMb(pid))
                        val vsz = ProcessMemory.readVmSizeMb(pid)
                        runPeakRss.accumulateAndGet(rss, ::maxOf)
                        runPeakVsz.accumulateAndGet(vsz, ::maxOf)
                        val phase = if (ev.generatedTokens > 0) BenchmarkPhase.RUNNING_DECODE else BenchmarkPhase.RUNNING_PREFILL
                        val livePp = if (ev.ttftMs > 0L) (config.ppTarget * 1000f) / ev.ttftMs.toFloat() else 0f
                        _progress.value = BenchmarkProgress(
                            modelName = model.name,
                            phase = phase,
                            currentRepeat = r,
                            totalRepeats = repeats,
                            currentModelIdx = modelIdx,
                            totalModels = totalModels,
                            loadMs = loadMs,
                            livePpTps = livePp,
                            liveTgTps = ev.decodeTokPerSec,
                            liveRssMb = rss,
                            liveVszMb = vsz,
                            genTokensSoFar = ev.generatedTokens,
                            targetTgTokens = config.tgTarget,
                            statusLine = if (phase == BenchmarkPhase.RUNNING_DECODE) {
                                "RUN $r/$repeats · DECODE ${ev.generatedTokens}/${config.tgTarget}"
                            } else {
                                "RUN $r/$repeats · PREFILL"
                            }
                        )
                    }
                }
                val onMem: (Int, Int) -> Unit = { rss, vsz ->
                    runPeakRss.accumulateAndGet(rss, ::maxOf)
                    runPeakVsz.accumulateAndGet(vsz, ::maxOf)
                }

                val stats = if (isGguf) {
                    llamaWorker.generateStream(
                        prompt = prompt,
                        history = emptyList(),
                        maxNewTokens = config.tgTarget,
                        config = runtimeCfg,
                        onEvent = onEv,
                        onMemSample = onMem,
                        cachePrompt = false
                    )
                } else {
                    worker.generateStream(prompt, emptyList(), config.tgTarget, runtimeCfg, onEv, onMem)
                }

                if (cancelRequested.get()) throw CancellationException("Cancelled")
                if (stats.stopReason == StopReason.ERROR && stats.generatedTokens == 0) {
                    throw IllegalStateException("Worker stream error during run $r for ${model.name}")
                }

                overallPeakRss = maxOf(overallPeakRss, runPeakRss.get(), stats.rssMb)
                overallPeakVsz = maxOf(overallPeakVsz, runPeakVsz.get())

                samples.add(
                    BenchmarkRunSample(
                        runIndex = r,
                        promptTokens = stats.promptTokens,
                        genTokens = stats.generatedTokens,
                        ppTps = stats.prefillTokensPerSecond,
                        tgTps = stats.decodeTokensPerSecond,
                        ttftMs = stats.ttftMs,
                        totalMs = stats.totalMs,
                        peakRssMb = maxOf(runPeakRss.get(), stats.rssMb),
                        peakVszMb = runPeakVsz.get()
                    )
                )
            }
        } finally {
            worker.unload()
            llamaWorker.unload()
        }

        val avgPp = samples.map { it.ppTps }.average().toFloat()
        val avgTg = samples.map { it.tgTps }.average().toFloat()
        val avgTtft = samples.map { it.ttftMs }.average().toLong()

        val record = BenchmarkRecord(
            id = UUID.randomUUID().toString(),
            modelName = model.name,
            modelPath = model.path,
            modelSizeMb = model.validation.sizeMb,
            timestampMs = System.currentTimeMillis(),
            ppTarget = config.ppTarget,
            tgTarget = config.tgTarget,
            threads = runtimeCfg.threads,
            dynamicOption = runtimeCfg.dynamicOption,
            pinBigCores = runtimeCfg.pinBigCores,
            loadMs = loadMs,
            avgPpTps = avgPp,
            avgTgTps = avgTg,
            avgTtftMs = avgTtft,
            peakRssMb = overallPeakRss,
            peakVszMb = overallPeakVsz,
            samples = samples,
            backend = if (isGguf) "GGUF" else "MNN",
            kvCacheQuant = if (isGguf) runtimeCfg.kvCacheQuant.cliArg else "f16",
            flashAttention = if (isGguf) (runtimeCfg.flashAttention || runtimeCfg.kvCacheQuant != KvCacheQuant.F16) else false,
            prefillThreads = if (isGguf) runtimeCfg.prefillThreads else runtimeCfg.threads
        )
        repository.save(record)
        onRecordSaved(record)
        Log.i(
            TAG,
            String.format(
                Locale.US,
                "BENCH_DONE model=%s pp=%.2f tg=%.2f load=%dms rss=%dMB vsz=%dMB repeats=%d",
                record.modelName, record.avgPpTps, record.avgTgTps, record.loadMs,
                record.peakRssMb, record.peakVszMb, samples.size
            )
        )
    }

    private companion object {
        const val TAG = "v8core_bench"
    }
}
