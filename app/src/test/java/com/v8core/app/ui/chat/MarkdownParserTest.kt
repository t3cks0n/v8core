package com.v8core.app.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownParserTest {
    @Test
    fun parsesHeadingsListsQuotesAndCodeBlocks() {
        val md = """
            # Title
            Hello **bold** and *italic* with `inline`.
            - Item one
            1. First step
            > A quote
            ```kotlin
            val x = 1
            ```
        """.trimIndent()

        val blocks = MarkdownParser.parseBlocks(md)
        assertEquals(6, blocks.size)
        assertTrue(blocks[0] is MarkdownBlock.Heading)
        assertTrue(blocks[1] is MarkdownBlock.Paragraph)
        assertTrue(blocks[2] is MarkdownBlock.BulletItem)
        assertTrue(blocks[3] is MarkdownBlock.NumberedItem)
        assertTrue(blocks[4] is MarkdownBlock.Quote)
        val code = blocks[5] as MarkdownBlock.CodeBlock
        assertEquals("kotlin", code.language)
        assertEquals("val x = 1", code.code)
    }

    @Test
    fun handlesUnclosedStreamingFenceAndBoldWithoutThrowing() {
        val partial = "Start **unclosed bold and `code\n```python\nprint(123)"
        val blocks = MarkdownParser.parseBlocks(partial)
        assertEquals(2, blocks.size)
        val code = blocks[1] as MarkdownBlock.CodeBlock
        assertEquals("python", code.language)
        assertEquals("print(123)", code.code)
    }
}
