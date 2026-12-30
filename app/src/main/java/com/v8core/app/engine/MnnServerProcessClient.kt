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
 * Manages the isolated out-of-process `libmnn_server.so` LLM worker.
 * Communicates strictly over localhost HTTP/SSE (127.0.0.1:<ephemeral_port>).
 */
class MnnServerProcessClient(
    private val context: Context
) {
    private val lock = Any()
    @Volatile private var process: Process? = null
    @Volatile private var activePort: Int = -1
    @Volatile private var activeModelPath: String = ""
    @Volatile private var activeConfig: RuntimeConfig = RuntimeConfig()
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

    fun lastLoadDurationMs(): Long = lastLoadMs

    val currentPid: Int
        get() {
            val cached = workerPid
            if (cached > 0) return cached
            val scanned = scanProcForWorkerPid()
            if (scanned > 0) workerPid = scanned
            return scanned
        }

    fun lastServerError(): String? = lastError

    fun currentConfig(): RuntimeConfig = activeConfig

    fun currentModelPath(): String = activeModelPath

    suspend fun load(
        configPath: String,
        config: RuntimeConfig,
        kvReuseOverride: Boolean? = null,
        expectedSizeMb: Float = 0f,
        onLoadState: (EngineLoadState) -> Unit = {}
    ): Boolean {
        unload()
        val loadStartNs = System.nanoTime()
        lastLoadMs = 0L
        loadCancelled.set(false)
        latestFilteredLine = ""
        val modelName = File(configPath).parentFile?.name ?: "MNN"
        val allowKvReuse = kvReuseOverride ?: (config.kvPrefixReuse && shouldUseKvReuse(configPath))
        val cfgSummary = "${config.threads}T · dyo${if (config.dynamicOption == 0) 0 else 8}" +
            (if (allowKvReuse) " · KV reuse" else "") +
            " · ${if (config.pinBigCores) "A53" else "any"}"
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

        val argv = buildArgv(bin.absolutePath, configPath, port, config, allowKvReuse)
        Log.i(TAG, "Starting mnn-server: ${argv.joinToString(" ")}")

        synchronized(logRing) { logRing.clear() }
        lastError = null
        cancelRequested.set(false)

        onLoadState(
            EngineLoadState(
                modelName = modelName,
                backend = "MNN",
                phase = "Spawning worker",
                elapsedMs = 0L,
                expectedSizeMb = expectedSizeMb,
                configSummary = cfgSummary,
                latestLogLine = "Launching $SERVER_LIB_NAME"
            )
        )

        val proc = try {
            ProcessBuilder(argv)
                .redirectErrorStream(true)
                .start()
        } catch (t: Throwable) {
            lastError = "Failed to start libmnn_server.so: ${t.message}"
            Log.e(TAG, lastError!!, t)
            return false
        }

        val pid = extractPid(proc)
        synchronized(lock) {
            process = proc
            activePort = port
            activeModelPath = configPath
            activeConfig = config
            workerPid = pid
        }
        latestFilteredLine = "Spawning $SERVER_LIB_NAME (PID ${if (pid > 0) pid else "?"})"
        startLogDrain(proc)

        val ready = waitForReady(
            proc = proc,
            port = port,
            timeoutMs = READY_TIMEOUT_MS,
            startNs = loadStartNs,
            modelName = modelName,
            expectedSizeMb = expectedSizeMb,
            cfgSummary = cfgSummary,
            onLoadState = onLoadState
        )
        if (loadCancelled.get()) {
            lastError = "Load cancelled"
            unload()
            return false
        }
        if (!ready) {
            val tail = snapshotLogs()
            lastError = if (tail.isNotBlank()) tail else "mnn-server failed to become ready"
            Log.e(TAG, "mnn-server readiness failed (port=$port): $lastError")
            unload()
            return false
        }

        lastLoadMs = ((System.nanoTime() - loadStartNs) / 1_000_000L).coerceAtLeast(0L)
        val livePid = currentPid
        Log.i(
            TAG,
            "mnn-server ready on 127.0.0.1:$port pid=$livePid load=${lastLoadMs}ms rss=${ProcessMemory.readRssMb(livePid)}MB vm=${ProcessMemory.readVmSizeMb(livePid)}MB"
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
        onMemSample: ((rssMb: Int, vszMb: Int) -> Unit)? = null
    ): GenerationStats {
        val port = activePort
        val proc = process
        if (proc == null || !proc.isAlive || port <= 0) {
            val err = lastError ?: "mnn-server is not running"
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
        var serverTimings: SseTimings? = null
        var finishReason: String? = null
        var streamError: String? = null

        val parser = ThinkBlockParser()
        val explicitReasoning = StringBuilder()
        var emittedThinking = ""
        var emittedAnswer = ""
        var inThinking = false

        fun emitParsed(snap: ThinkBlockParser.Snapshot) {
            val fullThinking = if (explicitReasoning.isNotEmpty() && snap.thinking.isNotEmpty()) {
                explicitReasoning.toString() + "\n" + snap.thinking
            } else if (explicitReasoning.isNotEmpty()) {
                explicitReasoning.toString()
            } else {
                snap.thinking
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

        fun maybeEmitProgress(force: Boolean = false) {
            val nowNs = System.nanoTime()
            if (!force && (nowNs - lastEmitNs) < TELEMETRY_INTERVAL_NS) return
            lastEmitNs = nowNs
            val elapsedMs = (nowNs - startNs) / 1_000_000L
            val ttftMs = if (firstTokenNs > 0L) (firstTokenNs - startNs) / 1_000_000L else 0L
            val decodeSec = if (firstTokenNs > 0L) ((nowNs - firstTokenNs) / 1_000_000_000f).coerceAtLeast(0.05f) else 0f
            val tokPerSec = if (chunkCount > 0 && decodeSec > 0f) chunkCount / decodeSec else 0f
            val etaSec = if (tokPerSec > 0.1f && maxNewTokens > chunkCount) {
                ((maxNewTokens - chunkCount) / tokPerSec).toInt()
            } else {
                0
            }
            val phase = when {
                firstTokenNs == 0L -> "PREFILL"
                inThinking -> "THINKING"
                else -> "DECODING"
            }
            val rssSample = ProcessMemory.readRssMb(currentPid)
            val vszSample = ProcessMemory.readVmSizeMb(currentPid)
            onMemSample?.invoke(rssSample, vszSample)
            onEvent(
                LlmEvent.Progress(
                    phase = phase,
                    generatedTokens = chunkCount,
                    promptChars = prompt.length,
                    ttftMs = ttftMs,
                    elapsedMs = elapsedMs,
                    decodeTokPerSec = tokPerSec,
                    etaSec = etaSec,
                    rssMb = rssSample
                )
            )
        }

        val body = buildChatRequestBody(prompt, history, maxNewTokens, config)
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
                        val chunk = MnnServerSseParser.parseLine(line) ?: continue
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
                            val td = chunk.reasoningDelta
                            inThinking = true
                            emittedThinking += td
                            onEvent(LlmEvent.ThinkingDelta(td))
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

        val genTokens = if (serverCompletionTokens > 0) serverCompletionTokens else chunkCount
        val promptTokens = if (serverPromptTokens > 0) {
            serverPromptTokens
        } else {
            val estChars = prompt.length + history.sumOf { it.second.length }
            (estChars / 4).coerceAtLeast(1)
        }

        val prefillUs = when {
            serverTimings != null && serverTimings!!.prefillUs > 0L -> serverTimings!!.prefillUs
            serverTimings != null && serverTimings!!.ppTps > 0f && promptTokens > 0 ->
                ((promptTokens / serverTimings!!.ppTps) * 1_000_000f).toLong().coerceAtLeast(1L)
            else -> wallPrefillUs
        }
        val decodeUs = when {
            serverTimings != null && serverTimings!!.decodeUs > 0L -> serverTimings!!.decodeUs
            serverTimings != null && serverTimings!!.tgTps > 0f && genTokens > 0 ->
                ((genTokens / serverTimings!!.tgTps) * 1_000_000f).toLong().coerceAtLeast(1L)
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
        val ppTps = if (prefillUs > 0L) promptTokens * 1_000_000f / prefillUs else 0f
        val tgTps = if (decodeUs > 0L) genTokens * 1_000_000f / decodeUs else 0f
        Log.i(
            TAG,
            String.format(
                Locale.US,
                "done pid=%d stop=%s prompt=%d gen=%d pp=%.2f tg=%.2f rss=%dMB vm=%dMB",
                pid, stopReason.label, promptTokens, genTokens, ppTps, tgTps, rssMb, vmMb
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

    fun reset(): Boolean {
        val port = activePort
        if (!isRunning || port <= 0) return false
        return try {
            val conn = (URL("http://127.0.0.1:$port/api/reset").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 2_000
                readTimeout = 3_000
                setRequestProperty("Content-Type", "application/json")
            }
            conn.outputStream.use { it.write("{}".toByteArray(Charsets.UTF_8)) }
            val ok = conn.responseCode in 200..299
            conn.disconnect()
            ok
        } catch (_: Throwable) {
            false
        }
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
            Log.i(TAG, "mnn-server stopped (pid=$cachedPid)")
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
            if (probeReady(port, "/api/status") || probeReady(port, "/v1/models")) {
                val pid = currentPid
                onLoadState(
                    EngineLoadState(
                        modelName = modelName,
                        backend = "MNN",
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
            onLoadState(
                EngineLoadState(
                    modelName = modelName,
                    backend = "MNN",
                    phase = if (rss > 20) "Loading weights" else "Spawning worker",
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

    private fun probeReady(port: Int, path: String): Boolean = try {
        val conn = (URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 400
            readTimeout = 400
        }
        val code = conn.responseCode
        conn.disconnect()
        code in 200..299
    } catch (_: Throwable) {
        false
    }

    private fun buildArgv(
        binaryPath: String,
        configPath: String,
        port: Int,
        config: RuntimeConfig,
        allowKvReuse: Boolean
    ): List<String> = buildList {
        add(binaryPath)
        add("-m"); add(configPath)
        add("--host"); add("127.0.0.1")
        add("-p"); add(port.toString())
        add("-t"); add(config.threads.coerceIn(1, 8).toString())
        add("-dyo"); add((if (config.dynamicOption == 0) 0 else 8).toString())
        add("-n"); add(config.maxNewTokens.coerceIn(64, 2048).toString())
        add("--temp"); add(String.format(Locale.US, "%.2f", config.temperature))
        add("--top-p"); add(String.format(Locale.US, "%.2f", config.topP))
        if (allowKvReuse) add("--kv-reuse")
        if (!config.enableThinking) add("--no-think")
        if (!config.pinBigCores) add("--no-pin")
    }

    private fun buildChatRequestBody(
        prompt: String,
        history: List<Pair<String, String>>,
        maxNewTokens: Int,
        config: RuntimeConfig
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
        messages.put(JSONObject().put("role", "user").put("content", prompt))

        return JSONObject()
            .put("model", File(activeModelPath).parentFile?.name ?: "mnn")
            .put("messages", messages)
            .put("stream", true)
            .put("max_tokens", maxNewTokens)
            .put("temperature", config.temperature.toDouble())
            .put("top_p", config.topP.toDouble())
            .put("enable_thinking", config.enableThinking)
            .toString()
    }

    private fun startLogDrain(proc: Process) {
        val id = logThreadCounter.incrementAndGet()
        Thread({
            try {
                BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8)).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        val clean = line.replace(Regex("\u001B\\[[;\\d]*[ -/]*[@-~]"), "").trim()
                        if (clean.isNotEmpty() && !clean.contains("/tmp/mnn_cache") && !clean.contains("affected_cpus")) {
                            latestFilteredLine = clean.take(120)
                        }
                        Log.i(SRV_TAG, line)
                        synchronized(logRing) {
                            if (logRing.size >= LOG_RING_CAPACITY) {
                                logRing.removeFirst()
                            }
                            logRing.addLast(line)
                        }
                    }
                }
            } catch (_: Throwable) {
            }
        }, "v8core-srv-log-$id").apply {
            isDaemon = true
            start()
        }
    }

    private fun snapshotLogs(): String = synchronized(logRing) {
        logRing.joinToString("\n")
    }

    private fun allocateFreePort(): Int = try {
        ServerSocket(0).use { it.localPort }
    } catch (_: Throwable) {
        -1
    }

    private fun extractPid(proc: Process): Int {
        return try {
            val f = proc.javaClass.getDeclaredField("pid")
            f.isAccessible = true
            f.getInt(proc)
        } catch (_: Throwable) {
            scanProcForWorkerPid()
        }
    }

    private fun scanProcForWorkerPid(): Int {
        return try {
            File("/proc").listFiles()?.forEach { dir ->
                val pid = dir.name.toIntOrNull() ?: return@forEach
                val cmdline = runCatching { File(dir, "cmdline").readText() }.getOrDefault("")
                if (cmdline.contains(SERVER_LIB_NAME)) {
                    return pid
                }
            }
            -1
        } catch (_: Throwable) {
            -1
        }
    }

    private fun shouldUseKvReuse(configPath: String): Boolean {
        val dir = File(configPath).parentFile ?: return true
        val llmCfg = runCatching { File(dir, "llm_config.json").readText() }.getOrDefault("")
        val isGemma4 = llmCfg.contains("\"gemma4\"") || configPath.contains("gemma-4", ignoreCase = true)
        val isMix = llmCfg.contains("\"attention_type\"") && llmCfg.contains("\"mix\"")
        return !(isGemma4 || isMix)
    }

    companion object {
        private const val TAG = "v8core_srv_cli"
        private const val SRV_TAG = "v8core_srv"
        private const val SERVER_LIB_NAME = "libmnn_server.so"
        private const val READY_TIMEOUT_MS = 120_000L
        private const val LOG_RING_CAPACITY = 40
        private const val TELEMETRY_INTERVAL_NS = 250_000_000L
        private val logThreadCounter = AtomicInteger(0)
    }
}
