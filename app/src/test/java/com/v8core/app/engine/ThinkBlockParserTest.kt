package com.v8core.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ThinkBlockParserTest {
    @Test
    fun splitsThinkTagsAcrossChunkBoundaries() {
        val parser = ThinkBlockParser()
        val chunks = listOf(
            "Pre ", "<th", "ink>", "step ", "1", "</thi", "nk>", "Final ", "answer"
        )
        for (c in chunks) parser.append(c)
        val snap = parser.finish()

        assertEquals("step 1", snap.thinking)
        assertEquals("Pre Final answer", snap.answer)
        assertFalse(snap.isThinkingActive)
    }

    @Test
    fun handlesImplicitOpenOrphanCloseTag() {
        val parser = ThinkBlockParser()
        parser.append("thought text")
        parser.append("</th")
        parser.append("ink>final answer")
        val snap = parser.finish()

        assertEquals("thought text", snap.thinking)
        assertEquals("final answer", snap.answer)
    }

    @Test
    fun handlesGemmaThoughtAndChannelAndBracketVariants() {
        val p1 = ThinkBlockParser()
        p1.append("<|thought|>plan A<|/thought|>ok")
        assertEquals("plan A", p1.finish().thinking)
        assertEquals("ok", p1.finish().answer)

        val p2 = ThinkBlockParser()
        p2.append("<|channel>thought\nplan B<channel|>done")
        assertEquals("plan B", p2.finish().thinking)
        assertEquals("done", p2.finish().answer)

        val p3 = ThinkBlockParser()
        p3.append("[THINK]plan C[/THINK]yes")
        assertEquals("plan C", p3.finish().thinking)
        assertEquals("yes", p3.finish().answer)
    }

    @Test
    fun emitsFalseTagPrefixAsNormalText() {
        val parser = ThinkBlockParser()
        parser.append("Check <th")
        parser.append("is out")
        val snap = parser.finish()

        assertEquals("", snap.thinking)
        assertEquals("Check <this out", snap.answer)
    }

    @Test
    fun flushesUnclosedExplicitThinkTagIntoThinkingChannel() {
        val parser = ThinkBlockParser()
        parser.append("<think>partial reasoning")
        val snap = parser.finish()

        assertEquals("partial reasoning", snap.thinking)
        assertEquals("", snap.answer)
    }

    @Test
    fun implicitOpenWithoutCloseTagFallsBackToAnswer() {
        val parser = ThinkBlockParser(assumeImplicitOpen = true)
        parser.append("just a normal reply")
        val snap = parser.finish()

        assertEquals("", snap.thinking)
        assertEquals("just a normal reply", snap.answer)
    }
}
