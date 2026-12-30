package com.v8core.app.engine

import android.content.Context
import android.system.Os
import android.system.OsConstants
import android.util.Log
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Isolated out-of-process `libllama_server.so` worker for GGUF LLM inference.
 * Communicates strictly over localhost HTTP/SSE (127.0.0.1:<ephemeral_port>).
 */
class LlamaServerProcessClient(
    private val context: Context
) {
    private val lock = Any()
    @Volatile private var process: Process? = null
    @Volatile private var activePort: Int = -1
    @Volatile private var activeModelPath: String = ""
    @Volatile private var activeMmprojPath: String? = null
    @Volatile private var workerPid: Int = -1
    @Volatile private var activeConnection: HttpURLConnection? = null
    @Volatile private var lastError: String? = null
    @Volatile private var lastLoadMs: Long = 0L
    @Volatile private var latestFilteredLine: String = ""
    private val cancelRequested = AtomicBoolean(false)
    private val loadCancelled = AtomicBoolean(false)
    private val logRing = ArrayDeque<String>(LOG_RING_CAPACITY)

    val isRunning: Boolean
        get() = process?.isAlive == true && activePort > 0

    val supportsVision: Boolean
        get() = isRunning && !activeMmprojPath.isNullOrBlank()

    fun lastLoadDurationMs(): Long = lastLoadMs

    fun lastServerError(): String? = lastError

    val currentPid: Int
        get() {
            val cached = workerPid
            if (cached > 0) return cached
            val scanned = scanProcForWorkerPid()
            if (scanned > 0) workerPid = scanned
            return scanned
        }

    suspend fun load(
        modelPath: String,
        modelName: String,
        expectedSizeMb: Float,
        config: RuntimeConfig,
        pairedMmprojPath: String? = null,
        isBenchmark: Boolean = false,
        onLoadState: (EngineLoadState) -> Unit = {}
    ): Boolean {
        unload()
        val startNs = System.nanoTime()
        lastLoadMs = 0L
        loadCancelled.set(false)
        cancelRequested.set(false)
        latestFilteredLine = ""

        val bin = File(context.applicationInfo.nativeLibraryDir, SERVER_LIB_NAME)
        if (!bin.exists()) {
            lastError = "Missing ${bin.absolutePath}"
            Log.e(TAG, lastError!!)
            return false
        }
        val port = allocateFreePort()
        if (port <= 0) {
            lastError = "Failed to allocate local port"
            Log.e(TAG, lastError!!)
            return false
        }

        val validMmproj = pairedMmprojPath?.takeIf { it.isNotBlank() && File(it).exists() }
        val effectiveFa = config.flashAttention || config.kvCacheQuant != KvCacheQuant.F16
        val cfgSummary = buildConfigSummary(config, effectiveFa, validMmproj != null, isBenchmark)
        val allowPin = config.pinBigCores && config.threads <= 4 && config.prefillThreads <= 4
        val rawArgv = buildArgv(bin.absolutePath, modelPath, port, config, validMmproj, isBenchmark = isBenchmark)
        val wrappedArgv = CpuAffinityHelper.wrap(rawArgv, allowPin)
        val usedTaskset = wrappedArgv !== rawArgv && wrappedArgv.size > rawArgv.size

        // Attempt 0: requested (+ optional taskset), Attempt 1: without taskset if cpuset denied,
        // Attempt 2: safe baseline (f16, FA off) if an architecture rejects quantized KV/FA flags.
        val attempts = buildList {
            add(wrappedArgv to "requested")
            if (usedTaskset) add(rawArgv to "no-taskset")
            if (config.kvCacheQuant != KvCacheQuant.F16 || effectiveFa) {
                val safeCfg = config.copy(kvCacheQuant = KvCacheQuant.F16, flashAttention = false)
                val safeRaw = buildArgv(bin.absolutePath, modelPath, port, safeCfg, validMmproj, isBenchmark = isBenchmark)
                add(safeRaw to "safe-f16")
            }
        }

        var ready = false
        for ((idx, pair) in attempts.withIndex()) {
            val (argv, label) = pair
            if (idx > 0) {
                Log.w(TAG, "Retrying llama-server ($label)")
            }
            Log.i(TAG, "Starting llama-server: ${argv.joinToString(" ")}")

            synchronized(logRing) { logRing.clear() }
            lastError = null

            onLoadState(
                EngineLoadState(
                    modelName = modelName,
                    backend = BACKEND_LABEL,
                    phase = "Spawning worker",
                    elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L),
                    expectedSizeMb = expectedSizeMb,
                    configSummary = cfgSummary,
                    latestLogLine = "Launching $SERVER_LIB_NAME ($label)"
                )
            )

            val proc = try {
                ProcessBuilder(argv)
                    .redirectErrorStream(true)
                    .start()
            } catch (t: Throwable) {
                lastError = "Failed to start $SERVER_LIB_NAME: ${t.message}"
                Log.e(TAG, lastError!!, t)
                return false
            }

            val pid = extractPid(proc)
            synchronized(lock) {
                process = proc
                activePort = port
                activeModelPath = modelPath
                activeMmprojPath = validMmproj
                workerPid = pid
            }
            latestFilteredLine = "Spawning $SERVER_LIB_NAME (PID ${if (pid > 0) pid else "?"})"
            startLogDrain(proc)

            ready = waitForReady(
                proc = proc,
                port = port,
                timeoutMs = READY_TIMEOUT_MS,
                startNs = startNs,
                modelName = modelName,
                expectedSizeMb = expectedSizeMb,
                cfgSummary = cfgSummary,
                onLoadState = onLoadState
            )
            if (ready || loadCancelled.get()) break
            val tail = snapshotLogs()
            val canRetryTaskset = idx == 0 && usedTaskset && tail.contains("taskset:", ignoreCase = true)
            val canRetrySafe = label != "safe-f16" && attempts.any { it.second == "safe-f16" } &&
                (tail.contains("flash", ignoreCase = true) || tail.contains("cache-type", ignoreCase = true) ||
                    tail.contains("quant", ignoreCase = true) || tail.contains("unsupported", ignoreCase = true) ||
                    tail.contains("invalid argument", ignoreCase = true))
            if (canRetryTaskset || canRetrySafe) {
                Log.w(TAG, "llama-server attempt '$label' failed: ${tail.takeLast(180)}")
                unload()
                loadCancelled.set(false)
                cancelRequested.set(false)
                continue
            }
            break
        }
        if (loadCancelled.get()) {
            lastError = "Load cancelled"
            unload()
            return false
        }
        if (!ready) {
            val tail = snapshotLogs()
            lastError = if (tail.isNotBlank()) tail else "llama-server failed to become ready"
            Log.e(TAG, "llama-server readiness failed (port=$port): $lastError")
            unload()
            return false
        }

        lastLoadMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
        val livePid = currentPid
        Log.i(
            TAG,
            "llama-server ready on 127.0.0.1:$port pid=$livePid load=${lastLoadMs}ms rss=${ProcessMemory.readRssMb(livePid)}MB vm=${ProcessMemory.readVmSizeMb(livePid)}MB"
        )
        return true
    }

    fun cancelLoad() {
        loadCancelled.set(true)
        unload()
    }

    fun generateStream(
        prompt: String,
        history: List<Pair<String, String>>,
        maxNewTokens: Int,
        config: RuntimeConfig,
        onEvent: (LlmEvent) -> Unit,
        onMemSample: ((rssMb: Int, vszMb: Int) -> Unit)? = null,
        imageBase64Jpeg: String? = null,
        cachePrompt: Boolean = config.kvPrefixReuse
    ): GenerationStats {
        val port = activePort
        val proc = process
        if (proc == null || !proc.isAlive || port <= 0) {
            val err = lastError ?: "llama-server is not running"
            onEvent(LlmEvent.Failed(err))
            return GenerationStats(stopReason = StopReason.ERROR, rssMb = ProcessMemory.readRssMb(currentPid))
        }

        cancelRequested.set(false)
        val startNs = System.nanoTime()
        var firstTokenNs = 0L
        var lastEmitNs = 0L
        var chunkCount = 0
        var serverPromptTokens = 0
        var serverCompletionTokens = 0
        var serverTimings: LlamaSseTimings? = null
        var finishReason: String? = null
        var streamError: String? = null

        val parser = ThinkBlockParser()
        val explicitReasoning = StringBuilder()
        var emittedThinking = ""
        var emittedAnswer = ""
        var inThinking = false

        fun emitParsed(snap: ThinkBlockParser.Snapshot) {
            val fullThinking = when {
                explicitReasoning.isNotEmpty() && snap.thinking.isNotEmpty() -> "$explicitReasoning\n${snap.thinking}"
                explicitReasoning.isNotEmpty() -> explicitReasoning.toString()
                else -> snap.thinking
            }
            inThinking = snap.isThinkingActive
            if (snap.answer.length < emittedAnswer.length ||
                !snap.answer.startsWith(emittedAnswer) ||
                fullThinking.length < emittedThinking.length ||
                !fullThinking.startsWith(emittedThinking)
            ) {
                onEvent(LlmEvent.ContentReplaced(fullThinking, snap.answer, snap.isThinkingActive))
            } else {
                val td = fullThinking.substring(emittedThinking.length)
                val ad = snap.answer.substring(emittedAnswer.length)
                if (td.isNotEmpty()) onEvent(LlmEvent.ThinkingDelta(td))
                if (ad.isNotEmpty()) onEvent(LlmEvent.AnswerDelta(ad))
            }
            emittedThinking = fullThinking
            emittedAnswer = snap.answer
        }

        fun maybeEmitProgress() {
            val nowNs = System.nanoTime()
            if ((nowNs - lastEmitNs) < TELEMETRY_INTERVAL_NS) return
            lastEmitNs = nowNs
            val elapsedMs = (nowNs - startNs) / 1_000_000L
            val ttftMs = if (firstTokenNs > 0L) (firstTokenNs - startNs) / 1_000_000L else 0L
            val decodeSec = if (firstTokenNs > 0L) ((nowNs - firstTokenNs) / 1_000_000_000f).coerceAtLeast(0.05f) else 0f
            val tokPerSec = if (chunkCount > 0 && decodeSec > 0f) chunkCount / decodeSec else 0f
            val etaSec = if (tokPerSec > 0.1f && maxNewTokens > chunkCount) ((maxNewTokens - chunkCount) / tokPerSec).toInt() else 0
            val phase = when {
                firstTokenNs == 0L -> "PREFILL"
                inThinking -> "THINKING"
                else -> "DECODING"
            }
            val pid = currentPid
            val rss = ProcessMemory.readRssMb(pid)
            val vsz = ProcessMemory.readVmSizeMb(pid)
            onMemSample?.invoke(rss, vsz)
            onEvent(
                LlmEvent.Progress(
                    phase = phase,
                    generatedTokens = chunkCount,
                    promptChars = prompt.length,
                    ttftMs = ttftMs,
                    elapsedMs = elapsedMs,
                    decodeTokPerSec = tokPerSec,
                    etaSec = etaSec,
                    rssMb = rss
                )
            )
        }

        val body = buildChatRequestBody(
            modelName = File(activeModelPath).nameWithoutExtension.ifBlank { "gguf" },
            prompt = prompt,
            history = history,
            maxNewTokens = maxNewTokens,
            config = config,
            imageBase64Jpeg = imageBase64Jpeg,
            cachePrompt = cachePrompt
        )
        var conn: HttpURLConnection? = null
        try {
            val url = URL("http://127.0.0.1:$port/v1/chat/completions")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 10_000
                readTimeout = 0
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "text/event-stream")
            }
            activeConnection = conn

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(body)
                writer.flush()
            }

            val code = conn.responseCode
            if (code !in 200..299) {
                val errBody = runCatching {
                    (conn.errorStream ?: conn.inputStream)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                }.getOrDefault("")
                streamError = "HTTP $code: ${errBody.take(240)}"
                Log.e(TAG, streamError!!)
            } else {
                BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8), 4096).use { reader ->
                    while (!cancelRequested.get()) {
                        val line = reader.readLine() ?: break
                        val chunk = LlamaServerSseParser.parseLine(line) ?: continue
                        if (chunk.error != null) {
                            streamError = chunk.error
                            break
                        }
                        if (chunk.promptTokens > 0) serverPromptTokens = chunk.promptTokens
                        if (chunk.completionTokens > 0) serverCompletionTokens = chunk.completionTokens
                        if (chunk.timings != null) serverTimings = chunk.timings
                        if (chunk.finishReason != null) finishReason = chunk.finishReason

                        if (chunk.reasoningDelta.isNotEmpty()) {
                            if (firstTokenNs == 0L) firstTokenNs = System.nanoTime()
                            chunkCount++
                            explicitReasoning.append(chunk.reasoningDelta)
                            inThinking = true
                            emittedThinking += chunk.reasoningDelta
                            onEvent(LlmEvent.ThinkingDelta(chunk.reasoningDelta))
                            maybeEmitProgress()
                        }
                        if (chunk.contentDelta.isNotEmpty()) {
                            if (firstTokenNs == 0L) firstTokenNs = System.nanoTime()
                            chunkCount++
                            emitParsed(parser.append(chunk.contentDelta))
                            maybeEmitProgress()
                        }
                        if (chunk.isDone) break
                    }
                }
            }
        } catch (t: Throwable) {
            if (!cancelRequested.get()) {
                val tail = if (!proc.isAlive) snapshotLogs().takeLast(240) else ""
                streamError = listOfNotNull(t.message, tail.takeIf { it.isNotBlank() }).joinToString(" | ")
                Log.e(TAG, "Stream error: $streamError")
            }
        } finally {
            activeConnection = null
            runCatching { conn?.disconnect() }
        }

        emitParsed(parser.finish())

        val endNs = System.nanoTime()
        val cancelled = cancelRequested.get()
        if (streamError != null && !cancelled && chunkCount == 0) {
            onEvent(LlmEvent.Failed(streamError!!))
        }

        val wallTotalUs = ((endNs - startNs) / 1_000L).coerceAtLeast(0L)
        val wallPrefillUs = if (firstTokenNs > 0L) ((firstTokenNs - startNs) / 1_000L).coerceAtLeast(1L) else wallTotalUs
        val wallDecodeUs = if (firstTokenNs > 0L) ((endNs - firstTokenNs) / 1_000L).coerceAtLeast(0L) else 0L

        val genTokens = when {
            serverTimings != null && serverTimings!!.predictedN > 0 -> serverTimings!!.predictedN
            serverCompletionTokens > 0 -> serverCompletionTokens
            else -> chunkCount
        }
        val promptTokens = when {
            serverTimings != null && serverTimings!!.promptN > 0 -> serverTimings!!.promptN
            serverPromptTokens > 0 -> serverPromptTokens
            else -> ((prompt.length + history.sumOf { it.second.length }) / 4).coerceAtLeast(1)
        }

        val prefillUs = when {
            serverTimings != null && serverTimings!!.promptUs > 0L -> serverTimings!!.promptUs
            serverTimings != null && serverTimings!!.promptPerSecond > 0f && promptTokens > 0 ->
                ((promptTokens / serverTimings!!.promptPerSecond) * 1_000_000f).toLong().coerceAtLeast(1L)
            else -> wallPrefillUs
        }
        val decodeUs = when {
            serverTimings != null && serverTimings!!.predictedUs > 0L -> serverTimings!!.predictedUs
            serverTimings != null && serverTimings!!.predictedPerSecond > 0f && genTokens > 0 ->
                ((genTokens / serverTimings!!.predictedPerSecond) * 1_000_000f).toLong().coerceAtLeast(1L)
            else -> wallDecodeUs
        }

        val stopReason = when {
            cancelled -> StopReason.USER_CANCEL
            streamError != null -> StopReason.ERROR
            finishReason == "length" -> StopReason.MAX_TOKENS
            else -> StopReason.EOS
        }

        val pid = currentPid
        val rssMb = ProcessMemory.readRssMb(pid)
        val vmMb = ProcessMemory.readVmSizeMb(pid)
        onMemSample?.invoke(rssMb, vmMb)
        Log.i(
            TAG,
            String.format(
                Locale.US,
                "done pid=%d stop=%s prompt=%d gen=%d pp=%.2f tg=%.2f rss=%dMB vm=%dMB",
                pid,
                stopReason.label,
                promptTokens,
                genTokens,
                if (prefillUs > 0L) promptTokens * 1_000_000f / prefillUs else 0f,
                if (decodeUs > 0L) genTokens * 1_000_000f / decodeUs else 0f,
                rssMb,
                vmMb
            )
        )

        return GenerationStats(
            promptTokens = promptTokens,
            generatedTokens = genTokens,
            prefillUs = prefillUs,
            decodeUs = decodeUs,
            cancelled = cancelled,
            stopReason = stopReason,
            rssMb = rssMb
        )
    }

    fun stop() {
        cancelRequested.set(true)
        runCatching { activeConnection?.disconnect() }
        activeConnection = null
    }

    fun unload() {
        stop()
        val proc: Process?
        val cachedPid: Int
        synchronized(lock) {
            proc = process
            cachedPid = workerPid
            process = null
            activePort = -1
            activeModelPath = ""
            activeMmprojPath = null
            workerPid = -1
        }
        if (proc != null) {
            runCatching { proc.destroy() }
            val exited = runCatching { proc.waitFor(500L, TimeUnit.MILLISECONDS) }.getOrDefault(false)
            if (!exited || proc.isAlive) {
                runCatching { proc.destroyForcibly() }
                if (cachedPid > 0) {
                    runCatching { Os.kill(cachedPid, OsConstants.SIGKILL) }
                }
                runCatching { proc.waitFor(500L, TimeUnit.MILLISECONDS) }
            }
            Log.i(TAG, "llama-server stopped (pid=$cachedPid)")
        } else if (cachedPid > 0) {
            runCatching { Os.kill(cachedPid, OsConstants.SIGKILL) }
        }
    }

    private suspend fun waitForReady(
        proc: Process,
        port: Int,
        timeoutMs: Long,
        startNs: Long,
        modelName: String,
        expectedSizeMb: Float,
        cfgSummary: String,
        onLoadState: (EngineLoadState) -> Unit
    ): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (loadCancelled.get() || !proc.isAlive) return false
            val code = probeHealth(port)
            if (code in 200..299) {
                val pid = currentPid
                onLoadState(
                    EngineLoadState(
                        modelName = modelName,
                        backend = BACKEND_LABEL,
                        phase = "Warming server",
                        elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L),
                        workerPid = pid.takeIf { it > 0 },
                        liveRssMb = ProcessMemory.readRssMb(pid),
                        liveVszMb = ProcessMemory.readVmSizeMb(pid),
                        expectedSizeMb = expectedSizeMb,
                        configSummary = cfgSummary,
                        latestLogLine = latestFilteredLine
                    )
                )
                return true
            }
            val pid = currentPid
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
            val rss = ProcessMemory.readRssMb(pid)
            val phase = if (code == 503 || rss > 40) "Loading weights" else "Warming server"
            onLoadState(
                EngineLoadState(
                    modelName = modelName,
                    backend = BACKEND_LABEL,
                    phase = phase,
                    elapsedMs = elapsedMs,
                    workerPid = pid.takeIf { it > 0 },
                    liveRssMb = rss,
                    liveVszMb = ProcessMemory.readVmSizeMb(pid),
                    expectedSizeMb = expectedSizeMb,
                    configSummary = cfgSummary,
                    latestLogLine = latestFilteredLine
                )
            )
            delay(250L)
        }
        return false
    }

    private fun probeHealth(port: Int): Int = try {
        val conn = (URL("http://127.0.0.1:$port/health").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 400
            readTimeout = 400
        }
        val code = conn.responseCode
        conn.disconnect()
        code
    } catch (_: Throwable) {
        -1
    }

    private fun startLogDrain(proc: Process) {
        val id = logThreadCounter.incrementAndGet()
        Thread({
            try {
                BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8)).use { reader ->
                    while (true) {
                        val raw = reader.readLine() ?: break
                        val clean = filterLogLine(raw)
                        if (clean.isNotEmpty()) {
                            latestFilteredLine = clean
                        }
                        Log.i(SRV_TAG, raw)
                        synchronized(logRing) {
                            if (logRing.size >= LOG_RING_CAPACITY) logRing.removeFirst()
                            logRing.addLast(raw)
                        }
                    }
                }
            } catch (_: Throwable) {
            }
        }, "v8core-llama-log-$id").apply {
            isDaemon = true
            start()
        }
    }

    private fun filterLogLine(raw: String): String {
        val stripped = ANSI_REGEX.replace(raw, "").trim()
        if (stripped.isEmpty()) return ""
        return stripped.take(120)
    }

    private fun snapshotLogs(): String = synchronized(logRing) { logRing.joinToString("\n") }

    private fun allocateFreePort(): Int = try {
        ServerSocket(0).use { it.localPort }
    } catch (_: Throwable) {
        -1
    }

    private fun extractPid(proc: Process): Int = try {
        val f = proc.javaClass.getDeclaredField("pid")
        f.isAccessible = true
        f.getInt(proc)
    } catch (_: Throwable) {
        scanProcForWorkerPid()
    }

    private fun scanProcForWorkerPid(): Int = try {
        File("/proc").listFiles()?.forEach { dir ->
            val pid = dir.name.toIntOrNull() ?: return@forEach
            val cmdline = runCatching { File(dir, "cmdline").readText() }.getOrDefault("")
            if (cmdline.contains(SERVER_LIB_NAME)) return pid
        }
        -1
    } catch (_: Throwable) {
        -1
    }

    companion object {
        const val BACKEND_LABEL = "llama.cpp"
        private const val TAG = "v8core_llama_cli"
        private const val SRV_TAG = "v8core_llama"
        private const val SERVER_LIB_NAME = "libllama_server.so"
        private const val DEFAULT_CTX = 2048
        private const val READY_TIMEOUT_MS = 120_000L
        private const val LOG_RING_CAPACITY = 40
        private const val TELEMETRY_INTERVAL_NS = 250_000_000L
        private val ANSI_REGEX = Regex("\u001B\\[[;\\d]*[ -/]*[@-~]")
        private val logThreadCounter = AtomicInteger(0)

        fun shouldPinBigCores(config: RuntimeConfig): Boolean =
            config.pinBigCores && config.threads <= 4 && config.prefillThreads <= 4

        fun buildConfigSummary(
            config: RuntimeConfig,
            effectiveFa: Boolean,
            hasVision: Boolean,
            isBenchmark: Boolean
        ): String = buildList {
            add("${config.threads}T")
            if (config.prefillThreads != config.threads) add("tb${config.prefillThreads}")
            add("ctx ${config.contextSize}")
            add("${config.kvCacheQuant.label} KV")
            if (effectiveFa) add("FA")
            if (!isBenchmark && config.kvPrefixReuse) add("reuse")
            if (hasVision) add("vision")
        }.joinToString(" · ")

        fun buildArgv(
            binaryPath: String,
            modelPath: String,
            port: Int,
            config: RuntimeConfig,
            mmprojPath: String? = null,
            isBenchmark: Boolean = false
        ): List<String> = buildList {
            val effectiveFa = config.flashAttention || config.kvCacheQuant != KvCacheQuant.F16
            add(binaryPath)
            add("-m"); add(modelPath)
            if (!mmprojPath.isNullOrBlank()) {
                add("--mmproj"); add(mmprojPath)
            }
            add("--host"); add("127.0.0.1")
            add("--port"); add(port.toString())
            add("-t"); add(config.threads.coerceIn(1, 8).toString())
            add("-tb"); add(config.prefillThreads.coerceIn(1, 8).toString())
            add("-c"); add(config.contextSize.coerceIn(2048, 8192).toString())
            add("-ub"); add("256")
            add("--flash-attn"); add(if (effectiveFa) "on" else "off")
            if (config.kvCacheQuant != KvCacheQuant.F16) {
                add("-ctk"); add(config.kvCacheQuant.cliArg)
                add("-ctv"); add(config.kvCacheQuant.cliArg)
            }
            add("--cache-reuse"); add(if (!isBenchmark && config.kvPrefixReuse) "256" else "0")
            add("--jinja")
            if (config.mmapMode == MmapMode.OFF) {
                add("--no-mmap")
            }
        }

        fun buildChatRequestBody(
            modelName: String,
            prompt: String,
            history: List<Pair<String, String>>,
            maxNewTokens: Int,
            config: RuntimeConfig,
            imageBase64Jpeg: String? = null,
            cachePrompt: Boolean = config.kvPrefixReuse
        ): String {
            val messages = JSONArray()
            if (config.systemPrompt.isNotBlank()) {
                messages.put(JSONObject().put("role", "system").put("content", config.systemPrompt))
            }
            for ((role, content) in history) {
                if (content.isNotBlank() && (role == "user" || role == "assistant")) {
                    messages.put(JSONObject().put("role", role).put("content", content))
                }
            }
            val userMsg = JSONObject().put("role", "user")
            if (!imageBase64Jpeg.isNullOrBlank()) {
                val parts = JSONArray()
                    .put(
                        JSONObject()
                            .put("type", "image_url")
                            .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$imageBase64Jpeg"))
                    )
                    .put(
                        JSONObject()
                            .put("type", "text")
                            .put("text", prompt)
                    )
                userMsg.put("content", parts)
            } else {
                userMsg.put("content", prompt)
            }
            messages.put(userMsg)

            return JSONObject()
                .put("model", modelName.ifBlank { "gguf" })
                .put("messages", messages)
                .put("stream", true)
                .put("stream_options", JSONObject().put("include_usage", true))
                .put("timings_per_token", false)
                .put("cache_prompt", cachePrompt)
                .put("max_tokens", maxNewTokens)
                .put("temperature", config.temperature.toDouble())
                .put("top_p", config.topP.toDouble())
                .toString()
        }
    }
}
