package com.v8core.app

import com.v8core.app.data.ChatMessage
import com.v8core.app.data.ChatRepository
import com.v8core.app.data.ChatSession
import com.v8core.app.data.ChatStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

private class StubChatStore : ChatStore {
    val map = linkedMapOf<String, ChatSession>()
    override fun listSessions(): List<ChatSession> = map.values.toList()
    override fun loadSession(id: String): ChatSession? = map[id]
    override fun saveSession(session: ChatSession) { map[session.id] = session }
    override fun deleteSession(id: String): Boolean = map.remove(id) != null
}

class ChatRepositoryTest {
    @Test
    fun classifiesDateBucketsAccurately() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 30, 14, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val now = cal.timeInMillis
        assertEquals("TODAY", ChatRepository.classifyDateBucket(now - 60_000L, now))
        assertEquals("YESTERDAY", ChatRepository.classifyDateBucket(now - 86_400_000L, now))
        assertEquals("THIS WEEK", ChatRepository.classifyDateBucket(now - (3L * 86_400_000L), now))
        assertEquals("OLDER", ChatRepository.classifyDateBucket(now - (14L * 86_400_000L), now))
    }

    @Test
    fun renameAndMetadataHelpersWorkCleanly() {
        val store = StubChatStore()
        val s = ChatSession(
            id = "s1",
            title = "Initial",
            lastModelName = "DAN-Qwen3-1.7B-MNN",
            lastModelBackend = "MNN",
            messages = listOf(
                ChatMessage(role = "user", content = "hi", imagePath = "/x.jpg"),
                ChatMessage(role = "assistant", content = "hello", modelName = "DAN-Qwen3-1.7B-MNN", modelBackend = "MNN"),
                ChatMessage(role = "assistant", content = "notice", isSystemNotice = true)
            )
        )
        store.saveSession(s)
        assertEquals(2, s.messageCount)
        assertTrue(store.renameSession("s1", "  Renamed Chat  "))
        assertEquals("Renamed Chat", store.loadSession("s1")!!.title)
        assertEquals("llama.cpp", ChatRepository.backendFromTag("GGUF"))
        assertEquals("MNN", ChatRepository.backendFromTag("MNN"))
        assertEquals("DAN-Qwen3-1.7B", ChatRepository.shortenModelName("DAN-Qwen3-1.7B-MNN"))
    }
}
