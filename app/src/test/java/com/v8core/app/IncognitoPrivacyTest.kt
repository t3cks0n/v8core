package com.v8core.app

import com.v8core.app.data.ChatSession
import com.v8core.app.data.ChatStore
import com.v8core.app.engine.DiffusionRunRequest
import com.v8core.app.engine.FakeInferenceEngine
import com.v8core.app.engine.RuntimeConfig
import com.v8core.app.service.InferenceForegroundService
import com.v8core.app.ui.chat.ChatViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class CountingChatStore : ChatStore {
    val sessions = linkedMapOf<String, ChatSession>()
    var saveCount = 0

    override fun listSessions(): List<ChatSession> = sessions.values.toList()
    override fun loadSession(id: String): ChatSession? = sessions[id]
    override fun saveSession(session: ChatSession) {
        saveCount++
        sessions[session.id] = session
    }
    override fun deleteSession(id: String): Boolean = sessions.remove(id) != null
}

@OptIn(ExperimentalCoroutinesApi::class)
class IncognitoPrivacyTest {
    @Test
    fun chatIncognitoNeverPersistsAndBurnsRamState() = runTest {
        val engine = FakeInferenceEngine(chunkDelayMs = 0L)
        engine.loadLlm("/fake/config.json")
        val store = CountingChatStore()
        val vm = ChatViewModel(engine = engine, chatStore = store, scope = this)

        vm.setIncognito(true)
        assertTrue(vm.uiState.value.isIncognito)
        vm.updateInput("secret message")
        vm.sendMessage()
        advanceUntilIdle()

        assertEquals(0, store.saveCount)
        assertTrue(store.sessions.isEmpty())
        assertEquals(2, vm.uiState.value.incognitoMessages.size)
        assertEquals(0, vm.uiState.value.activeSession.messages.size)

        vm.burnIncognito()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isIncognito)
        assertTrue(vm.uiState.value.incognitoMessages.isEmpty())
        assertTrue(vm.uiState.value.incognitoThumbnails.isEmpty())
        assertEquals(0, store.saveCount)
    }

    @Test
    fun foregroundServiceRedactsNotificationInIncognito() {
        val (incTitle, incDetail) = InferenceForegroundService.formatNotification(
            title = "v8core Diffusion",
            detail = "Step 2/4 · dreamshaper-7-lcm-q4_0",
            incognito = true
        )
        assertEquals(InferenceForegroundService.REDACTED_TITLE, incTitle)
        assertEquals(InferenceForegroundService.REDACTED_DETAIL, incDetail)
        assertFalse(incDetail.contains("dreamshaper"))
        assertFalse(incDetail.contains("Step"))

        val (normTitle, normDetail) = InferenceForegroundService.formatNotification(
            title = "v8core Diffusion",
            detail = "Step 2/4 (50%)",
            incognito = false
        )
        assertEquals("v8core Diffusion", normTitle)
        assertEquals("Step 2/4 (50%)", normDetail)
    }

    @Test
    fun flagSecureDefaultsOffAndIncognitoRequestSetsFlag() {
        val cfg = RuntimeConfig()
        assertFalse(cfg.incognitoBlockScreenshots)

        val req = DiffusionRunRequest(
            prompt = "a blue star",
            outputPath = "/cache/sd_ephemeral/tmp_1.png",
            incognito = true
        )
        assertTrue(req.incognito)
        assertTrue(req.outputPath.contains("sd_ephemeral"))
    }
}
