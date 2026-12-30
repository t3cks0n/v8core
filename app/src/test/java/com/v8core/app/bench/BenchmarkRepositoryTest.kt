package com.v8core.app.bench

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BenchmarkRepositoryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun roundTripsSaveLoadDeleteClear() = runBlocking {
        val file = tempFolder.newFile("results.json").apply { delete() }
        val repo = BenchmarkRepository(file)

        val r1 = sampleRecord("id-1", "Qwen3-1.7B", 926f, 18.4f, 4.2f, 1000L)
        val r2 = sampleRecord("id-2", "Gemma-4-E2B", 2781f, 3.5f, 1.9f, 2000L)

        repo.save(r1)
        repo.save(r2)
        val loaded = repo.loadAll()
        assertEquals(2, loaded.size)
        assertEquals("id-2", loaded[0].id)
        assertEquals(1, loaded[0].samples.size)
        assertEquals(18.4f, loaded[1].avgPpTps, 0.01f)

        repo.delete("id-2")
        val afterDelete = repo.loadAll()
        assertEquals(1, afterDelete.size)
        assertEquals("id-1", afterDelete[0].id)

        // Restore deleted run (Undo snackbar flow)
        repo.save(r2)
        val afterRestore = repo.loadAll()
        assertEquals(2, afterRestore.size)
        assertTrue(afterRestore.any { it.id == "id-2" && it.modelName == "Gemma-4-E2B" })

        repo.clearAll()
        assertTrue(repo.loadAll().isEmpty())
    }

    @Test
    fun sortsAndExportsMarkdownTable() {
        val slow = sampleRecord("1", "Slow-4B", 2400f, 5.1f, 1.1f, 3000L)
        val mid = sampleRecord("2", "Mid-2B", 1400f, 12.0f, 2.8f, 1000L)
        val fast = sampleRecord("3", "Fast-1B", 900f, 21.5f, 4.9f, 2000L)
        val all = listOf(slow, mid, fast)

        assertEquals(listOf("3", "2", "1"), BenchmarkRepository.sortRecords(all, BenchmarkSort.FASTEST_TG).map { it.id })
        assertEquals(listOf("3", "2", "1"), BenchmarkRepository.sortRecords(all, BenchmarkSort.FASTEST_PP).map { it.id })
        assertEquals(listOf("1", "3", "2"), BenchmarkRepository.sortRecords(all, BenchmarkSort.RECENT).map { it.id })

        val md = BenchmarkRepository.exportMarkdownTable(listOf(fast, slow))
        assertTrue(md.contains("| Model | Backend | Size | Best Config | PP (t/s) | TG (t/s) | Load | RSS |"))
        assertTrue(md.contains("| Fast-1B | MNN | 900 MB | 4T · dyo8 · 32/16 | 21.50 | 4.90 | 4.2s | 1200 MB |"))
        assertTrue(md.contains("| Slow-4B | MNN | 2400 MB | 4T · dyo8 · 32/16 | 5.10 | 1.10 | 4.2s | 1200 MB |"))
    }

    @Test
    fun promptBuilderScalesDeterministically() {
        val p32 = BenchmarkPromptBuilder.buildPrompt(32)
        val p64 = BenchmarkPromptBuilder.buildPrompt(64)
        val p128 = BenchmarkPromptBuilder.buildPrompt(128)

        assertEquals(p32, BenchmarkPromptBuilder.buildPrompt(32))
        assertTrue(p32.length < p64.length)
        assertTrue(p64.length < p128.length)
        assertTrue(p32.startsWith("Continue listing numbered facts"))
    }

    private fun sampleRecord(
        id: String,
        name: String,
        sizeMb: Float,
        pp: Float,
        tg: Float,
        ts: Long
    ) = BenchmarkRecord(
        id = id,
        modelName = name,
        modelPath = "/storage/emulated/0/LLM/$name",
        modelSizeMb = sizeMb,
        timestampMs = ts,
        ppTarget = 32,
        tgTarget = 16,
        threads = 4,
        dynamicOption = 8,
        pinBigCores = true,
        loadMs = 4200L,
        avgPpTps = pp,
        avgTgTps = tg,
        avgTtftMs = 1500L,
        peakRssMb = 1200,
        peakVszMb = 1400,
        samples = listOf(
            BenchmarkRunSample(1, 32, 16, pp, tg, 1500L, 4800L, 1200, 1400)
        )
    )
}
