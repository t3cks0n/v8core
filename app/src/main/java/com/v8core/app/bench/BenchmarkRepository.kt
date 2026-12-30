package com.v8core.app.bench

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

class BenchmarkRepository(private val resultsFile: File) {
    constructor(context: Context) : this(File(File(context.filesDir, "benchmarks"), "results.json"))

    private val fileLock = Any()

    suspend fun loadAll(): List<BenchmarkRecord> = withContext(Dispatchers.IO) {
        synchronized(fileLock) { loadAllSync() }
    }

    suspend fun save(record: BenchmarkRecord): List<BenchmarkRecord> = withContext(Dispatchers.IO) {
        synchronized(fileLock) {
            val updated = listOf(record) + loadAllSync().filterNot { it.id == record.id }
            writeAllSync(updated)
            updated
        }
    }

    suspend fun delete(id: String): List<BenchmarkRecord> = withContext(Dispatchers.IO) {
        synchronized(fileLock) {
            val updated = loadAllSync().filterNot { it.id == id }
            writeAllSync(updated)
            updated
        }
    }

    suspend fun clearAll(): List<BenchmarkRecord> = withContext(Dispatchers.IO) {
        synchronized(fileLock) {
            writeAllSync(emptyList())
            emptyList()
        }
    }

    private fun loadAllSync(): List<BenchmarkRecord> {
        if (!resultsFile.exists()) return emptyList()
        return try {
            val text = resultsFile.readText(Charsets.UTF_8)
            if (text.isBlank()) return emptyList()
            val arr = JSONArray(text)
            val list = ArrayList<BenchmarkRecord>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                list.add(parseRecord(obj))
            }
            list
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun writeAllSync(records: List<BenchmarkRecord>) {
        resultsFile.parentFile?.mkdirs()
        val arr = JSONArray()
        for (r in records) {
            arr.put(serializeRecord(r))
        }
        val tmp = File(resultsFile.parentFile, "${resultsFile.name}.tmp")
        tmp.writeText(arr.toString(2), Charsets.UTF_8)
        if (!tmp.renameTo(resultsFile)) {
            resultsFile.writeText(arr.toString(2), Charsets.UTF_8)
            tmp.delete()
        }
    }

    private fun serializeRecord(r: BenchmarkRecord): JSONObject {
        val samplesArr = JSONArray()
        for (s in r.samples) {
            samplesArr.put(
                JSONObject()
                    .put("runIndex", s.runIndex)
                    .put("promptTokens", s.promptTokens)
                    .put("genTokens", s.genTokens)
                    .put("ppTps", s.ppTps.toDouble())
                    .put("tgTps", s.tgTps.toDouble())
                    .put("ttftMs", s.ttftMs)
                    .put("totalMs", s.totalMs)
                    .put("peakRssMb", s.peakRssMb)
                    .put("peakVszMb", s.peakVszMb)
            )
        }
        return JSONObject()
            .put("id", r.id)
            .put("modelName", r.modelName)
            .put("modelPath", r.modelPath)
            .put("modelSizeMb", r.modelSizeMb.toDouble())
            .put("timestampMs", r.timestampMs)
            .put("ppTarget", r.ppTarget)
            .put("tgTarget", r.tgTarget)
            .put("threads", r.threads)
            .put("dynamicOption", r.dynamicOption)
            .put("pinBigCores", r.pinBigCores)
            .put("loadMs", r.loadMs)
            .put("avgPpTps", r.avgPpTps.toDouble())
            .put("avgTgTps", r.avgTgTps.toDouble())
            .put("avgTtftMs", r.avgTtftMs)
            .put("peakRssMb", r.peakRssMb)
            .put("peakVszMb", r.peakVszMb)
            .put("backend", r.backend)
            .put("kvCacheQuant", r.kvCacheQuant)
            .put("flashAttention", r.flashAttention)
            .put("prefillThreads", r.prefillThreads)
            .put("samples", samplesArr)
    }

    private fun parseRecord(obj: JSONObject): BenchmarkRecord {
        val samplesArr = obj.optJSONArray("samples")
        val samples = mutableListOf<BenchmarkRunSample>()
        if (samplesArr != null) {
            for (i in 0 until samplesArr.length()) {
                val s = samplesArr.optJSONObject(i) ?: continue
                samples.add(
                    BenchmarkRunSample(
                        runIndex = s.optInt("runIndex", i + 1),
                        promptTokens = s.optInt("promptTokens", 0),
                        genTokens = s.optInt("genTokens", 0),
                        ppTps = s.optDouble("ppTps", 0.0).toFloat(),
                        tgTps = s.optDouble("tgTps", 0.0).toFloat(),
                        ttftMs = s.optLong("ttftMs", 0L),
                        totalMs = s.optLong("totalMs", 0L),
                        peakRssMb = s.optInt("peakRssMb", 0),
                        peakVszMb = s.optInt("peakVszMb", 0)
                    )
                )
            }
        }
        val modelName = obj.optString("modelName")
        val modelPath = obj.optString("modelPath")
        val threads = obj.optInt("threads", 4)
        val backend = obj.optString("backend", "").takeIf { it.isNotBlank() }
            ?: BenchmarkRecord.inferBackend(modelName, modelPath)
        return BenchmarkRecord(
            id = obj.optString("id"),
            modelName = modelName,
            modelPath = modelPath,
            modelSizeMb = obj.optDouble("modelSizeMb", 0.0).toFloat(),
            timestampMs = obj.optLong("timestampMs", 0L),
            ppTarget = obj.optInt("ppTarget", 32),
            tgTarget = obj.optInt("tgTarget", 16),
            threads = threads,
            dynamicOption = obj.optInt("dynamicOption", 8),
            pinBigCores = obj.optBoolean("pinBigCores", true),
            loadMs = obj.optLong("loadMs", 0L),
            avgPpTps = obj.optDouble("avgPpTps", 0.0).toFloat(),
            avgTgTps = obj.optDouble("avgTgTps", 0.0).toFloat(),
            avgTtftMs = obj.optLong("avgTtftMs", 0L),
            peakRssMb = obj.optInt("peakRssMb", 0),
            peakVszMb = obj.optInt("peakVszMb", 0),
            samples = samples,
            backend = backend,
            kvCacheQuant = obj.optString("kvCacheQuant", "f16"),
            flashAttention = obj.optBoolean("flashAttention", false),
            prefillThreads = obj.optInt("prefillThreads", threads)
        )
    }

    companion object {
        fun sortRecords(records: List<BenchmarkRecord>, sort: BenchmarkSort): List<BenchmarkRecord> =
            when (sort) {
                BenchmarkSort.FASTEST_TG -> records.sortedByDescending { it.avgTgTps }
                BenchmarkSort.FASTEST_PP -> records.sortedByDescending { it.avgPpTps }
                BenchmarkSort.RECENT -> records.sortedByDescending { it.timestampMs }
            }

        fun groupBenchmarkRecords(
            records: List<BenchmarkRecord>,
            sort: BenchmarkSort
        ): List<BenchmarkModelGroup> {
            if (records.isEmpty()) return emptyList()
            val groups = records
                .groupBy { it.modelName.trim().lowercase(Locale.US).ifBlank { it.modelPath.lowercase(Locale.US) } }
                .values
                .map { bucket ->
                    val sortedRuns = sortRecords(bucket, sort)
                    val bestTg = bucket.maxByOrNull { it.avgTgTps } ?: bucket.first()
                    val bestPp = bucket.maxByOrNull { it.avgPpTps } ?: bucket.first()
                    val latest = bucket.maxByOrNull { it.timestampMs } ?: bucket.first()
                    val bestLoad = bucket.filter { it.loadMs > 0L }.minOfOrNull { it.loadMs } ?: latest.loadMs
                    val minRss = bucket.filter { it.peakRssMb > 0 }.minOfOrNull { it.peakRssMb } ?: latest.peakRssMb
                    val backend = if (bucket.any { it.isGguf }) "GGUF" else "MNN"
                    BenchmarkModelGroup(
                        modelName = latest.modelName,
                        backend = backend,
                        modelSizeMb = latest.modelSizeMb,
                        runs = sortedRuns,
                        bestTgRun = bestTg,
                        bestPpRun = bestPp,
                        latestRun = latest,
                        bestLoadMs = bestLoad,
                        minRssMb = minRss
                    )
                }
            return when (sort) {
                BenchmarkSort.FASTEST_TG -> groups.sortedByDescending { it.bestTgRun.avgTgTps }
                BenchmarkSort.FASTEST_PP -> groups.sortedByDescending { it.bestPpRun.avgPpTps }
                BenchmarkSort.RECENT -> groups.sortedByDescending { it.latestRun.timestampMs }
            }
        }

        fun exportMarkdownTable(records: List<BenchmarkRecord>): String {
            val sb = StringBuilder()
            sb.append("| Model | Backend | Size | Best Config | PP (t/s) | TG (t/s) | Load | RSS |\n")
            sb.append("| :--- | :--- | ---: | :--- | ---: | ---: | ---: | ---: |\n")
            for (g in groupBenchmarkRecords(records, BenchmarkSort.FASTEST_TG)) {
                val r = g.bestTgRun
                val sizeStr = String.format(Locale.US, "%.0f MB", g.modelSizeMb)
                val ppStr = String.format(Locale.US, "%.2f", r.avgPpTps)
                val tgStr = String.format(Locale.US, "%.2f", r.avgTgTps)
                val loadStr = String.format(Locale.US, "%.1fs", r.loadMs / 1000f)
                val rssStr = "${r.peakRssMb} MB"
                sb.append("| ${g.modelName} | ${g.backend} | $sizeStr | ${r.configTag} | $ppStr | $tgStr | $loadStr | $rssStr |\n")
            }
            return sb.toString().trimEnd()
        }
    }
}
