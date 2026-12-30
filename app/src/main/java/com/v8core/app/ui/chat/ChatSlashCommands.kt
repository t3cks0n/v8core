package com.v8core.app.ui.chat

import com.v8core.app.data.ChatMessage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SlashCommandSpec(
    val command: String,
    val usage: String,
    val description: String,
    val requiresModel: Boolean = false,
    val autoExecute: Boolean = true
)

data class ParsedSlashCommand(
    val command: String,
    val arg: String,
    val raw: String
)

data class CompactionResult(
    val compactedMessages: List<ChatMessage>,
    val removedCount: Int,
    val keptRecentCount: Int,
    val freedChars: Int
)

object ChatSlashCommands {
    val all: List<SlashCommandSpec> = listOf(
        SlashCommandSpec("/clear", "/clear", "Clear current chat messages and reset KV context"),
        SlashCommandSpec("/compact", "/compact [quick]", "Summarize older turns and keep last 2 verbatim"),
        SlashCommandSpec("/help", "/help", "Show all available slash commands"),
        SlashCommandSpec("/stats", "/stats", "Show active model, PID, RAM, turns, and est. tokens"),
        SlashCommandSpec("/think", "/think", "Switch to Thinking (reasoning) mode"),
        SlashCommandSpec("/fast", "/fast", "Switch to Fast (non-thinking) mode"),
        SlashCommandSpec("/incognito", "/incognito", "Toggle RAM-only Incognito Chat mode"),
        SlashCommandSpec("/burn", "/burn", "Wipe Incognito RAM chat & reset KV context"),
        SlashCommandSpec("/unload", "/unload", "Unload active model worker immediately"),
        SlashCommandSpec("/rename", "/rename <new title>", "Rename current session", autoExecute = false),
        SlashCommandSpec("/export", "/export", "Copy conversation as Markdown to clipboard")
    )

    fun parseSlashCommand(input: String): ParsedSlashCommand? {
        val trimmed = input.trim()
        if (!trimmed.startsWith("/") || trimmed.length < 2) return null
        if (trimmed.contains("\n")) return null
        val firstSpace = trimmed.indexOfFirst { it.isWhitespace() }
        val cmd = (if (firstSpace > 0) trimmed.substring(0, firstSpace) else trimmed).lowercase(Locale.US)
        val arg = if (firstSpace > 0) trimmed.substring(firstSpace).trim() else ""
        return ParsedSlashCommand(command = cmd, arg = arg, raw = trimmed)
    }

    fun filterSlashCommands(prefix: String): List<SlashCommandSpec> {
        val trimmed = prefix.trim()
        if (!trimmed.startsWith("/") || trimmed.contains("\n")) return emptyList()
        val cmdPart = trimmed.substringBefore(" ").lowercase(Locale.US)
        if (cmdPart == "/") return all
        return all.filter { spec -> spec.command.startsWith(cmdPart) }
    }

    fun buildHelpMarkdown(): String = buildString {
        appendLine("Available slash commands (work even without a loaded model):")
        appendLine()
        for (spec in all) {
            append("- `").append(spec.usage).append("` — ").appendLine(spec.description)
        }
    }.trimEnd()

    fun compactMessagesFallback(
        messages: List<ChatMessage>,
        keepRecent: Int = 2
    ): CompactionResult {
        val conversational = messages.filterNot { it.isSystemNotice }
        if (conversational.size <= keepRecent) {
            return CompactionResult(
                compactedMessages = messages,
                removedCount = 0,
                keptRecentCount = conversational.size,
                freedChars = 0
            )
        }
        val older = conversational.dropLast(keepRecent)
        val recent = conversational.takeLast(keepRecent)
        val originalChars = older.sumOf { it.content.length + it.thinking.length }

        val summaryLines = older.mapNotNull { msg ->
            val clean = msg.content.replace(Regex("\\s+"), " ").trim()
            if (clean.isEmpty()) return@mapNotNull null
            val roleLabel = if (msg.role == "user") "User" else "Assistant"
            val snippet = if (clean.length > 90) clean.take(87) + "..." else clean
            "- **$roleLabel:** $snippet"
        }
        val summaryText = buildString {
            appendLine("[Context digest of ${older.size} earlier messages]")
            summaryLines.take(10).forEach { appendLine(it) }
            if (summaryLines.size > 10) appendLine("- ...and ${summaryLines.size - 10} more turns")
        }.trimEnd()

        val summaryMsg = ChatMessage(
            role = "assistant",
            content = summaryText,
            modelName = "compactor",
            modelBackend = "local",
            isSystemNotice = false
        )
        val freed = (originalChars - summaryText.length).coerceAtLeast(0)
        return CompactionResult(
            compactedMessages = listOf(summaryMsg) + recent,
            removedCount = older.size,
            keptRecentCount = recent.size,
            freedChars = freed
        )
    }

    fun formatSessionAsMarkdown(
        sessionTitle: String,
        messages: List<ChatMessage>
    ): String {
        val timeFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        return buildString {
            append("# ").appendLine(sessionTitle.ifBlank { "v8core Chat" })
            appendLine()
            for (msg in messages) {
                if (msg.isSystemNotice) continue
                val ts = timeFmt.format(Date(msg.timestampMs))
                if (msg.role == "user") {
                    append("### User · ").appendLine(ts)
                } else {
                    val attr = listOfNotNull(
                        msg.modelName?.takeIf { it.isNotBlank() },
                        msg.modelBackend?.takeIf { it.isNotBlank() }
                    ).joinToString(" · ").ifBlank { "Assistant" }
                    append("### ").append(attr).append(" · ").appendLine(ts)
                }
                if (!msg.imagePath.isNullOrBlank()) {
                    appendLine("_[Image attached]_")
                }
                if (msg.thinking.isNotBlank()) {
                    appendLine()
                    appendLine("> **Thinking:** ${msg.thinking.replace("\n", "\n> ")}")
                }
                appendLine()
                appendLine(msg.content)
                appendLine()
                msg.stats?.let { st ->
                    appendLine(
                        String.format(
                            Locale.US,
                            "_PP %.1f t/s · TG %.1f t/s · %d tok · %d MB_",
                            st.prefillTokPerSec,
                            st.decodeTokPerSec,
                            st.genTokens,
                            st.rssMb
                        )
                    )
                    appendLine()
                }
            }
        }.trimEnd()
    }
}
