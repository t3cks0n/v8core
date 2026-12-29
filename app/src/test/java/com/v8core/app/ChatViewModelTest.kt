package com.v8core.app

import com.v8core.app.data.ChatSession
import com.v8core.app.data.ChatStore
import com.v8core.app.engine.FakeInferenceEngine
import com.v8core.app.ui.chat.ChatViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class InMemoryChatStore : ChatStore {
    val sessions = linkedMapOf<String, ChatSession>()

    override fun listSessions(): List<ChatSession> =
        sessions.values.sortedByDescending { it.updatedAt }

    override fun loadSession(id: String): ChatSession? = sessions[id]

    override fun saveSession(session: ChatSession) {
        sessions[session.id] = session
    }

    override fun deleteSession(id: String): Boolean = sessions.remove(id) != null
}

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelTest {
    @Test
    fun streamsThinkingAnswerAndPersistsTelemetry() = runTest {
        val engine = FakeInferenceEngine(chunkDelayMs = 0L)
        engine.loadLlm("/fake/config.json")
        val store = InMemoryChatStore()
        val vm = ChatViewModel(engine = engine, chatStore = store, scope = this)

        vm.updateInput("hello")
        vm.sendMessage()
        advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.isGenerating)
        assertEquals(2, state.activeSession.messages.size)
        val assistant = state.activeSession.messages.last()
        assertEquals("Analyzing prompt.", assistant.thinking)
        assertEquals("Hello from v8core 🚀", assistant.content)
        assertNotNull(assistant.stats)
        assertTrue(assistant.stats!!.genTokens > 0)
        assertFalse(assistant.stats!!.cancelled)
        assertTrue(store.sessions.containsKey(state.activeSession.id))
    }

    @Test
    fun stopGenerationMarksMessageCancelled() = runTest {
        val engine = FakeInferenceEngine(chunkDelayMs = 50L)
        engine.loadLlm("/fake/config.json")
        val store = InMemoryChatStore()
        val vm = ChatViewModel(engine = engine, chatStore = store, scope = this)

        vm.updateInput("long prompt")
        vm.sendMessage()
        runCurrent()
        advanceTimeBy(60L)
        vm.stopGeneration()
        advanceUntilIdle()

        val assistant = vm.uiState.value.activeSession.messages.last()
        assertNotNull(assistant.stats)
        assertTrue(assistant.stats!!.cancelled)
    }

    @Test
    fun showsErrorWhenNoLlmLoaded() = runTest {
        val engine = FakeInferenceEngine(chunkDelayMs = 0L)
        val store = InMemoryChatStore()
        val vm = ChatViewModel(engine = engine, chatStore = store, scope = this)

        vm.sendMessage("hello")
        assertNotNull(vm.uiState.value.errorMessage)
    }
}
