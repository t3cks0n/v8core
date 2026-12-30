package com.v8core.app.ui.chat

import android.graphics.Bitmap
import android.net.Uri
import com.v8core.app.data.ChatMessage
import com.v8core.app.data.ChatRepository
import com.v8core.app.data.ChatSession
import com.v8core.app.data.ChatStore
import com.v8core.app.data.MessageStats
import com.v8core.app.engine.EngineMode
import com.v8core.app.engine.InferenceEngine
import com.v8core.app.engine.LlmEvent
import com.v8core.app.engine.ProcessMemory
import com.v8core.app.engine.RuntimeConfig
import com.v8core.app.util.EncodedChatImage
import com.v8core.app.util.InMemoryImageAttachment
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

data class PendingChatImage(
    val thumbnailPath: String,
    val base64Jpeg: String,
    val previewBitmap: Bitmap?,
    val maxEdgePx: Int
)

data class ChatUiState(
    val sessions: List<ChatSession> = emptyList(),
    val activeSession: ChatSession = ChatSession(),
    val isIncognito: Boolean = false,
    val incognitoMessages: List<ChatMessage> = emptyList(),
    val incognitoThumbnails: Map<String, Bitmap> = emptyMap(),
    val inputText: String = "",
    val pendingImage: PendingChatImage? = null,
    val isEncodingImage: Boolean = false,
    val isGenerating: Boolean = false,
    val isThinkingActive: Boolean = false,
    val telemetryPhase: String = "",
    val livePromptChars: Int = 0,
    val liveGenTokens: Int = 0,
    val liveMaxTokens: Int = 512,
    val liveTtftMs: Long = 0L,
    val liveElapsedMs: Long = 0L,
    val liveTokPerSec: Float = 0f,
    val liveEtaSec: Int = 0,
    val liveRssMb: Int = 0,
    val errorMessage: String? = null
) {
    val displayedMessages: List<ChatMessage>
        get() = if (isIncognito) incognitoMessages else activeSession.messages
}

