package com.v8core.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

data class MessageStats(
    val promptTokens: Int = 0,
    val genTokens: Int = 0,
    val prefillMs: Long = 0L,
    val decodeMs: Long = 0L,
    val ttftMs: Long = prefillMs,
    val prefillTokPerSec: Float = 0f,
    val decodeTokPerSec: Float = 0f,
    val totalMs: Long = prefillMs + decodeMs,
    val rssMb: Int = 0,
    val stopReason: String = "EOS",
    val cancelled: Boolean = false
)

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: String,
    val thinking: String = "",
    val content: String = "",
    val imagePath: String? = null,
    val modelName: String? = null,
    val modelBackend: String? = null,
    val timestampMs: Long = System.currentTimeMillis(),
    val isSystemNotice: Boolean = false,
    val stats: MessageStats? = null
)

data class ChatSession(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "New Chat",
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAtMs,
    val lastModelName: String? = null,
    val lastModelBackend: String? = null,
    val lastMessagePreview: String = "",
    val hasImages: Boolean = false,
    val messages: List<ChatMessage> = emptyList()
) {
    val updatedAtMs: Long get() = updatedAt
    val messageCount: Int get() = messages.count { !it.isSystemNotice }
}

interface ChatStore {
    fun listSessions(): List<ChatSession>
    fun loadSession(id: String): ChatSession?
    fun saveSession(session: ChatSession)
    fun renameSession(sessionId: String, newTitle: String): Boolean {
        val loaded = loadSession(sessionId) ?: return false
        val cleaned = newTitle.trim().take(64)
        if (cleaned.isEmpty()) return false
        saveSession(loaded.copy(title = cleaned, updatedAt = System.currentTimeMillis()))
        return true
    }
    fun deleteSession(id: String): Boolean
}

class ChatRepository(context: Context) : ChatStore {
    private val chatsDir = File(context.filesDir, "chats").apply { mkdirs() }

    override fun listSessions(): List<ChatSession> {
        val files = chatsDir.listFiles { f -> f.isFile && f.extension == "json" } ?: return emptyList()
        return files.mapNotNull { readFile(it) }.sortedByDescending { it.updatedAt }
    }

    override fun loadSession(id: String): ChatSession? = readFile(sessionFile(id))

    override fun saveSession(session: ChatSession) {
        if (!chatsDir.exists()) chatsDir.mkdirs()
        val lastAssistant = session.messages.lastOrNull { it.role == "assistant" && !it.isSystemNotice }
        val lastConv = session.messages.lastOrNull { !it.isSystemNotice && it.content.isNotBlank() }
        val resolvedModelName = session.lastModelName ?: lastAssistant?.modelName
        val resolvedModelBackend = session.lastModelBackend ?: lastAssistant?.modelBackend
        val resolvedPreview = session.lastMessagePreview.ifBlank {
            lastConv?.content?.replace(Regex("\\s+"), " ")?.trim()?.take(100).orEmpty()
        }
        val resolvedHasImages = session.hasImages || session.messages.any { !it.imagePath.isNullOrBlank() }

        val obj = JSONObject().apply {
            put("id", session.id)
            put("title", session.title)
            put("createdAtMs", session.createdAtMs)
            put("updatedAt", session.updatedAt)
            put("updatedAtMs", session.updatedAt)
            if (!resolvedModelName.isNullOrBlank()) put("lastModelName", resolvedModelName)
            if (!resolvedModelBackend.isNullOrBlank()) put("lastModelBackend", resolvedModelBackend)
            put("lastMessagePreview", resolvedPreview)
            put("hasImages", resolvedHasImages)
            put("messages", JSONArray().apply {
                for (msg in session.messages) {
                    put(JSONObject().apply {
                        put("id", msg.id)
                        put("role", msg.role)
                        put("thinking", msg.thinking)
                        put("content", msg.content)
                        put("timestampMs", msg.timestampMs)
                        if (msg.isSystemNotice) put("isSystemNotice", true)
                        if (!msg.imagePath.isNullOrBlank()) put("imagePath", msg.imagePath)
                        if (!msg.modelName.isNullOrBlank()) put("modelName", msg.modelName)
                        if (!msg.modelBackend.isNullOrBlank()) put("modelBackend", msg.modelBackend)
                        msg.stats?.let { st ->
                            put("stats", JSONObject().apply {
                                put("promptTokens", st.promptTokens)
                                put("genTokens", st.genTokens)
                                put("prefillMs", st.prefillMs)
                                put("decodeMs", st.decodeMs)
                                put("ttftMs", st.ttftMs)
                                put("prefillTokPerSec", st.prefillTokPerSec.toDouble())
                                put("decodeTokPerSec", st.decodeTokPerSec.toDouble())
                                put("totalMs", st.totalMs)
                                put("rssMb", st.rssMb)
                                put("stopReason", st.stopReason)
                                put("cancelled", st.cancelled)
                            })
                        }
                    })
                }
            })
        }
        val file = sessionFile(session.id)
        val tmp = File(chatsDir, "${session.id}.tmp")
        tmp.writeText(obj.toString())
        if (!tmp.renameTo(file)) {
            file.writeText(obj.toString())
            tmp.delete()
        }
    }

    override fun deleteSession(id: String): Boolean {
        val file = sessionFile(id)
        return !file.exists() || file.delete()
    }

