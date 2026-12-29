package com.v8core.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MnnServerSseParserTest {
    @Test
    fun ignoresBlankCommentsAndNonDataLines() {
        assertNull(MnnServerSseParser.parseLine(""))
        assertNull(MnnServerSseParser.parseLine("   "))
        assertNull(MnnServerSseParser.parseLine(": keep-alive"))
        assertNull(MnnServerSseParser.parseLine("event: message"))
    }

    @Test
    fun parsesDoneSentinel() {
        val chunk = MnnServerSseParser.parseLine("data: [DONE]")
        assertNotNull(chunk)
        assertTrue(chunk!!.isDone)
    }

    @Test
    fun parsesContentDeltaAndUtf8Emoji() {
        val line = """data: {"id":"1","object":"chat.completion.chunk","choices":[{"index":0,"delta":{"content":"Hi 🚀"},"finish_reason":null}]}"""
        val chunk = MnnServerSseParser.parseLine(line)!!
        assertFalse(chunk.isDone)
        assertEquals("Hi 🚀", chunk.contentDelta)
        assertEquals("", chunk.reasoningDelta)
        assertNull(chunk.finishReason)
    }

    @Test
    fun parsesReasoningContentDelta() {
        val line = """data: {"choices":[{"index":0,"delta":{"reasoning_content":"step 1"},"finish_reason":null}]}"""
        val chunk = MnnServerSseParser.parseLine(line)!!
        assertEquals("step 1", chunk.reasoningDelta)
        assertEquals("", chunk.contentDelta)
    }

    @Test
    fun parsesFinishReasonUsageAndMnnTimings() {
        val line = """data: {"choices":[{"index":0,"delta":{},"finish_reason":"stop"}],"usage":{"prompt_tokens":24,"completion_tokens":38},"mnn_timings":{"pp_tps":18.5,"tg_tps":4.2}}"""
        val chunk = MnnServerSseParser.parseLine(line)!!
        assertEquals("stop", chunk.finishReason)
        assertEquals(24, chunk.promptTokens)
        assertEquals(38, chunk.completionTokens)
        assertNotNull(chunk.timings)
        assertEquals(18.5f, chunk.timings!!.ppTps, 0.01f)
        assertEquals(4.2f, chunk.timings!!.tgTps, 0.01f)
    }

    @Test
    fun parsesServerErrorPayloadAndIgnoresTruncatedJson() {
        val err = MnnServerSseParser.parseLine("""data: {"error":{"message":"OOM"}}""")!!
        assertEquals("OOM", err.error)
        assertNull(MnnServerSseParser.parseLine("data: {\"choices\":["))
    }
}
