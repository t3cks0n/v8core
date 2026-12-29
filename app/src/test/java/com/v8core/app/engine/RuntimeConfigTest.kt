package com.v8core.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeConfigTest {
    @Test
    fun verifiesHelioG36DefaultsAndOverrideJson() {
        val config = RuntimeConfig()
        assertEquals(4, config.threads)
        assertEquals("high", config.powerMode)
        assertFalse(config.useMmap)
        assertEquals(512, config.maxNewTokens)
        assertEquals(0.7f, config.temperature, 0.0001f)
        assertEquals(0.9f, config.topP, 0.0001f)
        assertFalse(config.enableThinking)
        assertFalse(config.immersiveFullscreen)
        assertEquals(MemoryMode.LOW_RAM, config.diffusionMemoryMode)
        assertEquals(6, config.diffusionSteps)

        val json = config.toMnnOverrideJson()
        assertTrue(json.contains("\"thread_num\":4"))
        assertTrue(json.contains("\"power\":\"high\""))
        assertTrue(json.contains("\"use_mmap\":false"))
        assertTrue(json.contains("\"reuse_kv\":true"))
        assertTrue(json.contains("\"max_new_tokens\":512"))
        assertTrue(json.contains("\"temperature\":0.7000"))
        assertTrue(json.contains("\"topP\":0.9000"))
        assertTrue(json.contains("\"backend_type\":\"cpu\""))
        assertTrue(json.contains("\"jinja\":{\"context\":{\"enable_thinking\":false}}"))
    }

    @Test
    fun verifiesThinkingOverrideJsonAndG36Preset() {
        val opt = RuntimeConfig.helioG36Optimal(immersiveFullscreen = true)
        assertEquals("high", opt.powerMode)
        assertFalse(opt.useMmap)
        assertFalse(opt.enableThinking)
        assertTrue(opt.immersiveFullscreen)

        val thinkJson = opt.copy(enableThinking = true).toThinkingOverrideJson()
        assertEquals("{\"jinja\":{\"context\":{\"enable_thinking\":true}}}", thinkJson)
    }

    @Test
    fun verifiesMnnDiffusionMemoryModeConstants() {
        assertEquals(0, MemoryMode.LOW_RAM)
        assertEquals(2, MemoryMode.BALANCED)
        assertEquals(1, MemoryMode.FAST)
    }
}