    private fun sessionFile(id: String): File {
        val safe = id.replace(Regex("[^A-Za-z0-9_-]"), "_")
        return File(chatsDir, "$safe.json")
    }

    private fun readFile(file: File): ChatSession? {
        if (!file.exists()) return null
        return runCatching {
            val obj = JSONObject(file.readText())
            val fallbackTs = obj.optLong("updatedAt", file.lastModified())
            val updatedAt = obj.optLong("updatedAtMs", fallbackTs)
            val createdAt = obj.optLong("createdAtMs", updatedAt)
            val msgArray = obj.optJSONArray("messages") ?: JSONArray()
            val messages = buildList(msgArray.length()) {
                for (i in 0 until msgArray.length()) {
                    val m = msgArray.getJSONObject(i)
                    val s = m.optJSONObject("stats")
                    val stats = s?.let {
                        val prefill = it.optLong("prefillMs", 0L)
                        val decode = it.optLong("decodeMs", 0L)
                        val cancelled = it.optBoolean("cancelled", false)
                        MessageStats(
                            promptTokens = it.optInt("promptTokens", 0),
                            genTokens = it.optInt("genTokens", 0),
                            prefillMs = prefill,
                            decodeMs = decode,
                            ttftMs = it.optLong("ttftMs", prefill),
                            prefillTokPerSec = it.optDouble("prefillTokPerSec", 0.0).toFloat(),
                            decodeTokPerSec = it.optDouble("decodeTokPerSec", 0.0).toFloat(),
                            totalMs = it.optLong("totalMs", prefill + decode),
                            rssMb = it.optInt("rssMb", 0),
                            stopReason = it.optString("stopReason", if (cancelled) "STOPPED" else "EOS"),
                            cancelled = cancelled
                        )
                    }
                    add(
                        ChatMessage(
                            id = m.optString("id", UUID.randomUUID().toString()),
                            role = m.optString("role", "user"),
                            thinking = m.optString("thinking", ""),
                            content = m.optString("content", ""),
                            imagePath = m.optString("imagePath", "").takeIf { it.isNotBlank() },
                            modelName = m.optString("modelName", "").takeIf { it.isNotBlank() },
                            modelBackend = m.optString("modelBackend", "").takeIf { it.isNotBlank() },
                            timestampMs = m.optLong("timestampMs", updatedAt),
                            isSystemNotice = m.optBoolean("isSystemNotice", false),
                            stats = stats
                        )
                    )
                }
            }
            val lastAssistant = messages.lastOrNull { it.role == "assistant" && !it.isSystemNotice }
            val lastConv = messages.lastOrNull { !it.isSystemNotice && it.content.isNotBlank() }
            val lastModelName = obj.optString("lastModelName", "").takeIf { it.isNotBlank() } ?: lastAssistant?.modelName
            val lastModelBackend = obj.optString("lastModelBackend", "").takeIf { it.isNotBlank() } ?: lastAssistant?.modelBackend
            val lastPreview = obj.optString("lastMessagePreview", "").ifBlank {
                lastConv?.content?.replace(Regex("\\s+"), " ")?.trim()?.take(100).orEmpty()
            }
            val hasImages = obj.optBoolean("hasImages", false) || messages.any { !it.imagePath.isNullOrBlank() }

            ChatSession(
                id = obj.getString("id"),
                title = obj.optString("title", "New Chat"),
                createdAtMs = createdAt,
                updatedAt = updatedAt,
                lastModelName = lastModelName,
                lastModelBackend = lastModelBackend,
                lastMessagePreview = lastPreview,
                hasImages = hasImages,
                messages = messages
            )
        }.getOrNull()
    }

    companion object {
        private const val MS_PER_DAY = 86_400_000L

        fun classifyDateBucket(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
            val todayCal = Calendar.getInstance().apply {
                timeInMillis = nowMs
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val startOfToday = todayCal.timeInMillis
            val startOfYesterday = startOfToday - MS_PER_DAY
            val startOfWeek = startOfToday - (6L * MS_PER_DAY)
            return when {
                timestampMs >= startOfToday -> "TODAY"
                timestampMs >= startOfYesterday -> "YESTERDAY"
                timestampMs >= startOfWeek -> "THIS WEEK"
                else -> "OLDER"
            }
        }

        fun formatSessionTime(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
            return when (classifyDateBucket(timestampMs, nowMs)) {
                "TODAY" -> SimpleDateFormat("h:mm a", Locale.US).format(Date(timestampMs)).lowercase(Locale.US)
                "YESTERDAY" -> "Yesterday"
                else -> SimpleDateFormat("MMM d", Locale.US).format(Date(timestampMs))
            }
        }

        fun formatClockTime(timestampMs: Long): String =
            SimpleDateFormat("h:mm a", Locale.US).format(Date(timestampMs)).lowercase(Locale.US)

        fun shortenModelName(raw: String): String {
            val clean = raw.removeSuffix("-MNN").removeSuffix("-heretic.i1-Q4_K_M").removeSuffix("-Q4_K_M")
            return if (clean.length > 18) clean.take(16) + "…" else clean
        }

        fun backendFromTag(tag: String?): String = when {
            tag.equals("GGUF", ignoreCase = true) || tag.equals("llama.cpp", ignoreCase = true) -> "llama.cpp"
            else -> "MNN"
        }
    }
}
