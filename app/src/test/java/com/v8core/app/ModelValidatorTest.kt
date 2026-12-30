package com.v8core.app.data

import com.v8core.app.engine.DiffusionModelTypes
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
        assertEquals(DiffusionModelTypes.SD_1_5, ok.autoDiffusionType)
        assertTrue(ok.sizeBytes >= 3072L)

        val empty = temp.newFolder("empty_sd")
        val bad = ModelValidator.validateDiffusion(empty)
        assertFalse(bad.isValid)
        assertEquals(1, bad.missingFiles.size)
    }

    @Test
    fun recursivelyDiscoversNestedLlmAndDiffusionWithoutDoubleCountingSanaSubLlm() {
        val root = temp.newFolder("v8core_models")

        // root/qwen3/qwen3-0.6b-int4
        val qwen = File(root, "qwen3/qwen3-0.6b-int4").apply { mkdirs() }
        File(qwen, "config.json").writeText("""{"llm_model":"llm.mnn","quant_bit":4,"hidden_size":1024}""")
        File(qwen, "llm.mnn").writeBytes(ByteArray(100))

        // root/gemma/gemma-2b
        val gemma = File(root, "gemma/gemma-2b").apply { mkdirs() }
        File(gemma, "config.json").writeText("""{"precision":"low"}""")
        File(gemma, "model.mnn").writeBytes(ByteArray(200))

        // root/sd/sana_model with internal llm/ subfolder that MUST NOT be listed separately
        val sana = File(root, "sd/sana_model").apply { mkdirs() }
        File(sana, "transformer.mnn").writeBytes(ByteArray(300))
        File(sana, "vae_decoder.mnn").writeBytes(ByteArray(100))
        File(sana, "vae_encoder.mnn").writeBytes(ByteArray(100))
        val sanaInnerLlm = File(sana, "llm").apply { mkdirs() }
        File(sanaInnerLlm, "config.json").writeText("{}")
        File(sanaInnerLlm, "llm.mnn").writeBytes(ByteArray(50))

        // root/sd/sd15_model
        val sd15 = File(root, "sd/sd15_model").apply { mkdirs() }
        File(sd15, "unet.mnn").writeBytes(ByteArray(400))
        File(sd15, "vae_decoder.mnn").writeBytes(ByteArray(100))

        // root/sd/taiyi_demo
        val taiyi = File(root, "sd/taiyi_demo").apply { mkdirs() }
        File(taiyi, "unet.mnn").writeBytes(ByteArray(400))
        File(taiyi, "vae_decoder.mnn").writeBytes(ByteArray(100))

        // Hidden dir & Android/obb must be skipped
        val hidden = File(root, ".hidden/skip_me").apply { mkdirs() }
        File(hidden, "config.json").writeText("{}")
        File(hidden, "llm.mnn").writeBytes(ByteArray(10))

        val obb = File(root, "Android/obb/skip_obb").apply { mkdirs() }
        File(obb, "config.json").writeText("{}")
        File(obb, "llm.mnn").writeBytes(ByteArray(10))

        val discovered = ModelValidator.discoverModels(root, maxDepth = 4)
        assertEquals(5, discovered.size)

        val byName = discovered.associateBy { it.name }
        assertTrue(byName.containsKey("qwen3-0.6b-int4"))
        assertEquals("qwen3", byName["qwen3-0.6b-int4"]!!.relativeGroup)
        assertEquals(ModelKind.LLM, byName["qwen3-0.6b-int4"]!!.kind)
        assertTrue(byName["qwen3-0.6b-int4"]!!.validation.metadataSummary.contains("int4"))

        assertTrue(byName.containsKey("gemma-2b"))
        assertEquals("gemma", byName["gemma-2b"]!!.relativeGroup)

        val sanaModel = byName["sana_model"]!!
        assertEquals(ModelKind.DIFFUSION, sanaModel.kind)
        assertEquals(DiffusionModelTypes.SANA, sanaModel.validation.autoDiffusionType)
        assertTrue(sanaModel.validation.supportsImg2Img)
        assertFalse(byName.containsKey("llm"))

        val sd15Model = byName["sd15_model"]!!
        assertEquals(ModelKind.DIFFUSION, sd15Model.kind)
        assertEquals(DiffusionModelTypes.SD_1_5, sd15Model.validation.autoDiffusionType)
        assertFalse(sd15Model.validation.supportsImg2Img)

        val taiyiModel = byName["taiyi_demo"]!!
        assertEquals(DiffusionModelTypes.TAIYI, taiyiModel.validation.autoDiffusionType)
    }

    @Test
    fun detectsGgufImageAndLlmFilesExcludesMmprojAndPairsIt() {
        val root = temp.newFolder("gguf_root")
        val imgDir = File(root, "imagemodels").apply { mkdirs() }
        val imgGguf = File(imgDir, "dreamshaper-7-lcm-q4_0.gguf")
        imgGguf.writeBytes(ByteArray(6 * 1024 * 1024))

        val llmGguf = File(root, "LFM3-Omni-2B-heretic.i1-Q4_K_M.gguf")
        llmGguf.writeBytes(ByteArray(6 * 1024 * 1024))

        val mmproj = File(root, "mmproj-LFM3-Omni-2B-Q4_K_M.gguf")
        mmproj.writeBytes(ByteArray(6 * 1024 * 1024))

        val tinyGguf = File(root, "tiny-metadata.gguf")
        tinyGguf.writeBytes(ByteArray(1024))

        val discovered = ModelValidator.discoverModels(root, maxDepth = 4)
        assertEquals(2, discovered.size)

        val byName = discovered.associateBy { it.name }
        assertFalse(byName.containsKey("mmproj-LFM3-Omni-2B-Q4_K_M"))

        val imgModel = byName["dreamshaper-7-lcm-q4_0"]!!
        assertEquals(ModelKind.DIFFUSION, imgModel.kind)
        assertEquals("GGUF", imgModel.validation.backendTag)
        assertTrue(imgModel.validation.isValid)

        val llmModel = byName["LFM3-Omni-2B-heretic.i1-Q4_K_M"]!!
        assertEquals(ModelKind.LLM, llmModel.kind)
        assertEquals("GGUF", llmModel.validation.backendTag)
        assertEquals("Q4_K_M", llmModel.validation.quantTag)
        assertEquals(mmproj.absolutePath, llmModel.validation.pairedMmprojPath)
        assertTrue(llmModel.validation.isValid)
    }

    @Test
    fun detectsSafetensorsAndCkptDiffusionCheckpoints() {
        val root = temp.newFolder("sd_ckpts")
        val st = File(root, "dreamshaper-lcm.safetensors")
        st.writeBytes(ByteArray(51 * 1024 * 1024))
        val ckpt = File(root, "v1-5-pruned.ckpt")
        ckpt.writeBytes(ByteArray(51 * 1024 * 1024))
        val tiny = File(root, "lora-tiny.safetensors")
        tiny.writeBytes(ByteArray(10 * 1024 * 1024))
        val taesd = File(root, "taesd_decoder.safetensors")
        taesd.writeBytes(ByteArray(51 * 1024 * 1024))

        val discovered = ModelValidator.discoverModels(root, maxDepth = 4)
        assertEquals(2, discovered.size)

        val byName = discovered.associateBy { it.name }
        assertFalse(byName.containsKey("taesd_decoder"))
        assertEquals(ModelKind.DIFFUSION, byName["dreamshaper-lcm"]!!.kind)
        assertEquals("SAFETENSORS", byName["dreamshaper-lcm"]!!.validation.backendTag)
        assertTrue(byName["dreamshaper-lcm"]!!.validation.isValid)

        assertEquals(ModelKind.DIFFUSION, byName["v1-5-pruned"]!!.kind)
        assertEquals("CKPT", byName["v1-5-pruned"]!!.validation.backendTag)
        assertTrue(byName["v1-5-pruned"]!!.validation.isValid)
    }
}
