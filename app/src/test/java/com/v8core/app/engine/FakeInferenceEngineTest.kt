package com.v8core.app.engine

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeInferenceEngineTest {
    @Test
    fun streamsThinkingAndAnswerTokens() = runTest {
        val engine = FakeInferenceEngine(chunkDelayMs = 0L)
        assertTrue(engine.loadLlm("/fake/config.json"))
        assertEquals(EngineMode.LLM, engine.mode.value)

        val events = engine.generateLlm("hi", maxNewTokens = 32).toList()
        val thinking = events.filterIsInstance<LlmEvent.ThinkingDelta>().joinToString("") { it.text }
        val answer = events.filterIsInstance<LlmEvent.AnswerDelta>().joinToString("") { it.text }
        val completed = events.filterIsInstance<LlmEvent.Completed>().single()

        assertEquals("Analyzing prompt.", thinking)
        assertEquals("Hello from v8core 🚀", answer)
        assertFalse(completed.stats.cancelled)
    }

    @Test
    fun stopLlmMarksCancelled() = runTest {
        val engine = FakeInferenceEngine(chunkDelayMs = 0L)
        engine.loadLlm("/fake/config.json")

        val events = mutableListOf<LlmEvent>()
        engine.generateLlm("hi", maxNewTokens = 32).collect { event ->
            events.add(event)
            if (events.size == 1) {
                engine.stopLlm()
            }
        }
        val completed = events.filterIsInstance<LlmEvent.Completed>().single()
        assertTrue(completed.stats.cancelled)
    }

    @Test
    fun enforcesMutualExclusionBetweenLlmAndDiffusion() = runTest {
        val engine = FakeInferenceEngine(chunkDelayMs = 0L)
        assertTrue(engine.loadLlm("/fake/llm/config.json"))
        assertEquals(EngineMode.LLM, engine.mode.value)

        assertTrue(engine.loadDiffusion("/fake/sd", modelType = 0, memoryMode = 0))
        assertEquals(EngineMode.DIFFUSION, engine.mode.value)

        val llmEvents = engine.generateLlm("hi").toList()
        assertTrue(llmEvents.single() is LlmEvent.Failed)

        val progress = mutableListOf<Int>()
        assertTrue(engine.runDiffusion("cat", "/fake/out.png", steps = 4, seed = 42) {
            progress.add(it)
        })
        assertEquals(listOf(25, 50, 75, 100), progress)

        engine.unloadAll()
        assertEquals(EngineMode.IDLE, engine.mode.value)
    }
}
