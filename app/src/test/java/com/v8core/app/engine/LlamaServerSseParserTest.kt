package com.v8core.app.engine

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun buildsPlainTextAndMultimodalVisionPayloads() {
        val cfg = RuntimeConfig(systemPrompt = "Be concise.")
        val plainBody = JSONObject(
            LlamaServerProcessClient.buildChatRequestBody(
                modelName = "lfm3",
                prompt = "Hello",
                history = listOf("user" to "Hi", "assistant" to "Hey"),
                maxNewTokens = 128,
                config = cfg,
                imageBase64Jpeg = null
            )
        )
        val plainMsgs = plainBody.getJSONArray("messages")
        assertEquals(4, plainMsgs.length())
        assertEquals("Hello", plainMsgs.getJSONObject(3).getString("content"))

        val visionBody = JSONObject(
            LlamaServerProcessClient.buildChatRequestBody(
                modelName = "lfm3",
                prompt = "What is this?",
                history = listOf("user" to "Prev"),
                maxNewTokens = 64,
                config = cfg,
                imageBase64Jpeg = "QUJDREVGRw=="
            )
        )
        val visionMsgs = visionBody.getJSONArray("messages")
        assertEquals("Prev", visionMsgs.getJSONObject(1).getString("content"))
        val contentArr = visionMsgs.getJSONObject(2).getJSONArray("content")
        assertEquals(2, contentArr.length())
        assertEquals("image_url", contentArr.getJSONObject(0).getString("type"))
        assertEquals(
            "data:image/jpeg;base64,QUJDREVGRw==",
            contentArr.getJSONObject(0).getJSONObject("image_url").getString("url")
        )
        assertEquals("text", contentArr.getJSONObject(1).getString("type"))
        assertEquals("What is this?", contentArr.getJSONObject(1).getString("text"))

        val argvNoMm = LlamaServerProcessClient.buildArgv("/bin/llama", "/m.gguf", 8080, cfg, null)
        assertFalse(argvNoMm.contains("--mmproj"))
        val argvMm = LlamaServerProcessClient.buildArgv("/bin/llama", "/m.gguf", 8080, cfg, "/mmproj.gguf")
        assertTrue(argvMm.contains("--mmproj"))
        assertTrue(argvMm.contains("/mmproj.gguf"))

        val q8Cfg = cfg.copy(
            kvCacheQuant = KvCacheQuant.Q8_0,
            flashAttention = false,
            kvPrefixReuse = true,
            contextSize = 4096,
            prefillThreads = 6,
            pinBigCores = true
        )
        val q8Argv = LlamaServerProcessClient.buildArgv("/bin/llama", "/m.gguf", 8080, q8Cfg, isBenchmark = false)
        assertEquals("4096", q8Argv[q8Argv.indexOf("-c") + 1])
        assertEquals("6", q8Argv[q8Argv.indexOf("-tb") + 1])
        assertEquals("256", q8Argv[q8Argv.indexOf("-ub") + 1])
        assertEquals("on", q8Argv[q8Argv.indexOf("--flash-attn") + 1])
        assertEquals("q8_0", q8Argv[q8Argv.indexOf("-ctk") + 1])
        assertEquals("q8_0", q8Argv[q8Argv.indexOf("-ctv") + 1])
        assertEquals("256", q8Argv[q8Argv.indexOf("--cache-reuse") + 1])
        assertFalse(LlamaServerProcessClient.shouldPinBigCores(q8Cfg))

        val benchArgv = LlamaServerProcessClient.buildArgv("/bin/llama", "/m.gguf", 8080, q8Cfg, isBenchmark = true)
        assertEquals("0", benchArgv[benchArgv.indexOf("--cache-reuse") + 1])
        val benchBody = JSONObject(
            LlamaServerProcessClient.buildChatRequestBody("lfm3", "hi", emptyList(), 16, q8Cfg, cachePrompt = false)
        )
        assertFalse(benchBody.getBoolean("cache_prompt"))
        val chatBody = JSONObject(
            LlamaServerProcessClient.buildChatRequestBody("lfm3", "hi", emptyList(), 16, q8Cfg, cachePrompt = true)
        )
        assertTrue(chatBody.getBoolean("cache_prompt"))
    }
}
