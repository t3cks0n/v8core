package com.v8core.app.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v8core.app.ui.theme.AccentBlue
import com.v8core.app.ui.theme.ObsidianBg
import com.v8core.app.ui.theme.ObsidianBorder
import com.v8core.app.ui.theme.ObsidianCardHigh

sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data class BulletItem(val text: String) : MarkdownBlock
    data class NumberedItem(val number: String, val text: String) : MarkdownBlock
    data class Quote(val text: String) : MarkdownBlock
    data class CodeBlock(val language: String, val code: String) : MarkdownBlock
}

object MarkdownParser {
    private val HEADING_REGEX = Regex("""^(#{1,4})\s+(.*)$""")
    private val BULLET_REGEX = Regex("""^[-*+]\s+(.*)$""")
    private val NUMBERED_REGEX = Regex("""^(\d+)[.)]\s+(.*)$""")

    /**
     * Streaming-safe block parser: never throws on unclosed fenced code blocks or partial lines.
     */
    fun parseBlocks(raw: String): List<MarkdownBlock> {
        if (raw.isEmpty()) return emptyList()
        val blocks = mutableListOf<MarkdownBlock>()
        val lines = raw.replace("\r\n", "\n").split("\n")
        val paraBuf = mutableListOf<String>()
        var inCode = false
        var codeLang = ""
        val codeBuf = mutableListOf<String>()

        fun flushParagraph() {
            if (paraBuf.isNotEmpty()) {
                val joined = paraBuf.joinToString("\n").trim()
                if (joined.isNotEmpty()) blocks += MarkdownBlock.Paragraph(joined)
                paraBuf.clear()
            }
        }

        for (line in lines) {
            val trimmed = line.trimStart()
            if (trimmed.startsWith("```")) {
                if (!inCode) {
                    flushParagraph()
                    inCode = true
                    codeLang = trimmed.removePrefix("```").trim()
                    codeBuf.clear()
                } else {
                    blocks += MarkdownBlock.CodeBlock(
                        language = codeLang.ifBlank { "code" },
                        code = codeBuf.joinToString("\n")
                    )
                    inCode = false
                    codeLang = ""
                    codeBuf.clear()
                }
                continue
            }
            if (inCode) {
                codeBuf += line
                continue
            }
            if (trimmed.isEmpty()) {
                flushParagraph()
                continue
            }
            val heading = HEADING_REGEX.matchEntire(trimmed)
            if (heading != null) {
                flushParagraph()
                blocks += MarkdownBlock.Heading(heading.groupValues[1].length, heading.groupValues[2])
                continue
            }
            val bullet = BULLET_REGEX.matchEntire(trimmed)
            if (bullet != null) {
                flushParagraph()
                blocks += MarkdownBlock.BulletItem(bullet.groupValues[1])
                continue
            }
            val numbered = NUMBERED_REGEX.matchEntire(trimmed)
            if (numbered != null) {
                flushParagraph()
                blocks += MarkdownBlock.NumberedItem(numbered.groupValues[1], numbered.groupValues[2])
                continue
            }
            if (trimmed.startsWith("> ")) {
                flushParagraph()
                blocks += MarkdownBlock.Quote(trimmed.removePrefix("> "))
                continue
            }
            paraBuf += line
        }
        if (inCode) {
            blocks += MarkdownBlock.CodeBlock(
                language = codeLang.ifBlank { "code" },
                code = codeBuf.joinToString("\n")
            )
        } else {
            flushParagraph()
        }
        return blocks
    }
}

@Composable
fun MarkdownText(
    text: String,
    modifier: Modifier = Modifier
) {
    val blocks = remember(text) { MarkdownParser.parseBlocks(text) }
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val baseColor = MaterialTheme.colorScheme.onSurface
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        for (block in blocks) {
            when (block) {
                is MarkdownBlock.Heading -> {
                    val style = when (block.level) {
                        1 -> MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        2 -> MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        else -> MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        text = buildInlineMarkdown(block.text, AccentBlue),
                        style = style,
                        color = baseColor
                    )
                }
                is MarkdownBlock.Paragraph -> {
                    Text(
                        text = buildInlineMarkdown(block.text, AccentBlue),
                        style = MaterialTheme.typography.bodyMedium,
                        color = baseColor
                    )
                }
                is MarkdownBlock.BulletItem -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("•", style = MaterialTheme.typography.bodyMedium, color = AccentBlue)
                        Text(
                            text = buildInlineMarkdown(block.text, AccentBlue),
                            style = MaterialTheme.typography.bodyMedium,
                            color = baseColor,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                is MarkdownBlock.NumberedItem -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${block.number}.", style = MaterialTheme.typography.bodyMedium, color = AccentBlue)
                        Text(
                            text = buildInlineMarkdown(block.text, AccentBlue),
                            style = MaterialTheme.typography.bodyMedium,
                            color = baseColor,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                is MarkdownBlock.Quote -> {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier
                                .width(2.5.dp)
                                .padding(vertical = 2.dp)
                                .background(AccentBlue)
                        )
                        Text(
                            text = buildInlineMarkdown(block.text, AccentBlue),
                            style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                            color = mutedColor,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                }
                is MarkdownBlock.CodeBlock -> {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = ObsidianBg,
                        border = BorderStroke(0.5.dp, ObsidianBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(ObsidianCardHigh)
                                    .padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = block.language,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AccentBlue
                                )
                                IconButton(
                                    onClick = { clipboard.setText(AnnotatedString(block.code)) },
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentCopy,
                                        contentDescription = "Copy code",
                                        tint = mutedColor,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = ObsidianBorder)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = block.code,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 12.5.sp,
                                        lineHeight = 17.sp
                                    ),
                                    color = baseColor
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

fun buildInlineMarkdown(raw: String, accentColor: Color): AnnotatedString = buildAnnotatedString {
    var i = 0
    val len = raw.length
    while (i < len) {
        when {
            raw.startsWith("**", i) -> {
                val end = raw.indexOf("**", i + 2)
                if (end > i + 2) {
                    pushStyle(SpanStyle(fontWeight = FontWeight.SemiBold))
                    append(raw.substring(i + 2, end))
                    pop()
                    i = end + 2
                } else {
                    append("**")
                    i += 2
                }
            }
            raw[i] == '`' -> {
                val end = raw.indexOf('`', i + 1)
                if (end > i + 1) {
                    pushStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            background = Color(0xFF1F2735),
                            color = accentColor
                        )
                    )
                    append(raw.substring(i + 1, end))
                    pop()
                    i = end + 1
                } else {
                    append('`')
                    i++
                }
            }
            raw[i] == '*' && (i + 1 < len && raw[i + 1] != ' ') -> {
                val end = raw.indexOf('*', i + 1)
                if (end > i + 1) {
                    pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                    append(raw.substring(i + 1, end))
                    pop()
                    i = end + 1
                } else {
                    append('*')
                    i++
                }
            }
            raw[i] == '[' -> {
                val closeBracket = raw.indexOf(']', i + 1)
                if (closeBracket > i + 1 && closeBracket + 1 < len && raw[closeBracket + 1] == '(') {
                    val closeParen = raw.indexOf(')', closeBracket + 2)
                    if (closeParen > closeBracket + 2) {
                        pushStyle(SpanStyle(color = accentColor))
                        append(raw.substring(i + 1, closeBracket))
                        pop()
                        i = closeParen + 1
                    } else {
                        append('[')
                        i++
                    }
                } else {
                    append('[')
                    i++
                }
            }
            else -> {
                append(raw[i])
                i++
            }
        }
    }
}
