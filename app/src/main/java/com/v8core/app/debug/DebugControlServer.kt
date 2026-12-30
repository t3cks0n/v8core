package com.v8core.app.debug

import android.util.Log
import com.v8core.app.V8CoreApplication
import com.v8core.app.bench.BenchmarkConfig
import com.v8core.app.bench.BenchmarkPhase
import com.v8core.app.bench.BenchmarkPreset
import com.v8core.app.bench.BenchmarkRecord
import com.v8core.app.data.ChatMessage
import com.v8core.app.data.ChatRepository
import com.v8core.app.data.ChatSession
import com.v8core.app.engine.DiffusionRunRequest
import com.v8core.app.engine.DiffusionSampler
import com.v8core.app.engine.EngineLoadState
import com.v8core.app.engine.KvCacheQuant
import com.v8core.app.engine.LlmEvent
import com.v8core.app.engine.ProcessMemory
import com.v8core.app.engine.RuntimeConfig
import com.v8core.app.engine.SdPreviewMode
import com.v8core.app.service.InferenceForegroundService
import com.v8core.app.ui.chat.ChatSlashCommands
import com.v8core.app.util.ChatImageEncoder
import java.util.UUID
import com.v8core.app.hf.HfBrowseCategory
import com.v8core.app.hf.HfParamFilter
import com.v8core.app.hf.HfSortOrder
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Zero-dependency loopback-only HTTP control plane for ADB forward diagnostics.
 * Strictly binds to 127.0.0.1:19446 (never 0.0.0.0).
 */
