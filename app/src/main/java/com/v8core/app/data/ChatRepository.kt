package com.v8core.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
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
    val stats: MessageStats? = null
)

data class ChatSession(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "New Chat",
    val updatedAt: Long = System.currentTimeMillis(),
    val messages: List<ChatMessage> = emptyList()
)

interface ChatStore {
    fun listSessions(): List<ChatSession>
    fun loadSession(id: String): ChatSession?
    fun saveSession(session: ChatSession)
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
        val obj = JSONObject().apply {
            put("id", session.id)
            put("title", session.title)
            put("updatedAt", session.updatedAt)
            put("messages", JSONArray().apply {
                for (msg in session.messages) {
                    put(JSONObject().apply {
                        put("id", msg.id)
                        put("role", msg.role)
                        put("thinking", msg.thinking)
                        put("content", msg.content)
                        if (!msg.imagePath.isNullOrBlank()) {
                            put("imagePath", msg.imagePath)
                        }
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
                            stats = stats
                        )
                    )
                }
            }
            ChatSession(
                id = obj.getString("id"),
                title = obj.optString("title", "New Chat"),
                updatedAt = obj.optLong("updatedAt", file.lastModified()),
                messages = messages
            )
        }.getOrNull()
    }
}
