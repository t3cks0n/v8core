package com.v8core.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LlamaServerSseParserTest {
    @Test
    fun parsesContentReasoningTimingsAndDone() {
        assertNull(LlamaServerSseParser.parseLine(": keepalive"))
        assertTrue(LlamaServerSseParser.parseLine("data: [DONE]")!!.isDone)

        val r = LlamaServerSseParser.parseLine(
            """data: {"choices":[{"index":0,"delta":{"reasoning_content":"think"},"finish_reason":null}]}"""
        )!!
        assertEquals("think", r.reasoningDelta)

        val c = LlamaServerSseParser.parseLine(
            """data: {"choices":[{"index":0,"delta":{"content":"Hi!"},"finish_reason":"stop"}],"usage":{"prompt_tokens":18,"completion_tokens":5},"timings":{"prompt_per_second":22.4,"predicted_per_second":4.1,"prompt_n":18,"predicted_n":5}}"""
        )!!
        assertEquals("Hi!", c.contentDelta)
        assertEquals("stop", c.finishReason)
        assertEquals(18, c.promptTokens)
        assertEquals(5, c.completionTokens)
        assertNotNull(c.timings)
        assertEquals(22.4f, c.timings!!.promptPerSecond, 0.01f)
        assertEquals(4.1f, c.timings!!.predictedPerSecond, 0.01f)
    }
}
