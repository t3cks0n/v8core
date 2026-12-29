package com.v8core.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ModelValidatorTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun validatesValidAndInvalidLlmFolders() {
        val valid = temp.newFolder("qwen_llm")
        File(valid, "config.json").writeText("{}")
        File(valid, "llm.mnn").writeBytes(ByteArray(1024))

        val ok = ModelValidator.validateLlm(valid)
        assertTrue(ok.isValid)
        assertEquals(1, ok.mnnFileCount)
        assertTrue(ok.missingFiles.isEmpty())
        assertTrue(ok.sizeBytes >= 1024L)

        val missingMnn = temp.newFolder("bad_llm")
        File(missingMnn, "config.json").writeText("{}")
        val bad = ModelValidator.validateLlm(missingMnn)
        assertFalse(bad.isValid)
        assertTrue(bad.missingFiles.contains("*.mnn"))

        val missingConfig = temp.newFolder("no_cfg_llm")
        File(missingConfig, "llm.mnn").writeBytes(ByteArray(16))
        val badCfg = ModelValidator.validateLlm(missingConfig)
        assertFalse(badCfg.isValid)
        assertTrue(badCfg.missingFiles.contains("config.json"))
    }

    @Test
    fun validatesValidAndInvalidDiffusionFolders() {
        val valid = temp.newFolder("sd15")
        File(valid, "unet.mnn").writeBytes(ByteArray(2048))
        File(valid, "vae_decoder.mnn").writeBytes(ByteArray(1024))

        val ok = ModelValidator.validateDiffusion(valid)
        assertTrue(ok.isValid)
        assertEquals(2, ok.mnnFileCount)
        assertTrue(ok.sizeBytes >= 3072L)

        val empty = temp.newFolder("empty_sd")
        val bad = ModelValidator.validateDiffusion(empty)
        assertFalse(bad.isValid)
        assertEquals(1, bad.missingFiles.size)
    }
}
