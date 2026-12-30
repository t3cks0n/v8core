package com.v8core.app

import com.v8core.app.bench.BenchmarkRecord
import com.v8core.app.bench.BenchmarkRepository
import com.v8core.app.bench.BenchmarkSort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BenchmarkRepositoryTest {
    private fun rec(
        id: String,
        model: String,
        path: String,
        backend: String = BenchmarkRecord.inferBackend(model, path),
        pp: Float,
        tg: Float,
        ts: Long,
        threads: Int = 4,
        tb: Int = threads,
        kv: String = "f16",
        fa: Boolean = false
    ) = BenchmarkRecord(
        id = id,
        modelName = model,
        modelPath = path,
        modelSizeMb = 1000f,
        timestampMs = ts,
        ppTarget = 32,
        tgTarget = 16,
        threads = threads,
        dynamicOption = 8,
        pinBigCores = true,
        loadMs = 15000L,
        avgPpTps = pp,
        avgTgTps = tg,
        avgTtftMs = 4000L,
        peakRssMb = 1200,
        peakVszMb = 2100,
        samples = emptyList(),
        backend = backend,
        kvCacheQuant = kv,
        flashAttention = fa,
        prefillThreads = tb
    )

    @Test
    fun groupsByModelRanksAndFormatsConfigTagWithoutDyoForGguf() {
        val r1 = rec("1", "LFM3-Omni-2B", "/m/LFM3.gguf", pp = 3.2f, tg = 2.5f, ts = 100L, kv = "f16", fa = false)
        val r2 = rec("2", "LFM3-Omni-2B", "/m/LFM3.gguf", pp = 5.1f, tg = 3.4f, ts = 200L, threads = 4, tb = 6, kv = "q8_0", fa = true)
        val r3 = rec("3", "DAN-Qwen3-1.7B-MNN", "/m/qwen/config.json", pp = 4.9f, tg = 5.2f, ts = 150L)

        assertTrue(r1.isGguf)
        assertFalse(r2.configTag.contains("dyo"))
        assertTrue(r2.configTag.contains("Q8_0"))
        assertTrue(r2.configTag.contains("FA"))
        assertTrue(r2.configTag.contains("4T/6tb"))
        assertTrue(r3.configTag.contains("dyo8"))

        val byTg = BenchmarkRepository.groupBenchmarkRecords(listOf(r1, r2, r3), BenchmarkSort.FASTEST_TG)
        assertEquals(2, byTg.size)
        assertEquals("DAN-Qwen3-1.7B-MNN", byTg[0].modelName)
        assertEquals("LFM3-Omni-2B", byTg[1].modelName)
        assertEquals(2, byTg[1].runs.size)
        assertEquals("2", byTg[1].bestTgRun.id)
        assertEquals("2", byTg[1].bestPpRun.id)

        val byPp = BenchmarkRepository.groupBenchmarkRecords(listOf(r1, r2, r3), BenchmarkSort.FASTEST_PP)
        assertEquals("LFM3-Omni-2B", byPp[0].modelName)

        val byRecent = BenchmarkRepository.groupBenchmarkRecords(listOf(r1, r2, r3), BenchmarkSort.RECENT)
        assertEquals("LFM3-Omni-2B", byRecent[0].modelName)
    }
}