class DebugControlServer(
    private val app: V8CoreApplication,
    private val port: Int = DEFAULT_PORT
) {
    private val running = AtomicBoolean(false)
    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var acceptThread: Thread? = null
    @Volatile private var sdJobStatus: JSONObject = JSONObject().put("running", false)
    private val workerPool = Executors.newCachedThreadPool { r ->
        Thread(r, "v8core-dbg-req").apply { isDaemon = true }
    }

    val isRunning: Boolean
        get() = running.get()

    fun start() {
        if (!running.compareAndSet(false, true)) return
        try {
            val ss = ServerSocket()
            ss.reuseAddress = true
            ss.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 8)
            serverSocket = ss
            Log.i(TAG, "Listening on 127.0.0.1:$port")
            acceptThread = Thread({
                while (running.get()) {
                    val client = try {
                        ss.accept()
                    } catch (_: Throwable) {
                        if (!running.get()) break else continue
                    }
                    workerPool.execute { handleClient(client) }
                }
            }, "v8core-dbg-accept").apply {
                isDaemon = true
                start()
            }
        } catch (t: Throwable) {
            running.set(false)
            Log.e(TAG, "Failed to bind 127.0.0.1:$port: ${t.message}", t)
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptThread = null
        Log.i(TAG, "Stopped debug control server")
    }

    private fun handleClient(socket: Socket) {
        socket.use { sock ->
            sock.soTimeout = 120_000
            try {
                val input = BufferedInputStream(sock.getInputStream())
                val request = readHttpRequest(input) ?: return
                val (statusCode, body) = dispatch(request.method, request.path, request.query, request.body)
                writeHttpResponse(sock.getOutputStream(), statusCode, body)
            } catch (t: Throwable) {
                runCatching {
                    writeHttpResponse(
                        sock.getOutputStream(),
                        500,
                        JSONObject().put("ok", false).put("error", t.message ?: "Internal error").toString()
                    )
                }
            }
        }
    }

    private fun dispatch(
        method: String,
        path: String,
        query: Map<String, String>,
        body: String
    ): Pair<Int, String> {
        return when {
            method == "GET" && path == "/health" -> {
                200 to buildHealthJson(port, android.os.Process.myPid()).toString()
            }

            method == "GET" && path == "/state" -> {
                val models = scanLocalModels()
                val active = app.activeModel.value
                val workerPid = app.engine.workerPid()
                val json = buildStateJson(
                    tab = app.currentTabIndex,
                    engineMode = app.engine.mode.value.name,
                    activeModel = active?.name,
                    workerPid = workerPid.takeIf { it > 0 },
                    workerRssMb = if (workerPid > 0) ProcessMemory.readRssMb(workerPid) else 0,
                    workerVszMb = if (workerPid > 0) ProcessMemory.readVmSizeMb(workerPid) else 0,
                    appRssMb = ProcessMemory.readRssMb(),
                    modelCount = models.size,
                    benchRunning = app.benchmarkRunner.isRunning,
                    config = app.latestConfig,
                    lastError = app.engine.lastError() ?: app.benchmarkRunner.lastError.value,
                    loadState = app.engine.loadState.value,
                    supportsVision = app.engine.supportsVision.value,
                    chatIncognito = app.chatIncognito.value,
                    diffusionIncognito = app.diffusionIncognito.value,
                    fgsActive = InferenceForegroundService.isRunning.get(),
                    galleryCount = app.galleryRepository.listGalleryImages().size
                )
                200 to json.toString()
            }

            method == "GET" && path == "/models" -> {
                val activePath = app.activeModel.value?.path
                val arr = JSONArray()
                for (m in scanLocalModels()) {
                    arr.put(
                        JSONObject()
                            .put("name", m.name)
                            .put("type", m.kind.name)
                            .put("backendTag", m.backendTag)
                            .put("quantTag", m.quantTag ?: JSONObject.NULL)
                            .put("pairedMmprojPath", m.pairedMmprojPath ?: JSONObject.NULL)
                            .put("sizeMb", m.validation.sizeMb.toDouble())
                            .put("path", m.path)
                            .put("isActive", m.path == activePath)
                            .put("isValid", m.validation.isValid)
                    )
                }
                200 to arr.toString()
            }

            method == "POST" && path == "/nav" -> {
                val tabIdx = parseTabIndex(query["tab"])
                if (tabIdx == null) {
                    400 to JSONObject().put("ok", false).put("error", "Invalid tab").toString()
                } else {
                    app.currentTabIndex = tabIdx
                    app.requestNavigateTab(tabIdx)
                    200 to JSONObject().put("ok", true).put("tab", tabIdx).toString()
                }
            }

            method == "POST" && path == "/models/rescan" -> {
                app.triggerModelsRefresh()
                val count = scanLocalModels().size
                200 to JSONObject().put("ok", true).put("count", count).toString()
            }

            method == "POST" && path == "/models/load" -> {
                val name = query["name"]?.trim().orEmpty()
                if (name.isEmpty()) {
                    return 400 to JSONObject().put("ok", false).put("error", "Missing ?name=").toString()
                }
                val match = scanLocalModels().firstOrNull {
                    it.name.contains(name, ignoreCase = true) && it.validation.isValid
                } ?: return 404 to JSONObject().put("ok", false).put("error", "Model not found: $name").toString()

                val ok = runBlocking { app.loadModel(match) }
                val workerPid = app.engine.workerPid()
                val rss = if (workerPid > 0) ProcessMemory.readRssMb(workerPid) else ProcessMemory.readRssMb()
                val resp = JSONObject()
                    .put("ok", ok)
                    .put("model", match.name)
                    .put("rssMb", rss)
                    .put("error", if (ok) JSONObject.NULL else (app.engine.lastError() ?: "Load failed"))
                (if (ok) 200 else 500) to resp.toString()
            }

            method == "POST" && path == "/models/unload" -> {
                runBlocking { app.unloadActiveModel() }
                200 to JSONObject().put("ok", true).toString()
            }

            method == "POST" && path == "/incognito" -> {
                val scope = query["scope"]?.trim()?.lowercase() ?: "all"
                val enabled = query["enabled"]?.trim()?.lowercase() != "false"
                when (scope) {
                    "chat" -> app.chatIncognito.value = enabled
                    "diffusion", "sd" -> app.diffusionIncognito.value = enabled
                    "all" -> {
                        app.chatIncognito.value = enabled
                        app.diffusionIncognito.value = enabled
                    }
                    else -> return 400 to JSONObject().put("ok", false).put("error", "Invalid scope").toString()
                }
                200 to JSONObject()
                    .put("ok", true)
                    .put("chatIncognito", app.chatIncognito.value)
                    .put("diffusionIncognito", app.diffusionIncognito.value)
                    .toString()
            }

            method == "POST" && path == "/incognito/burn" -> {
                val scope = query["scope"]?.trim()?.lowercase() ?: "all"
                when (scope) {
                    "chat" -> {
                        app.burnChatSignal.tryEmit(1)
                        app.chatIncognito.value = false
                        runBlocking { app.engine.resetLlm() }
                    }
                    "diffusion", "sd" -> {
                        app.burnDiffusionSignal.tryEmit(1)
                        app.engine.clearSdEphemeralBitmap()
                        app.wipeEphemeralSdDir()
                    }
                    "all" -> {
                        app.burnChatSignal.tryEmit(1)
                        app.burnDiffusionSignal.tryEmit(1)
                        app.chatIncognito.value = false
                        app.diffusionIncognito.value = false
                        app.engine.clearSdEphemeralBitmap()
                        app.wipeEphemeralSdDir()
                        runBlocking { app.engine.resetLlm() }
                    }
                    else -> return 400 to JSONObject().put("ok", false).put("error", "Invalid scope").toString()
                }
                200 to JSONObject()
                    .put("ok", true)
                    .put("burned", scope)
                    .put("chatIncognito", app.chatIncognito.value)
                    .put("diffusionIncognito", app.diffusionIncognito.value)
                    .put("ephemeralEmpty", app.ephemeralSdDir().listFiles().isNullOrEmpty())
                    .toString()
            }

            method == "GET" && path == "/chat/sessions" -> {
                val nowMs = System.currentTimeMillis()
                val sessions = app.chatRepository.listSessions()
                val arr = JSONArray()
                for (s in sessions) {
                    arr.put(
                        JSONObject()
                            .put("id", s.id)
                            .put("title", s.title)
                            .put("updatedAtMs", s.updatedAtMs)
                            .put("dateBucket", ChatRepository.classifyDateBucket(s.updatedAtMs, nowMs))
                            .put("lastModelName", s.lastModelName ?: JSONObject.NULL)
                            .put("lastModelBackend", s.lastModelBackend ?: JSONObject.NULL)
                            .put("messageCount", s.messageCount)
                            .put("hasImages", s.hasImages)
                            .put("preview", s.lastMessagePreview)
                    )
                }
                200 to arr.toString()
            }

            method == "POST" && path == "/chat/command" -> {
                val payload = if (body.isNotBlank()) runCatching { JSONObject(body) }.getOrNull() ?: JSONObject() else JSONObject()
                val cmd = (query["cmd"] ?: query["command"] ?: payload.optString("command", payload.optString("cmd", ""))).trim()
                if (cmd.isBlank() || !cmd.startsWith("/")) {
                    return 400 to JSONObject().put("ok", false).put("error", "Missing slash command").toString()
                }
                val output = app.slashCommandHandler?.invoke(cmd) ?: ChatSlashCommands.buildHelpMarkdown()
                200 to JSONObject()
                    .put("ok", true)
                    .put("command", cmd)
                    .put("output", output)
                    .toString()
            }

            method == "POST" && path == "/chat/send" -> {
                val payload = if (body.isNotBlank()) runCatching { JSONObject(body) }.getOrNull() ?: JSONObject() else JSONObject()
                val prompt = extractPrompt(query, body)
                if (prompt.isBlank()) {
                    return 400 to JSONObject().put("ok", false).put("error", "Missing prompt").toString()
                }
                if (ChatSlashCommands.parseSlashCommand(prompt) != null) {
                    val output = app.slashCommandHandler?.invoke(prompt) ?: ChatSlashCommands.buildHelpMarkdown()
                    return 200 to JSONObject()
                        .put("ok", true)
                        .put("command", prompt)
                        .put("output", output)
                        .toString()
                }
                val isIncognitoTurn = app.chatIncognito.value || payload.optBoolean("incognito", false)
                val activeModel = app.activeModel.value
                val attrModelName = activeModel?.name
                val attrModelBackend = activeModel?.let { ChatRepository.backendFromTag(it.backendTag) }
                val imagePath = (query["imagePath"] ?: payload.optString("imagePath", "")).trim()
                val imageB64 = if (imagePath.isNotBlank()) {
                    if (isIncognitoTurn) {
                        ChatImageEncoder.encodeFileInMemory(File(imagePath))?.base64Jpeg
                            ?: return 400 to JSONObject().put("ok", false).put("error", "Failed to encode image: $imagePath").toString()
                    } else {
                        ChatImageEncoder.encodeFromFile(app, File(imagePath))?.base64Jpeg
                            ?: return 400 to JSONObject().put("ok", false).put("error", "Failed to encode image: $imagePath").toString()
                    }
                } else {
                    null
                }
                val historyArr = payload.optJSONArray("history")
                val historyPairs = buildList<Pair<String, String>> {
                    if (historyArr != null) {
                        for (i in 0 until historyArr.length()) {
                            val h = historyArr.optJSONObject(i) ?: continue
                            val r = h.optString("role", "")
                            val c = h.optString("content", "")
                            if ((r == "user" || r == "assistant") && c.isNotBlank()) add(r to c)
                        }
                    }
                }
                val thinking = StringBuilder()
                val answer = StringBuilder()
                var statsJson = JSONObject()
                var errMsg: String? = null
                runBlocking {
                    app.engine.generateLlm(
                        prompt = prompt,
                        maxNewTokens = app.latestConfig.maxNewTokens,
                        history = historyPairs,
                        imageBase64Jpeg = imageB64
                    ).collect { ev ->
                        when (ev) {
                            is LlmEvent.ThinkingDelta -> thinking.append(ev.text)
                            is LlmEvent.AnswerDelta -> answer.append(ev.text)
                            is LlmEvent.ContentReplaced -> {
                                thinking.clear(); thinking.append(ev.thinking)
                                answer.clear(); answer.append(ev.answer)
                            }
                            is LlmEvent.Completed -> {
                                val st = ev.stats
                                statsJson = JSONObject()
                                    .put("promptTokens", st.promptTokens)
                                    .put("genTokens", st.generatedTokens)
                                    .put("ppTps", st.prefillTokensPerSecond.toDouble())
                                    .put("tgTps", st.decodeTokensPerSecond.toDouble())
                                    .put("ttftMs", st.ttftMs)
                                    .put("totalMs", st.totalMs)
                                    .put("rssMb", st.rssMb)
                                    .put("stopReason", st.stopReason.label)
                            }
                            is LlmEvent.Failed -> errMsg = ev.message
                            else -> Unit
                        }
                    }
                }
                val ok = errMsg == null
                var savedToDisk = false
                if (ok && !isIncognitoTurn) {
                    val now = System.currentTimeMillis()
                    val userMsg = ChatMessage(role = "user", content = prompt, imagePath = imagePath.takeIf { it.isNotBlank() }, timestampMs = now)
                    val asstMsg = ChatMessage(
                        role = "assistant",
                        thinking = thinking.toString(),
                        content = answer.toString(),
                        modelName = attrModelName,
                        modelBackend = attrModelBackend,
                        timestampMs = now
                    )
                    val sess = ChatSession(
                        title = prompt.take(36),
                        createdAtMs = now,
                        updatedAt = now,
                        lastModelName = attrModelName,
                        lastModelBackend = attrModelBackend,
                        lastMessagePreview = answer.toString().replace(Regex("\\s+"), " ").trim().take(100),
                        hasImages = imagePath.isNotBlank(),
                        messages = listOf(userMsg, asstMsg)
                    )
                    app.chatRepository.saveSession(sess)
                    savedToDisk = true
                }
                val resp = JSONObject()
                    .put("ok", ok)
                    .put("incognito", isIncognitoTurn)
                    .put("savedToDisk", savedToDisk)
                    .put("modelName", attrModelName ?: JSONObject.NULL)
                    .put("modelBackend", attrModelBackend ?: JSONObject.NULL)
                    .put("thinking", thinking.toString())
                    .put("answer", answer.toString())
                    .put("stats", statsJson)
                if (errMsg != null) resp.put("error", errMsg)
                (if (ok) 200 else 500) to resp.toString()
            }

            method == "POST" && path == "/diffusion/taesd/download" -> {
                val res = runBlocking { app.taesdManager.download() }
                res.fold(
                    onSuccess = { file ->
                        200 to JSONObject()
                            .put("ok", true)
                            .put("path", file.absolutePath)
                            .put("bytes", file.length())
                            .toString()
                    },
                    onFailure = { err ->
                        500 to JSONObject()
                            .put("ok", false)
                            .put("error", err.message ?: "TAESD download failed")
                            .toString()
                    }
                )
            }

            method == "POST" && path == "/diffusion/generate" -> {
                val payload = if (body.isNotBlank()) runCatching { JSONObject(body) }.getOrNull() ?: JSONObject() else JSONObject()
                val modelQuery = (query["model"] ?: payload.optString("model", "")).trim()
                val prompt = (query["prompt"] ?: payload.optString("prompt", "")).trim()
                if (prompt.isBlank()) {
                    return 400 to JSONObject().put("ok", false).put("error", "Missing prompt").toString()
                }
                if (sdJobStatus.optBoolean("running", false)) {
                    return 409 to JSONObject().put("ok", false).put("error", "Diffusion job already running").toString()
                }
                val match = scanLocalModels().firstOrNull {
                    it.kind == com.v8core.app.data.ModelKind.DIFFUSION &&
                        it.validation.isValid &&
                        (modelQuery.isEmpty() || it.name.contains(modelQuery, ignoreCase = true))
                } ?: return 404 to JSONObject().put("ok", false).put("error", "SD model not found").toString()

                val sampler = DiffusionSampler.fromName(query["sampler"] ?: payload.optString("sampler", "lcm"))
                val defaultCfg = if (sampler == DiffusionSampler.LCM) 1.0 else 1.5
                val steps = (query["steps"]?.toIntOrNull() ?: payload.optInt("steps", 4)).coerceIn(1, 30)
                val cfg = (query["cfg"]?.toDoubleOrNull() ?: payload.optDouble("cfg", defaultCfg)).toFloat().coerceIn(1.0f, 15.0f)
                val width = (query["width"]?.toIntOrNull() ?: payload.optInt("width", 256)).coerceIn(256, 768)
                val height = (query["height"]?.toIntOrNull() ?: payload.optInt("height", 256)).coerceIn(256, 768)
                val neg = (query["negativePrompt"] ?: payload.optString("negativePrompt", "")).trim()
                val seed = query["seed"]?.toIntOrNull() ?: payload.optInt("seed", 42)
                val useTaesd = if (payload.has("useTaesd")) payload.optBoolean("useTaesd", true)
                else (query["useTaesd"]?.lowercase() != "false")
                val resolvedTaesd = if (useTaesd) app.resolveTaesdPath() else null
                val rawPreviewMode = SdPreviewMode.fromCliArg(query["preview"] ?: payload.optString("preview", "proj"))
                val previewMode = if (rawPreviewMode == SdPreviewMode.TAE && resolvedTaesd == null) {
                    SdPreviewMode.PROJ
                } else {
                    rawPreviewMode
                }
                val previewFile = if (previewMode != SdPreviewMode.OFF) app.liveSdPreviewFile() else null
                val incognito = app.diffusionIncognito.value ||
                    (if (payload.has("incognito")) payload.optBoolean("incognito", false) else query["incognito"]?.lowercase() == "true")
                val jobId = "sd_${System.currentTimeMillis()}"
                val outFile = if (incognito) {
                    File(app.ephemeralSdDir(), "tmp_${UUID.randomUUID()}.png")
                } else {
                    File(app.modelRepository.outputsDir, "dbg_$jobId.png")
                }

                sdJobStatus = JSONObject()
                    .put("running", true)
                    .put("jobId", jobId)
                    .put("incognito", incognito)
                    .put("savedToGallery", false)
                    .put("tempCleaned", false)
                    .put("renderedBytes", 0L)
                    .put("fgsActive", InferenceForegroundService.isRunning.get())
                    .put("step", 0)
                    .put("totalSteps", steps)
                    .put("progress", 0.0)
                    .put("elapsedSec", 0.0)
                    .put("samplingSec", 0.0)
                    .put("vaeDecodeSec", 0.0)
                    .put("taesdInstalled", app.resolveTaesdPath() != null)
                    .put("taesdUsed", resolvedTaesd != null)
                    .put("previewMode", previewMode.cliArg)
                    .put("previewUpdates", 0)
                    .put("previewBytes", 0L)
                    .put("rssMb", 0)
                    .put("outputPath", if (incognito) JSONObject.NULL else outFile.absolutePath)
                    .put("outputBytes", 0L)
                    .put("error", JSONObject.NULL)

                app.appScope.launch(Dispatchers.IO) {
                    val startNs = System.nanoTime()
                    var peakRss = 0
                    val loaded = app.loadModel(match)
                    if (!loaded) {
                        sdJobStatus = sdJobStatus
                            .put("running", false)
                            .put("error", app.engine.lastError() ?: "Load failed")
                        return@launch
                    }
                    val ok = app.engine.runDiffusion(
                        DiffusionRunRequest(
                            prompt = prompt,
                            outputPath = outFile.absolutePath,
                            width = width,
                            height = height,
                            steps = steps,
                            seed = seed,
                            cfgScale = cfg,
                            clipSkip = 1,
                            negativePrompt = neg,
                            batchCount = 1,
                            samplerId = sampler,
                            taesdPath = resolvedTaesd,
                            previewMode = previewMode,
                            previewPath = previewFile?.absolutePath,
                            incognito = incognito
                        )
                    ) { pct ->
                        val pid = app.engine.workerPid()
                        if (pid > 0) peakRss = maxOf(peakRss, ProcessMemory.readRssMb(pid))
                        val upd = app.engine.sdUpdate.value
                        val elapsed = (System.nanoTime() - startNs) / 1_000_000_000.0
                        sdJobStatus = JSONObject()
                            .put("running", true)
                            .put("jobId", jobId)
                            .put("incognito", incognito)
                            .put("savedToGallery", false)
                            .put("tempCleaned", false)
                            .put("renderedBytes", 0L)
                            .put("fgsActive", InferenceForegroundService.isRunning.get())
                            .put("step", upd?.step ?: 0)
                            .put("totalSteps", steps)
                            .put("progress", pct.toDouble())
                            .put("elapsedSec", elapsed)
                            .put("samplingSec", (upd?.samplingSec ?: 0f).toDouble())
                            .put("vaeDecodeSec", (upd?.vaeDecodeSec ?: 0f).toDouble())
                            .put("taesdInstalled", app.resolveTaesdPath() != null)
                            .put("taesdUsed", resolvedTaesd != null)
                            .put("previewMode", previewMode.cliArg)
                            .put("previewUpdates", app.engine.lastSdPreviewCount())
                            .put("previewBytes", app.engine.lastSdPreviewBytes())
                            .put("rssMb", peakRss)
                            .put("outputPath", if (incognito) JSONObject.NULL else outFile.absolutePath)
                            .put("outputBytes", if (!incognito && outFile.exists()) outFile.length() else 0L)
                            .put("error", JSONObject.NULL)
                    }
                    val elapsed = (System.nanoTime() - startNs) / 1_000_000_000.0
                    val bytes = if (incognito) app.engine.lastSdEphemeralBytes() else (if (outFile.exists()) outFile.length() else 0L)
                    val tempCleaned = if (incognito) app.engine.lastSdTempCleaned() else true
                    sdJobStatus = JSONObject()
                        .put("running", false)
                        .put("jobId", jobId)
                        .put("incognito", incognito)
                        .put("savedToGallery", false)
                        .put("tempCleaned", tempCleaned)
                        .put("renderedBytes", bytes)
                        .put("fgsActive", InferenceForegroundService.isRunning.get())
                        .put("step", if (ok) steps else sdJobStatus.optInt("step", 0))
                        .put("totalSteps", steps)
                        .put("progress", if (ok) 100.0 else sdJobStatus.optDouble("progress", 0.0))
                        .put("elapsedSec", elapsed)
                        .put("samplingSec", app.engine.lastSdSamplingSec().toDouble())
                        .put("vaeDecodeSec", app.engine.lastSdVaeDecodeSec().toDouble())
                        .put("taesdInstalled", app.resolveTaesdPath() != null)
                        .put("taesdUsed", resolvedTaesd != null)
                        .put("previewMode", previewMode.cliArg)
                        .put("previewUpdates", app.engine.lastSdPreviewCount())
                        .put("previewBytes", app.engine.lastSdPreviewBytes())
                        .put("rssMb", peakRss)
                        .put("outputPath", if (incognito) JSONObject.NULL else outFile.absolutePath)
                        .put("outputBytes", if (incognito) 0L else bytes)
                        .put("error", if (ok) JSONObject.NULL else (app.engine.lastError() ?: "Diffusion failed"))
                }
                200 to JSONObject()
                    .put("ok", true)
                    .put("started", true)
                    .put("jobId", jobId)
                    .put("incognito", incognito)
                    .put("taesdUsed", resolvedTaesd != null)
                    .put("previewMode", previewMode.cliArg)
                    .toString()
            }

            method == "GET" && path == "/diffusion/status" -> {
                val snap = JSONObject(sdJobStatus.toString())
                    .put("taesdInstalled", app.resolveTaesdPath() != null)
                200 to snap.toString()
            }

            method == "GET" && path == "/hub/search" -> {
                val cat = when (query["category"]?.lowercase()) {
                    "gguf", "gguf_llm" -> HfBrowseCategory.GGUF_LLM
                    "sd", "sd_image", "image" -> HfBrowseCategory.SD_IMAGE
                    "all" -> HfBrowseCategory.ALL
                    else -> HfBrowseCategory.MNN
                }
                val pf = HfParamFilter.fromKey(query["params"])
                val sort = when (query["sort"]?.lowercase()) {
                    "trending" -> HfSortOrder.TRENDING
                    "likes" -> HfSortOrder.LIKES
                    else -> HfSortOrder.DOWNLOADS
                }
                val q = query["q"].orEmpty()
                val res = runBlocking { app.hfHubClient.searchModels(cat, q, pf, sort, limit = 25) }
                val arr = JSONArray()
                for (r in res) {
                    arr.put(
                        JSONObject()
                            .put("repoId", r.repoId)
                            .put("paramLabel", r.paramLabel ?: JSONObject.NULL)
                            .put("paramBillions", r.paramBillions?.toDouble() ?: JSONObject.NULL)
                            .put("downloads", r.downloads)
                            .put("likes", r.likes)
                            .put("formatHint", r.formatHint)
                    )
                }
                200 to arr.toString()
            }

            method == "POST" && path == "/bench/run" -> {
                val modelQuery = query["model"]?.trim().orEmpty()
                val preset = when (query["preset"]?.lowercase()) {
                    "std", "standard" -> BenchmarkPreset.STANDARD
                    "heavy" -> BenchmarkPreset.HEAVY
                    else -> BenchmarkPreset.QUICK
                }
                val repeats = query["repeats"]?.toIntOrNull()?.coerceIn(1, 3) ?: 1
                val kvArg = query["kv"] ?: app.latestConfig.kvCacheQuant.cliArg
                val faArg = query["fa"]?.let { it.lowercase() != "false" && it != "0" && it.lowercase() != "off" } ?: app.latestConfig.flashAttention
                val tbArg = query["tb"]?.toIntOrNull()?.coerceIn(1, 8) ?: app.latestConfig.prefillThreads
                val match = scanLocalModels().firstOrNull {
                    it.kind == com.v8core.app.data.ModelKind.LLM &&
                        it.validation.isValid &&
                        (modelQuery.isEmpty() || it.name.contains(modelQuery, ignoreCase = true))
                } ?: return 404 to JSONObject().put("ok", false).put("error", "LLM not found").toString()

                val cfg = BenchmarkConfig(
                    preset = preset,
                    ppTarget = preset.ppTarget,
                    tgTarget = preset.tgTarget,
                    repeats = repeats,
                    threads = app.latestConfig.threads,
                    prefillThreads = tbArg,
                    dynamicOption = app.latestConfig.dynamicOption,
                    kvCacheQuant = KvCacheQuant.fromCliArg(kvArg).cliArg,
                    flashAttention = faArg,
                    pinBigCores = app.latestConfig.pinBigCores
                )
                val beforeIds = runBlocking { app.benchmarkRepository.loadAll().map { it.id }.toSet() }
                app.benchmarkRunner.start(listOf(match), cfg)

                val deadline = System.currentTimeMillis() + 300_000L
                while (System.currentTimeMillis() < deadline) {
                    val phase = app.benchmarkRunner.progress.value.phase
                    if (phase == BenchmarkPhase.DONE || phase == BenchmarkPhase.ERROR || phase == BenchmarkPhase.CANCELLED) {
                        break
                    }
                    Thread.sleep(250L)
                }

                val records = runBlocking { app.benchmarkRepository.loadAll() }
                val latest = records.firstOrNull { it.id !in beforeIds }
                val ok = latest != null && app.benchmarkRunner.progress.value.phase == BenchmarkPhase.DONE
                val resp = JSONObject().put("ok", ok)
                if (latest != null) resp.put("record", recordToJson(latest))
                else resp.put("error", app.benchmarkRunner.lastError.value ?: "Benchmark did not finish")
                (if (ok) 200 else 500) to resp.toString()
            }

            method == "GET" && path == "/bench/results" -> {
                val arr = JSONArray()
                runBlocking { app.benchmarkRepository.loadAll() }.forEach { arr.put(recordToJson(it)) }
                200 to arr.toString()
            }

            method == "POST" && path == "/settings" -> {
                val patch = if (body.isNotBlank()) JSONObject(body) else JSONObject()
                val cur = app.latestConfig
                val updated = cur.copy(
                    threads = patch.optInt("threads", cur.threads).coerceIn(1, 8),
                    dynamicOption = if (patch.has("dynamicOption")) (if (patch.optInt("dynamicOption") == 0) 0 else 8) else cur.dynamicOption,
                    pinBigCores = if (patch.has("pinBigCores")) patch.optBoolean("pinBigCores") else cur.pinBigCores,
                    powerMode = patch.optString("powerMode", cur.powerMode),
                    enableThinking = if (patch.has("enableThinking")) patch.optBoolean("enableThinking") else cur.enableThinking,
                    verboseTelemetry = if (patch.has("verboseTelemetry")) patch.optBoolean("verboseTelemetry") else cur.verboseTelemetry,
                    immersiveFullscreen = if (patch.has("immersiveFullscreen")) patch.optBoolean("immersiveFullscreen") else cur.immersiveFullscreen,
                    debugServerEnabled = if (patch.has("debugServerEnabled")) patch.optBoolean("debugServerEnabled") else cur.debugServerEnabled,
                    kvCacheQuant = if (patch.has("kvCacheQuant")) KvCacheQuant.fromCliArg(patch.optString("kvCacheQuant")) else cur.kvCacheQuant,
                    flashAttention = if (patch.has("flashAttention")) patch.optBoolean("flashAttention") else cur.flashAttention,
                    kvPrefixReuse = if (patch.has("kvPrefixReuse")) patch.optBoolean("kvPrefixReuse") else cur.kvPrefixReuse,
                    contextSize = if (patch.has("contextSize")) patch.optInt("contextSize").coerceIn(2048, 8192) else cur.contextSize,
                    prefillThreads = if (patch.has("prefillThreads")) patch.optInt("prefillThreads").coerceIn(4, 8) else cur.prefillThreads
                )
                runBlocking { app.settingsRepository.save(updated) }
                app.latestConfig = updated
                if (!updated.debugServerEnabled) {
                    app.setDebugServerEnabled(false)
                }
                200 to JSONObject().put("ok", true).put("config", configToJson(updated)).toString()
            }

            else -> 404 to JSONObject().put("ok", false).put("error", "Not found: $method $path").toString()
        }
    }

    private fun scanLocalModels() = runBlocking {
        val roots = app.settingsRepository.customModelRootsFlow.first()
        app.modelRepository.scanModels(
            customRoots = roots,
            hasAllFilesAccess = app.hasAllFilesAccess()
        )
    }

    private fun extractPrompt(query: Map<String, String>, body: String): String {
        val q = query["prompt"]
        if (!q.isNullOrBlank()) return q
        if (body.isNotBlank()) {
            return runCatching { JSONObject(body).optString("prompt", "") }.getOrDefault("")
        }
        return ""
    }

    private data class HttpRequest(
        val method: String,
        val path: String,
        val query: Map<String, String>,
        val body: String
    )

    private fun readHttpRequest(input: BufferedInputStream): HttpRequest? {
        val headerBuf = ByteArrayOutputStream()
        var state = 0
        while (true) {
            val b = input.read()
            if (b == -1) return null
            headerBuf.write(b)
            state = when {
                state == 0 && b == '\r'.code -> 1
                state == 1 && b == '\n'.code -> 2
                state == 2 && b == '\r'.code -> 3
                state == 3 && b == '\n'.code -> 4
                else -> 0
            }
            if (state == 4) break
            if (headerBuf.size() > 16_384) return null
        }
        val headerText = headerBuf.toString("UTF-8")
        val lines = headerText.split("\r\n").filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null
        val reqParts = lines[0].split(" ")
        if (reqParts.size < 2) return null
        val method = reqParts[0].uppercase()
        val rawTarget = reqParts[1]
        val path = rawTarget.substringBefore("?")
        val query = parseQueryString(rawTarget.substringAfter("?", ""))

        var contentLength = 0
        for (i in 1 until lines.size) {
            val idx = lines[i].indexOf(':')
            if (idx > 0 && lines[i].substring(0, idx).equals("Content-Length", ignoreCase = true)) {
                contentLength = lines[i].substring(idx + 1).trim().toIntOrNull()?.coerceIn(0, 1_048_576) ?: 0
            }
        }
        val body = if (contentLength > 0) {
            val bytes = ByteArray(contentLength)
            var off = 0
            while (off < contentLength) {
                val n = input.read(bytes, off, contentLength - off)
                if (n <= 0) break
                off += n
            }
            String(bytes, 0, off, Charsets.UTF_8)
        } else {
            ""
        }
        return HttpRequest(method, path, query, body)
    }

    private fun writeHttpResponse(out: OutputStream, status: Int, jsonBody: String) {
        val reason = when (status) {
            200 -> "OK"
            400 -> "Bad Request"
            404 -> "Not Found"
            else -> "Internal Server Error"
        }
        val bytes = jsonBody.toByteArray(Charsets.UTF_8)
        val headers = "HTTP/1.1 $status $reason\r\n" +
            "Content-Type: application/json; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        out.write(headers.toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        out.flush()
    }

    companion object {
        const val DEFAULT_PORT = 19446
        private const val TAG = "v8core_dbg"

        fun parseTabIndex(raw: String?): Int? = when (raw?.trim()?.lowercase()) {
            "0", "chat" -> 0
            "1", "diffusion", "sd" -> 1
            "2", "bench", "benchmark" -> 2
            "3", "models", "hub" -> 3
            else -> null
        }

        fun parseQueryString(qs: String): Map<String, String> {
            if (qs.isBlank()) return emptyMap()
            val map = LinkedHashMap<String, String>()
            for (pair in qs.split("&")) {
                if (pair.isBlank()) continue
                val k = URLDecoder.decode(pair.substringBefore("="), "UTF-8")
                val v = URLDecoder.decode(pair.substringAfter("=", ""), "UTF-8")
                map[k] = v
            }
            return map
        }

        fun buildHealthJson(port: Int, pid: Int): JSONObject =
            JSONObject().put("ok", true).put("port", port).put("pid", pid)

        fun buildStateJson(
            tab: Int,
            engineMode: String,
            activeModel: String?,
            workerPid: Int?,
            workerRssMb: Int,
            workerVszMb: Int,
            appRssMb: Int,
            modelCount: Int,
            benchRunning: Boolean,
            config: RuntimeConfig,
            lastError: String?,
            loadState: EngineLoadState? = null,
            supportsVision: Boolean = false,
            chatIncognito: Boolean = false,
            diffusionIncognito: Boolean = false,
            fgsActive: Boolean = false,
            galleryCount: Int = 0
        ): JSONObject = JSONObject()
            .put("tab", tab)
            .put("engineMode", engineMode)
            .put("activeModel", activeModel ?: JSONObject.NULL)
            .put("supportsVision", supportsVision)
            .put("chatIncognito", chatIncognito)
            .put("diffusionIncognito", diffusionIncognito)
            .put("fgsActive", fgsActive)
            .put("galleryCount", galleryCount)
            .put("workerPid", workerPid ?: JSONObject.NULL)
            .put("workerRssMb", workerRssMb)
            .put("workerVszMb", workerVszMb)
            .put("appRssMb", appRssMb)
            .put("modelCount", modelCount)
            .put("benchRunning", benchRunning)
            .put("config", configToJson(config))
            .put("lastError", lastError ?: JSONObject.NULL)
            .put(
                "loadState",
                if (loadState != null) {
                    JSONObject()
                        .put("modelName", loadState.modelName)
                        .put("backend", loadState.backend)
                        .put("phase", loadState.phase)
                        .put("elapsedMs", loadState.elapsedMs)
                        .put("liveRssMb", loadState.liveRssMb)
                        .put("liveVszMb", loadState.liveVszMb)
                        .put("expectedSizeMb", loadState.expectedSizeMb.toDouble())
                        .put("configSummary", loadState.configSummary)
                        .put("latestLogLine", loadState.latestLogLine)
                } else {
                    JSONObject.NULL
                }
            )

        fun configToJson(c: RuntimeConfig): JSONObject = JSONObject()
            .put("threads", c.threads)
            .put("prefillThreads", c.prefillThreads)
            .put("dynamicOption", c.dynamicOption)
            .put("kvCacheQuant", c.kvCacheQuant.cliArg)
            .put("flashAttention", c.flashAttention)
            .put("kvPrefixReuse", c.kvPrefixReuse)
            .put("contextSize", c.contextSize)
            .put("pinBigCores", c.pinBigCores)
            .put("powerMode", c.powerMode)
            .put("enableThinking", c.enableThinking)
            .put("verboseTelemetry", c.verboseTelemetry)
            .put("immersiveFullscreen", c.immersiveFullscreen)
            .put("debugServerEnabled", c.debugServerEnabled)
            .put("maxNewTokens", c.maxNewTokens)

        fun recordToJson(r: BenchmarkRecord): JSONObject = JSONObject()
            .put("id", r.id)
            .put("modelName", r.modelName)
            .put("backend", r.backend)
            .put("configTag", r.configTag)
            .put("modelSizeMb", r.modelSizeMb.toDouble())
            .put("ppTarget", r.ppTarget)
            .put("tgTarget", r.tgTarget)
            .put("threads", r.threads)
            .put("prefillThreads", r.prefillThreads)
            .put("dynamicOption", r.dynamicOption)
            .put("kvCacheQuant", r.kvCacheQuant)
            .put("flashAttention", r.flashAttention)
            .put("pinBigCores", r.pinBigCores)
            .put("loadMs", r.loadMs)
            .put("avgPpTps", r.avgPpTps.toDouble())
            .put("avgTgTps", r.avgTgTps.toDouble())
            .put("avgTtftMs", r.avgTtftMs)
            .put("peakRssMb", r.peakRssMb)
            .put("peakVszMb", r.peakVszMb)
    }
}
