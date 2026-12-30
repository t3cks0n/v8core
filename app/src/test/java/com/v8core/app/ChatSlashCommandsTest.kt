package com.v8core.app

import com.v8core.app.data.ChatMessage
import com.v8core.app.ui.chat.ChatSlashCommands
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatSlashCommandsTest {
    @Test
    fun parsesAndFiltersAllCommandsCleanly() {
        assertNull(ChatSlashCommands.parseSlashCommand("hello world"))
        assertNull(ChatSlashCommands.parseSlashCommand("/"))
        assertNull(ChatSlashCommands.parseSlashCommand("/help\nline2"))

        val help = ChatSlashCommands.parseSlashCommand("/help")!!
        assertEquals("/help", help.command)
        assertEquals("", help.arg)

        val rename = ChatSlashCommands.parseSlashCommand("  /RENAME  My Helio Chat  ")!!
        assertEquals("/rename", rename.command)
        assertEquals("My Helio Chat", rename.arg)

        assertEquals(ChatSlashCommands.all.size, ChatSlashCommands.filterSlashCommands("/").size)
        val cMatches = ChatSlashCommands.filterSlashCommands("/c").map { it.command }
        assertTrue(cMatches.contains("/clear"))
        assertTrue(cMatches.contains("/compact"))
        assertFalse(cMatches.contains("/help"))
    }

    @Test
    fun compactsOlderMessagesDeterministicallyAndKeepsRecentTwo() {
        val msgs = listOf(
            ChatMessage(role = "user", content = "Turn 1 user question with some extra details to compress"),
            ChatMessage(role = "assistant", content = "Turn 1 assistant reply with explanation"),
            ChatMessage(role = "assistant", content = "Notice", isSystemNotice = true),
            ChatMessage(role = "user", content = "Turn 2 question"),
            ChatMessage(role = "assistant", content = "Turn 2 answer"),
            ChatMessage(role = "user", content = "Recent user"),
            ChatMessage(role = "assistant", content = "Recent assistant")
        )
        val res = ChatSlashCommands.compactMessagesFallback(msgs, keepRecent = 2)
        assertEquals(4, res.removedCount)
        assertEquals(2, res.keptRecentCount)
        assertEquals(3, res.compactedMessages.size)
        assertTrue(res.compactedMessages.first().content.contains("[Context digest"))
        assertEquals("Recent user", res.compactedMessages[1].content)
        assertEquals("Recent assistant", res.compactedMessages[2].content)
    }

    @Test
    fun formatsMarkdownWithModelAttributionAndSkipsSystemNotices() {
        val md = ChatSlashCommands.formatSessionAsMarkdown(
            sessionTitle = "Attribution Test",
            messages = listOf(
                ChatMessage(role = "user", content = "Hi there"),
                ChatMessage(role = "assistant", content = "cmd output", isSystemNotice = true),
                ChatMessage(
                    role = "assistant",
                    content = "Hello!",
                    modelName = "DAN-Qwen3-1.7B-MNN",
                    modelBackend = "MNN",
                    timestampMs = 1_700_000_000_000L
                )
            )
        )
        assertTrue(md.contains("# Attribution Test"))
        assertTrue(md.contains("DAN-Qwen3-1.7B-MNN · MNN"))
        assertTrue(md.contains("Hello!"))
        assertFalse(md.contains("cmd output"))
        assertNotNull(ChatSlashCommands.all.firstOrNull { it.command == "/rename" && !it.autoExecute })
    }
}
