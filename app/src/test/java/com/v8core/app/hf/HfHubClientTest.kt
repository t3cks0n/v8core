package com.v8core.app.hf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HfHubClientTest {
    @Test
    fun parsesRepoSummariesWithGatedAndDiffusionHints() {
        val json = """
            [
              {"id":"taobao-mnn/Qwen3-0.6B-MNN","downloads":1234,"likes":56,"pipeline_tag":"text-generation","lastModified":"2026-12-01T10:00:00Z","gated":false},
              {"id":"taobao-mnn/Sana-Sprint-MNN","downloads":500,"likes":20,"pipeline_tag":"text-to-image","lastModified":"2026-11-20T00:00:00Z","gated":"manual"},
              {"modelId":"org/gated-llm-mnn","downloads":10,"likes":1,"gated":true}
            ]
        """.trimIndent()
        val list = HfHubClient.parseRepoSummaries(json)
        assertEquals(3, list.size)

        assertEquals("taobao-mnn", list[0].author)
        assertEquals("Qwen3-0.6B-MNN", list[0].name)
        assertFalse(list[0].isGated)
        assertFalse(list[0].isDiffusionHint)
        assertEquals("2026-12-01", list[0].lastModified)

        assertTrue(list[1].isGated)
        assertTrue(list[1].isDiffusionHint)

        assertTrue(list[2].isGated)
        assertEquals("gated-llm-mnn", list[2].name)
    }

    @Test
    fun parsesTreePagesDedupSkipsAndPrefersLfsSize() {
        val llmPage = """
            [
              {"type":"file","path":".gitattributes","size":100},
              {"type":"file","path":"README.md","size":200},
              {"type":"file","path":"config.json","size":512},
              {"type":"file","path":"llm.mnn","size":1024},
              {"type":"file","path":"llm.mnn.weight","size":128,"lfs":{"size":999999}}
            ]
        """.trimIndent()
        val llmEntries = HfHubClient.parseTreePage(llmPage)
        val llmTree = HfHubClient.buildRepoTree("taobao-mnn/qwen", llmEntries + llmEntries)
        assertEquals(3, llmTree.files.size)
        assertTrue(llmTree.isMnnLlm)
        assertFalse(llmTree.isMnnDiffusion)
        assertFalse(llmTree.isGgufOnly)
        assertEquals(512L + 1024L + 999999L, llmTree.totalBytes)

        val diffTree = HfHubClient.buildRepoTree(
            "taobao-mnn/sd",
            listOf(HfFileEntry("unet.mnn", 10), HfFileEntry("vae_decoder.mnn", 20))
        )
        assertTrue(diffTree.isMnnDiffusion)
        assertFalse(diffTree.isMnnLlm)

        val ggufTree = HfHubClient.buildRepoTree(
            "user/model",
            listOf(HfFileEntry("model.gguf", 5000))
        )
        assertTrue(ggufTree.isGgufOnly)
        assertFalse(ggufTree.isMnnLlm)
        assertFalse(ggufTree.isMnnDiffusion)
    }

    @Test
    fun parsesNextLinkAndEncodesPaths() {
        val link = """<https://huggingface.co/api/models/a/b/tree/main?cursor=abc>; rel="next", <https://huggingface.co/api/models/a/b>; rel="last""""
        assertEquals("https://huggingface.co/api/models/a/b/tree/main?cursor=abc", HfHubClient.parseNextLink(link))
        assertNull(HfHubClient.parseNextLink("""<https://huggingface.co/x>; rel="prev""""))
        assertNull(HfHubClient.parseNextLink(null))

        assertEquals("dir/my%20file.mnn", HfHubClient.encodeRepoPath("dir/my file.mnn"))
    }
}
