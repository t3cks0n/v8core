package com.v8core.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SdCliProgressParserTest {
    @Test
    fun parsesStepProgressWithSecPerItAndItPerSec() {
        val p1 = SdCliProgressParser.parseLine("  |===---| 2/4 - 12.50s/it", 4)
        assertNotNull(p1)
        assertEquals(2, p1!!.step)
        assertEquals(4, p1.totalSteps)
        assertEquals(50, p1.percent)
        assertEquals(12.5f, p1.secPerStep, 0.01f)
        assertEquals(25, p1.etaSeconds)

        val p2 = SdCliProgressParser.parseLine("\u001B[32m3/4 - 0.50it/s 75%\u001B[0m", 4)
        assertNotNull(p2)
        assertEquals(3, p2!!.step)
        assertEquals(75, p2.percent)
        assertEquals(2.0f, p2.secPerStep, 0.01f)

        assertNull(SdCliProgressParser.parseLine("loading model weights", 4))
    }

    @Test
    fun buildsLowRamAndBalancedArgvCleanly() {
        val req = DiffusionRunRequest(
            prompt = "a red apple",
            negativePrompt = "blurry",
            outputPath = "/tmp/out.png",
            width = 256,
            height = 256,
            steps = 4,
            seed = 42,
            cfgScale = 1.5f,
            clipSkip = 1,
            batchCount = 1,
            samplerId = DiffusionSampler.LCM
        )
        val lowRam = SdCliProgressParser.buildArgv("/bin/sd", "/m.gguf", req, threads = 4, memoryMode = MemoryMode.LOW_RAM, supportsBatchedCfgOff = true)
        assertTrue(lowRam.contains("--vae-tiling"))
        assertTrue(lowRam.contains("--batched-cfg"))
        assertTrue(lowRam.contains("off"))
        assertTrue(lowRam.contains("lcm"))
        assertTrue(lowRam.contains("-n"))

        val fast = SdCliProgressParser.buildArgv("/bin/sd", "/m.gguf", req, threads = 4, memoryMode = MemoryMode.FAST, supportsBatchedCfgOff = true)
        assertFalse(fast.contains("--vae-tiling"))
        assertFalse(fast.contains("--batched-cfg"))

        val withTaesd = SdCliProgressParser.buildArgv(
            "/bin/sd", "/m.gguf",
            req.copy(taesdPath = "/data/user/0/com.v8core.app/files/sd_aux/taesd_decoder.safetensors"),
            threads = 4,
            memoryMode = MemoryMode.LOW_RAM,
            supportsBatchedCfgOff = true
        )
        assertTrue(withTaesd.contains("--taesd"))
        assertTrue(withTaesd.contains("/data/user/0/com.v8core.app/files/sd_aux/taesd_decoder.safetensors"))
        assertFalse(withTaesd.contains("--vae-tiling"))
        assertFalse(withTaesd.contains("--taesd-preview-only"))

        val prevProj = SdCliProgressParser.buildArgv(
            "/bin/sd", "/m.gguf",
            req.copy(previewMode = SdPreviewMode.PROJ, previewPath = "/cache/live_preview.png"),
            threads = 4,
            memoryMode = MemoryMode.LOW_RAM
        )
        assertTrue(prevProj.contains("--preview"))
        assertTrue(prevProj.contains("proj"))
        assertTrue(prevProj.contains("--preview-path"))
        assertTrue(prevProj.contains("/cache/live_preview.png"))
        assertTrue(prevProj.contains("--preview-interval"))
        assertTrue(prevProj.contains("1"))

        val prevOff = SdCliProgressParser.buildArgv(
            "/bin/sd", "/m.gguf",
            req.copy(previewMode = SdPreviewMode.OFF, previewPath = "/cache/live_preview.png"),
            threads = 4,
            memoryMode = MemoryMode.LOW_RAM
        )
        assertFalse(prevOff.contains("--preview"))
        assertFalse(prevOff.contains("--preview-path"))

        val prevTaeNoFile = SdCliProgressParser.buildArgv(
            "/bin/sd", "/m.gguf",
            req.copy(previewMode = SdPreviewMode.TAE, previewPath = "/cache/live_preview.png", taesdPath = null),
            threads = 4,
            memoryMode = MemoryMode.LOW_RAM
        )
        val prevIdx = prevTaeNoFile.indexOf("--preview")
        assertTrue(prevIdx >= 0)
        assertEquals("proj", prevTaeNoFile[prevIdx + 1])

        val prevTaeWithFile = SdCliProgressParser.buildArgv(
            "/bin/sd", "/m.gguf",
            req.copy(previewMode = SdPreviewMode.TAE, previewPath = "/cache/live_preview.png", taesdPath = "/taesd.safetensors"),
            threads = 4,
            memoryMode = MemoryMode.LOW_RAM
        )
        assertEquals("tae", prevTaeWithFile[prevTaeWithFile.indexOf("--preview") + 1])
    }
}