class ChatViewModel(
    private val engine: InferenceEngine,
    private val chatStore: ChatStore,
    private val scope: CoroutineScope,
    private val configProvider: () -> RuntimeConfig = { RuntimeConfig() },
    private val activeModelProvider: () -> Pair<String?, String?> = { null to null },
    private val workerPidProvider: () -> Int = { -1 },
    private val onSetThinking: (Boolean) -> Unit = {},
    private val onUnloadModel: () -> Unit = {},
    private val onCopyToClipboard: (String) -> Unit = {},
    private val onBusyChanged: (Boolean) -> Unit = {},
    private val onIncognitoChanged: (Boolean) -> Unit = {},
    private val encodeImageUri: ((Uri) -> EncodedChatImage?)? = null,
    private val encodeImageUriInMemory: ((Uri) -> InMemoryImageAttachment?)? = null,
    private val decodeImageThumb: ((String) -> Bitmap?)? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val _uiState = MutableStateFlow(
        ChatSession().let { fresh ->
            ChatUiState(sessions = listOf(fresh), activeSession = fresh)
        }
    )
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    private var generationJob: Job? = null
    private var previousSessionId: String? = null

    init {
        scope.launch(ioDispatcher) {
            val existing = chatStore.listSessions()
            if (existing.isNotEmpty()) {
                _uiState.update { state ->
                    if (state.isGenerating || state.activeSession.messages.isNotEmpty()) {
                        state.copy(sessions = (state.sessions + existing).distinctBy { it.id }.sortedByDescending { it.updatedAt })
                    } else {
                        state.copy(sessions = existing, activeSession = existing.first())
                    }
                }
            }
        }
    }

    fun updateInput(text: String) {
        _uiState.update { it.copy(inputText = text, errorMessage = null) }
    }

    fun toggleIncognito() {
        setIncognito(!_uiState.value.isIncognito)
    }

    fun setIncognito(enabled: Boolean) {
        val current = _uiState.value
        if (current.isIncognito == enabled) return
        if (enabled) {
            previousSessionId = current.activeSession.id
            _uiState.update {
                it.copy(
                    isIncognito = true,
                    incognitoMessages = emptyList(),
                    incognitoThumbnails = emptyMap(),
                    pendingImage = null,
                    inputText = "",
                    isThinkingActive = false,
                    telemetryPhase = "",
                    liveGenTokens = 0,
                    errorMessage = null
                )
            }
            onIncognitoChanged(true)
        } else {
            burnIncognito()
        }
    }

    fun burnIncognito() {
        if (_uiState.value.isGenerating) {
            stopGeneration()
        }
        val restoreId = previousSessionId
        previousSessionId = null
        _uiState.update { state ->
            val restored = restoreId?.let { id ->
                state.sessions.firstOrNull { it.id == id }
            } ?: state.activeSession
            state.copy(
                isIncognito = false,
                activeSession = restored,
                incognitoMessages = emptyList(),
                incognitoThumbnails = emptyMap(),
                pendingImage = null,
                inputText = "",
                isThinkingActive = false,
                telemetryPhase = "",
                liveGenTokens = 0,
                liveTtftMs = 0L,
                liveElapsedMs = 0L,
                liveTokPerSec = 0f,
                liveEtaSec = 0,
                errorMessage = null
            )
        }
        onIncognitoChanged(false)
        scope.launch { engine.resetLlm() }
    }

    fun attachImage(uri: Uri) {
        if (_uiState.value.isEncodingImage || _uiState.value.isGenerating) return
        val incognito = _uiState.value.isIncognito
        _uiState.update { it.copy(isEncodingImage = true, errorMessage = null) }
        scope.launch(ioDispatcher) {
            if (incognito) {
                val memEnc = encodeImageUriInMemory?.invoke(uri)
                if (memEnc == null) {
                    _uiState.update { it.copy(isEncodingImage = false, errorMessage = "Failed to load selected image.") }
                    return@launch
                }
                _uiState.update {
                    it.copy(
                        isEncodingImage = false,
                        pendingImage = PendingChatImage(
                            thumbnailPath = "",
                            base64Jpeg = memEnc.base64Jpeg,
                            previewBitmap = memEnc.bitmap,
                            maxEdgePx = maxOf(memEnc.width, memEnc.height)
                        )
                    )
                }
            } else {
                val encoder = encodeImageUri ?: run {
                    _uiState.update { it.copy(isEncodingImage = false) }
                    return@launch
                }
                val encoded = encoder(uri)
                if (encoded == null) {
                    _uiState.update { it.copy(isEncodingImage = false, errorMessage = "Failed to load selected image.") }
                    return@launch
                }
                val thumb = decodeImageThumb?.invoke(encoded.thumbnailPath)
                _uiState.update {
                    it.copy(
                        isEncodingImage = false,
                        pendingImage = PendingChatImage(
                            thumbnailPath = encoded.thumbnailPath,
                            base64Jpeg = encoded.base64Jpeg,
                            previewBitmap = thumb,
                            maxEdgePx = maxOf(encoded.width, encoded.height)
                        )
                    )
                }
            }
        }
    }

    fun clearPendingImage() {
        _uiState.update { it.copy(pendingImage = null) }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun selectSession(id: String) {
        if (_uiState.value.isGenerating) return
        val loaded = chatStore.loadSession(id)
            ?: _uiState.value.sessions.find { it.id == id }
            ?: return
        _uiState.update { it.copy(activeSession = loaded, errorMessage = null) }
    }

    fun newChat() {
        if (_uiState.value.isGenerating) {
            stopGeneration()
        }
        val fresh = ChatSession(
            id = UUID.randomUUID().toString(),
            title = "New Chat",
            updatedAt = System.currentTimeMillis()
        )
        _uiState.update { state ->
            state.copy(
                activeSession = fresh,
                sessions = listOf(fresh) + state.sessions.filterNot { it.id == fresh.id },
                inputText = "",
                isThinkingActive = false,
                telemetryPhase = "",
                liveGenTokens = 0,
                liveTtftMs = 0L,
                liveElapsedMs = 0L,
                liveTokPerSec = 0f,
                liveEtaSec = 0,
                errorMessage = null
            )
        }
        scope.launch {
            engine.resetLlm()
        }
    }

    fun deleteSession(id: String) {
        chatStore.deleteSession(id)
        _uiState.update { state ->
            val remaining = state.sessions.filterNot { it.id == id }
            val nextActive = if (state.activeSession.id == id) {
                remaining.firstOrNull() ?: ChatSession()
            } else {
                state.activeSession
            }
            val nextSessions = if (remaining.isEmpty()) listOf(nextActive) else remaining
            state.copy(sessions = nextSessions, activeSession = nextActive)
        }
    }

    fun renameSession(id: String, newTitle: String) {
        val cleaned = newTitle.trim().take(64)
        if (cleaned.isEmpty()) return
        val now = System.currentTimeMillis()
        _uiState.update { state ->
            val updatedSessions = state.sessions.map { s ->
                if (s.id == id) s.copy(title = cleaned, updatedAt = now) else s
            }.sortedByDescending { it.updatedAt }
            val updatedActive = if (state.activeSession.id == id) {
                state.activeSession.copy(title = cleaned, updatedAt = now)
            } else {
                state.activeSession
            }
            state.copy(sessions = updatedSessions, activeSession = updatedActive)
        }
        scope.launch(ioDispatcher) {
            val saved = chatStore.renameSession(id, cleaned)
            if (!saved) {
                val mem = _uiState.value.sessions.firstOrNull { it.id == id }
                if (mem != null) chatStore.saveSession(mem)
            }
        }
    }

    fun exportSessionMarkdown(id: String? = null): String {
        val session = if (id == null) {
            if (_uiState.value.isIncognito) {
                ChatSession(title = "Incognito Chat", messages = _uiState.value.incognitoMessages)
            } else {
                _uiState.value.activeSession
            }
        } else {
            chatStore.loadSession(id) ?: _uiState.value.sessions.firstOrNull { it.id == id } ?: _uiState.value.activeSession
        }
        return ChatSlashCommands.formatSessionAsMarkdown(session.title, session.messages)
    }

    fun appendSystemNotice(commandLabel: String, body: String) {
        val notice = ChatMessage(
            role = "assistant",
            content = body,
            modelName = "Command · $commandLabel",
            modelBackend = "system",
            timestampMs = System.currentTimeMillis(),
            isSystemNotice = true
        )
        _uiState.update { state ->
            if (state.isIncognito) {
                state.copy(incognitoMessages = state.incognitoMessages + notice, inputText = "")
            } else {
                val updated = state.activeSession.copy(
                    updatedAt = System.currentTimeMillis(),
                    messages = state.activeSession.messages + notice
                )
                state.copy(
                    activeSession = updated,
                    sessions = mergeSession(state.sessions, updated),
                    inputText = ""
                )
            }
        }
    }

    fun executeSlashCommand(rawInput: String): String {
        val parsed = ChatSlashCommands.parseSlashCommand(rawInput)
            ?: return "Not a slash command."
        val cmd = parsed.command
        val arg = parsed.arg

        return when (cmd) {
            "/help" -> {
                val md = ChatSlashCommands.buildHelpMarkdown()
                appendSystemNotice("/help", md)
                md
            }
            "/clear" -> {
                _uiState.update { state ->
                    if (state.isIncognito) {
                        state.copy(
                            incognitoMessages = emptyList(),
                            incognitoThumbnails = emptyMap(),
                            inputText = "",
                            errorMessage = null
                        )
                    } else {
                        val cleared = state.activeSession.copy(
                            updatedAt = System.currentTimeMillis(),
                            lastMessagePreview = "",
                            lastModelName = null,
                            lastModelBackend = null,
                            hasImages = false,
                            messages = emptyList()
                        )
                        chatStore.saveSession(cleared)
                        state.copy(
                            activeSession = cleared,
                            sessions = mergeSession(state.sessions, cleared),
                            inputText = "",
                            errorMessage = null
                        )
                    }
                }
                scope.launch { engine.resetLlm() }
                "Chat cleared and KV context reset."
            }
            "/stats" -> {
                val (mName, mTag) = activeModelProvider()
                val backend = if (mName != null) ChatRepository.backendFromTag(mTag) else "none"
                val pid = workerPidProvider()
                val rss = if (pid > 0) ProcessMemory.readRssMb(pid) else ProcessMemory.readRssMb()
                val vsz = if (pid > 0) ProcessMemory.readVmSizeMb(pid) else 0
                val conv = _uiState.value.displayedMessages.filterNot { it.isSystemNotice }
                val estTokens = conv.sumOf { it.content.length + it.thinking.length } / 4
                val modeStr = if (_uiState.value.isIncognito) "Incognito (RAM)" else "Normal"
                val thinkStr = if (configProvider().enableThinking) "Think" else "Fast"
                val body = buildString {
                    appendLine("- **Model:** ${mName ?: "None loaded"} (`$backend`)")
                    appendLine("- **Worker PID:** ${if (pid > 0) pid else "idle"}")
                    appendLine("- **Memory:** RSS ${rss} MB" + if (vsz > 0) " · VSZ ${vsz} MB" else "")
                    appendLine("- **Session:** ${conv.size} msgs · ~$estTokens est. tokens · $modeStr · $thinkStr")
                }.trimEnd()
                appendSystemNotice("/stats", body)
                body
            }
            "/think" -> {
                onSetThinking(true)
                val msg = "Thinking mode enabled."
                appendSystemNotice("/think", msg)
                msg
            }
            "/fast" -> {
                onSetThinking(false)
                val msg = "Fast (non-thinking) mode enabled."
                appendSystemNotice("/fast", msg)
                msg
            }
            "/incognito" -> {
                val next = !_uiState.value.isIncognito
                setIncognito(next)
                val msg = if (next) "Incognito Chat enabled (RAM only)." else "Incognito Chat exited and wiped."
                if (!next) appendSystemNotice("/incognito", msg)
                msg
            }
            "/burn" -> {
                burnIncognito()
                "Incognito RAM chat wiped and KV context reset."
            }
            "/unload" -> {
                onUnloadModel()
                val msg = "Active model worker unloaded."
                appendSystemNotice("/unload", msg)
                msg
            }
            "/rename" -> {
                if (arg.isBlank()) {
                    val msg = "Usage: `/rename <new title>`"
                    appendSystemNotice("/rename", msg)
                    msg
                } else {
                    renameSession(_uiState.value.activeSession.id, arg)
                    val msg = "Renamed chat to **${arg.trim().take(64)}**."
                    appendSystemNotice("/rename", msg)
                    msg
                }
            }
            "/export" -> {
                val md = exportSessionMarkdown()
                onCopyToClipboard(md)
                val msg = "Copied conversation Markdown (${md.length} chars) to clipboard."
                appendSystemNotice("/export", msg)
                msg
            }
            "/compact" -> {
                runCompactCommand(forceFallback = arg.equals("quick", ignoreCase = true))
            }
            else -> {
                val msg = "Unknown command `$cmd`. Try `/help`."
                appendSystemNotice(cmd, msg)
                msg
            }
        }
    }

    private fun runCompactCommand(forceFallback: Boolean): String {
        val state = _uiState.value
        val currentMsgs = state.displayedMessages
        val conv = currentMsgs.filterNot { it.isSystemNotice }
        if (conv.size <= 2) {
            val msg = "Nothing to compact yet (<= 2 messages)."
            appendSystemNotice("/compact", msg)
            return msg
        }

        val useLlm = !forceFallback && engine.mode.value == EngineMode.LLM && !state.isGenerating
        if (!useLlm) {
            val res = ChatSlashCommands.compactMessagesFallback(currentMsgs, keepRecent = 2)
            applyCompactedMessages(res.compactedMessages, state.isIncognito)
            val msg = "Compacted ${res.removedCount} older messages (freed ~${res.freedChars} chars, kept last ${res.keptRecentCount})."
            appendSystemNotice("/compact", msg)
            return msg
        }

        val older = conv.dropLast(2)
        val recent = conv.takeLast(2)
        val digestInput = buildString {
            appendLine("Summarize the following earlier conversation turns concisely in 3-5 bullet points preserving key facts:")
            older.forEach { m ->
                append(if (m.role == "user") "User: " else "Assistant: ")
                appendLine(m.content.take(300))
            }
        }
        _uiState.update { it.copy(inputText = "", isGenerating = true, telemetryPhase = "COMPACT") }
        onBusyChanged(true)
        scope.launch {
            val summaryBuf = StringBuilder()
            try {
                engine.generateLlm(
                    prompt = digestInput,
                    maxNewTokens = 160,
                    history = emptyList()
                ).collect { ev ->
                    when (ev) {
                        is LlmEvent.AnswerDelta -> summaryBuf.append(ev.text)
                        is LlmEvent.ContentReplaced -> {
                            summaryBuf.clear()
                            summaryBuf.append(ev.answer)
                        }
                        else -> Unit
                    }
                }
                val finalMessages = if (summaryBuf.isNotBlank()) {
                    val (mName, mTag) = activeModelProvider()
                    val summaryMsg = ChatMessage(
                        role = "assistant",
                        content = "[Context summary of ${older.size} earlier messages]\n${summaryBuf.toString().trim()}",
                        modelName = mName ?: "compactor",
                        modelBackend = ChatRepository.backendFromTag(mTag),
                        timestampMs = System.currentTimeMillis()
                    )
                    listOf(summaryMsg) + recent
                } else {
                    ChatSlashCommands.compactMessagesFallback(currentMsgs, keepRecent = 2).compactedMessages
                }
                applyCompactedMessages(finalMessages, state.isIncognito)
                engine.resetLlm()
                appendSystemNotice("/compact", "Compacted ${older.size} older messages into summary (kept last ${recent.size}).")
            } catch (_: Throwable) {
                val res = ChatSlashCommands.compactMessagesFallback(currentMsgs, keepRecent = 2)
                applyCompactedMessages(res.compactedMessages, state.isIncognito)
                appendSystemNotice("/compact", "Fallback compacted ${res.removedCount} older messages (kept last ${res.keptRecentCount}).")
            } finally {
                _uiState.update { it.copy(isGenerating = false, telemetryPhase = "") }
                onBusyChanged(false)
            }
        }
        return "Compacting ${older.size} older messages via active LLM..."
    }

    private fun applyCompactedMessages(messages: List<ChatMessage>, incognito: Boolean) {
        _uiState.update { st ->
            if (incognito) {
                st.copy(incognitoMessages = messages)
            } else {
                val lastConv = messages.lastOrNull { !it.isSystemNotice && it.content.isNotBlank() }
                val updated = st.activeSession.copy(
                    updatedAt = System.currentTimeMillis(),
                    lastMessagePreview = lastConv?.content?.replace(Regex("\\s+"), " ")?.trim()?.take(100).orEmpty(),
                    messages = messages
                )
                chatStore.saveSession(updated)
                st.copy(
                    activeSession = updated,
                    sessions = mergeSession(st.sessions, updated)
                )
            }
        }
    }

    fun resetKvCache() {
        if (_uiState.value.isGenerating) return
        scope.launch {
            engine.resetLlm()
        }
    }

    fun sendMessage(overridePrompt: String? = null) {
        if (_uiState.value.isGenerating) return
        val prompt = (overridePrompt ?: _uiState.value.inputText).trim()
        if (prompt.isEmpty()) return

        if (ChatSlashCommands.parseSlashCommand(prompt) != null) {
            executeSlashCommand(prompt)
            return
        }

        if (engine.mode.value != EngineMode.LLM) {
            _uiState.update { it.copy(errorMessage = "Load an LLM model first or type /help.") }
            return
        }

        val isIncognitoTurn = _uiState.value.isIncognito
        val attached = if (overridePrompt == null) _uiState.value.pendingImage else null
        val maxTokens = configProvider().maxNewTokens
        val sourceMessages = _uiState.value.displayedMessages
        val priorHistory = sourceMessages
            .filter { !it.isSystemNotice && it.content.isNotBlank() && (it.role == "user" || it.role == "assistant") }
            .map { it.role to it.content }
        val (activeName, activeBackendTag) = activeModelProvider()
        val attributedBackend = if (activeName != null) ChatRepository.backendFromTag(activeBackendTag) else null
        val now = System.currentTimeMillis()
        val userMsg = ChatMessage(
            role = "user",
            content = prompt,
            imagePath = if (isIncognitoTurn) null else attached?.thumbnailPath?.takeIf { it.isNotBlank() },
            timestampMs = now
        )
        val assistantMsg = ChatMessage(
            role = "assistant",
            modelName = activeName,
            modelBackend = attributedBackend,
            timestampMs = now
        )

        if (isIncognitoTurn) {
            _uiState.update { state ->
                val nextThumbs = if (attached?.previewBitmap != null) {
                    state.incognitoThumbnails + (userMsg.id to attached.previewBitmap)
                } else {
                    state.incognitoThumbnails
                }
                state.copy(
                    incognitoMessages = state.incognitoMessages + userMsg + assistantMsg,
                    incognitoThumbnails = nextThumbs,
                    inputText = "",
                    pendingImage = if (overridePrompt == null) null else state.pendingImage,
                    isGenerating = true,
                    isThinkingActive = false,
                    telemetryPhase = "PREFILL",
                    livePromptChars = prompt.length,
                    liveGenTokens = 0,
                    liveMaxTokens = maxTokens,
                    liveTtftMs = 0L,
                    liveElapsedMs = 0L,
                    liveTokPerSec = 0f,
                    liveEtaSec = 0,
                    errorMessage = null
                )
            }
        } else {
            val updatedSession = _uiState.value.activeSession.let { s ->
                val title = if (s.messages.none { !it.isSystemNotice }) prompt.take(36) else s.title
                s.copy(
                    title = title,
                    updatedAt = now,
                    lastModelName = activeName ?: s.lastModelName,
                    lastModelBackend = attributedBackend ?: s.lastModelBackend,
                    lastMessagePreview = prompt.replace(Regex("\\s+"), " ").take(100),
                    hasImages = s.hasImages || !userMsg.imagePath.isNullOrBlank(),
                    messages = s.messages + userMsg + assistantMsg
                )
            }

            _uiState.update { state ->
                state.copy(
                    activeSession = updatedSession,
                    sessions = mergeSession(state.sessions, updatedSession),
                    inputText = "",
                    pendingImage = if (overridePrompt == null) null else state.pendingImage,
                    isGenerating = true,
                    isThinkingActive = false,
                    telemetryPhase = "PREFILL",
                    livePromptChars = prompt.length,
                    liveGenTokens = 0,
                    liveMaxTokens = maxTokens,
                    liveTtftMs = 0L,
                    liveElapsedMs = 0L,
                    liveTokPerSec = 0f,
                    liveEtaSec = 0,
                    errorMessage = null
                )
            }
        }
        onBusyChanged(true)

        val thinkingBuf = StringBuilder()
        val answerBuf = StringBuilder()
        val startNs = System.nanoTime()
        var approxChunks = 0

        generationJob = scope.launch {
            try {
                engine.generateLlm(
                    prompt = prompt,
                    maxNewTokens = maxTokens,
                    history = priorHistory,
                    imageBase64Jpeg = attached?.base64Jpeg
                ).collect { event ->
                    when (event) {
                        is LlmEvent.ThinkingDelta -> {
                            thinkingBuf.append(event.text)
                            approxChunks++
                            val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000f).coerceAtLeast(0.05f)
                            patchAssistant(
                                assistantId = assistantMsg.id,
                                thinking = thinkingBuf.toString(),
                                content = answerBuf.toString(),
                                stats = null,
                                isThinking = true,
                                liveTokPerSec = approxChunks / elapsedSec
                            )
                        }
                        is LlmEvent.AnswerDelta -> {
                            answerBuf.append(event.text)
                            approxChunks++
                            val elapsedSec = ((System.nanoTime() - startNs) / 1_000_000_000f).coerceAtLeast(0.05f)
                            patchAssistant(
                                assistantId = assistantMsg.id,
                                thinking = thinkingBuf.toString(),
                                content = answerBuf.toString(),
                                stats = null,
                                isThinking = false,
                                liveTokPerSec = approxChunks / elapsedSec
                            )
                        }
                        is LlmEvent.ContentReplaced -> {
                            thinkingBuf.clear()
                            thinkingBuf.append(event.thinking)
                            answerBuf.clear()
                            answerBuf.append(event.answer)
                            patchAssistant(
                                assistantId = assistantMsg.id,
                                thinking = event.thinking,
                                content = event.answer,
                                stats = null,
                                isThinking = event.isThinkingActive,
                                liveTokPerSec = _uiState.value.liveTokPerSec
                            )
                        }
                        is LlmEvent.Progress -> {
                            _uiState.update { state ->
                                state.copy(
                                    telemetryPhase = event.phase,
                                    livePromptChars = event.promptChars,
                                    liveGenTokens = event.generatedTokens,
                                    liveTtftMs = event.ttftMs,
                                    liveElapsedMs = event.elapsedMs,
                                    liveTokPerSec = if (event.decodeTokPerSec > 0f) event.decodeTokPerSec else state.liveTokPerSec,
                                    liveEtaSec = event.etaSec,
                                    liveRssMb = event.rssMb
                                )
                            }
                        }
                        is LlmEvent.Completed -> {
                            val st = event.stats
                            val displayAnswer = if (answerBuf.isBlank() && thinkingBuf.isBlank() && st.generatedTokens > 0) {
                                val hint = st.firstTokenSummary.ifBlank { "no text" }
                                "[empty · $hint]".also { answerBuf.append(it) }
                            } else {
                                answerBuf.toString()
                            }
                            val msgStats = MessageStats(
                                promptTokens = st.promptTokens,
                                genTokens = st.generatedTokens,
                                prefillMs = st.prefillMs,
                                decodeMs = st.decodeMs,
                                ttftMs = st.ttftMs,
                                prefillTokPerSec = st.prefillTokensPerSecond,
                                decodeTokPerSec = st.decodeTokensPerSecond,
                                totalMs = st.totalMs,
                                rssMb = st.rssMb,
                                stopReason = st.stopReason.label,
                                cancelled = st.cancelled
                            )
                            val finalSession = patchAssistant(
                                assistantId = assistantMsg.id,
                                thinking = thinkingBuf.toString(),
                                content = displayAnswer,
                                stats = msgStats,
                                isThinking = false,
                                liveTokPerSec = msgStats.decodeTokPerSec,
                                incognito = isIncognitoTurn
                            )
                            if (!isIncognitoTurn && finalSession != null) {
                                chatStore.saveSession(finalSession)
                            }
                        }
                        is LlmEvent.Failed -> {
                            _uiState.update { it.copy(errorMessage = event.message) }
                        }
                    }
                }
            } finally {
                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        isThinkingActive = false,
                        telemetryPhase = ""
                    )
                }
                onBusyChanged(false)
            }
        }
    }

    fun stopGeneration() {
        engine.stopLlm()
    }

    private fun patchAssistant(
        assistantId: String,
        thinking: String,
        content: String,
        stats: MessageStats?,
        isThinking: Boolean,
        liveTokPerSec: Float,
        incognito: Boolean = _uiState.value.isIncognito
    ): ChatSession? {
        var result: ChatSession? = null
        _uiState.update { state ->
            if (incognito) {
                val updatedMessages = state.incognitoMessages.map { msg ->
                    if (msg.id == assistantId) {
                        msg.copy(thinking = thinking, content = content, stats = stats)
                    } else {
                        msg
                    }
                }
                state.copy(
                    incognitoMessages = updatedMessages,
                    isThinkingActive = isThinking,
                    liveTokPerSec = liveTokPerSec
                )
            } else {
                val updatedMessages = state.activeSession.messages.map { msg ->
                    if (msg.id == assistantId) {
                        msg.copy(thinking = thinking, content = content, stats = stats)
                    } else {
                        msg
                    }
                }
                val previewSource = content.ifBlank { thinking }
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .take(100)
                val updatedSession = state.activeSession.copy(
                    updatedAt = System.currentTimeMillis(),
                    lastMessagePreview = previewSource.ifBlank { state.activeSession.lastMessagePreview },
                    messages = updatedMessages
                )
                result = updatedSession
                state.copy(
                    activeSession = updatedSession,
                    sessions = mergeSession(state.sessions, updatedSession),
                    isThinkingActive = isThinking,
                    liveTokPerSec = liveTokPerSec
                )
            }
        }
        return result
    }

    private fun mergeSession(list: List<ChatSession>, session: ChatSession): List<ChatSession> =
        (listOf(session) + list.filterNot { it.id == session.id })
            .sortedByDescending { it.updatedAt }
}
