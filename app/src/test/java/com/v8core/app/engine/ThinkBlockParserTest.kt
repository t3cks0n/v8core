package com.v8core.app.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class ThinkBlockParserTest {
    @Test
    fun splitsThinkTagsAcrossChunkBoundaries() {
        val parser = ThinkBlockParser()
        val chunks = listOf(
            "Pre ", "<th", "ink>", "step ", "1", "</thi", "nk>", "Final ", "answer"
        )
        val thinking = StringBuilder()
        val answer = StringBuilder()

        for (c in chunks) {
            val res = parser.feed(c)
            thinking.append(res.thinking)
            answer.append(res.answer)
        }
        val tail = parser.finish()
        thinking.append(tail.thinking)
        answer.append(tail.answer)

        assertEquals("step 1", thinking.toString())
        assertEquals("Pre Final answer", answer.toString())
    }

    @Test
    fun emitsFalseTagPrefixAsNormalText() {
        val parser = ThinkBlockParser()
        val first = parser.feed("Check <th")
        val second = parser.feed("is out")
        val tail = parser.finish()

        assertEquals("", first.thinking + second.thinking + tail.thinking)
        assertEquals("Check <this out", first.answer + second.answer + tail.answer)
    }

    @Test
    fun flushesUnclosedThinkTagIntoThinkingChannel() {
        val parser = ThinkBlockParser()
        val a = parser.feed("<think>partial reasoning")
        val b = parser.finish()

        assertEquals("partial reasoning", a.thinking + b.thinking)
        assertEquals("", a.answer + b.answer)
    }
}
