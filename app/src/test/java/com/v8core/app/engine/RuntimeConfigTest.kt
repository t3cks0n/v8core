package com.v8core.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeConfigTest {
    @Test
    fun verifiesAutoMmapThresholdAndOverrideJson() {
        val config = RuntimeConfig()
        assertEquals(4, config.threads)
        assertEquals("high", config.powerMode)
        assertEquals(MmapMode.AUTO, config.mmapMode)
        assertEquals(512, config.maxNewTokens)
        assertEquals(0.7f, config.temperature, 0.0001f)
        assertEquals(0.9f, config.topP, 0.0001f)
        assertFalse(config.enableThinking)
        assertTrue(config.verboseTelemetry)
        assertFalse(config.immersiveFullscreen)
        assertEquals(MemoryMode.LOW_RAM, config.diffusionMemoryMode)
        assertEquals(4, config.diffusionSteps)
        assertEquals(DiffusionSampler.LCM, config.diffusionSampler)

        assertFalse(config.resolveUseMmap(926.6f))
        assertTrue(config.resolveUseMmap(2400f))

        val smallJson = config.toMnnOverrideJson(modelSizeMb = 926.6f, tmpPath = "/data/cache/mnn")
        assertTrue(smallJson.contains("\"power\":\"high\""))
        assertTrue(smallJson.contains("\"use_mmap\":false"))
        assertFalse(smallJson.contains("kvcache_mmap"))
        assertTrue(smallJson.contains("\"reuse_kv\":true"))
        assertTrue(smallJson.contains("\"jinja\":{\"context\":{\"enable_thinking\":false}}"))

        val largeJson = config.toMnnOverrideJson(
            modelSizeMb = 2500f,
            tmpPath = "/data/cache/mnn",
            supportsThinking = false,
            allowReuseKv = false,
            allowKvCacheMmap = false,
            useCachedMmap = false
        )
        assertTrue(largeJson.contains("\"use_mmap\":true"))
        assertTrue(largeJson.contains("\"mmap_size\":64"))
        assertTrue(largeJson.contains("\"use_cached_mmap\":false"))
        assertFalse(largeJson.contains("kvcache_mmap"))
        assertTrue(largeJson.contains("\"tmp_path\":\"/data/cache/mnn\""))
        assertTrue(largeJson.contains("\"reuse_kv\":false"))
        assertFalse(largeJson.contains("enable_thinking"))

        val req = DiffusionRunRequest(
            prompt = "sunset",
            outputPath = "/tmp/out.png",
            negativePrompt = "blurry",
            clipSkip = 2,
            cfgScale = 2.0f
        )
        assertEquals("blurry", req.negativePrompt)
        assertEquals(2, req.clipSkip)
        assertEquals(2.0f, req.cfgScale, 0.001f)
    }

    @Test
    fun verifiesDiffusionSamplersAndMemoryModeConstants() {
        assertEquals(0, MemoryMode.LOW_RAM)
        assertEquals(2, MemoryMode.BALANCED)
        assertEquals(1, MemoryMode.FAST)
        assertEquals(0, DiffusionSampler.LCM)
        assertEquals(1, DiffusionSampler.EULER)
        assertEquals(2, DiffusionSampler.EULER_A)
        assertEquals(3, DiffusionSampler.DPM_PP_2M)
        assertEquals(4, DiffusionSampler.HEUN)
        assertEquals(5, DiffusionSampler.DPM2)
    }
}
