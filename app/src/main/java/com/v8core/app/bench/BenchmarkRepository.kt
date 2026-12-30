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
        return BenchmarkRecord(
            id = obj.optString("id"),
            modelName = obj.optString("modelName"),
            modelPath = obj.optString("modelPath"),
            modelSizeMb = obj.optDouble("modelSizeMb", 0.0).toFloat(),
            timestampMs = obj.optLong("timestampMs", 0L),
            ppTarget = obj.optInt("ppTarget", 32),
            tgTarget = obj.optInt("tgTarget", 16),
            threads = obj.optInt("threads", 4),
            dynamicOption = obj.optInt("dynamicOption", 8),
            pinBigCores = obj.optBoolean("pinBigCores", true),
            loadMs = obj.optLong("loadMs", 0L),
            avgPpTps = obj.optDouble("avgPpTps", 0.0).toFloat(),
            avgTgTps = obj.optDouble("avgTgTps", 0.0).toFloat(),
            avgTtftMs = obj.optLong("avgTtftMs", 0L),
            peakRssMb = obj.optInt("peakRssMb", 0),
            peakVszMb = obj.optInt("peakVszMb", 0),
            samples = samples
        )
    }

    companion object {
        fun sortRecords(records: List<BenchmarkRecord>, sort: BenchmarkSort): List<BenchmarkRecord> =
            when (sort) {
                BenchmarkSort.FASTEST_TG -> records.sortedByDescending { it.avgTgTps }
                BenchmarkSort.FASTEST_PP -> records.sortedByDescending { it.avgPpTps }
                BenchmarkSort.RECENT -> records.sortedByDescending { it.timestampMs }
            }

        fun exportMarkdownTable(records: List<BenchmarkRecord>): String {
            val sb = StringBuilder()
            sb.append("| Model | Size | Config | PP (t/s) | TG (t/s) | Load | Peak RSS |\n")
            sb.append("| :--- | ---: | :--- | ---: | ---: | ---: | ---: |\n")
            for (r in records) {
                val sizeStr = String.format(Locale.US, "%.0f MB", r.modelSizeMb)
                val cfgStr = "${r.threads}T dyo${r.dynamicOption} ${if (r.pinBigCores) "A53" else "any"} ${r.ppTarget}/${r.tgTarget}"
                val ppStr = String.format(Locale.US, "%.2f", r.avgPpTps)
                val tgStr = String.format(Locale.US, "%.2f", r.avgTgTps)
                val loadStr = String.format(Locale.US, "%.1fs", r.loadMs / 1000f)
                val rssStr = "${r.peakRssMb} MB"
                sb.append("| ${r.modelName} | $sizeStr | $cfgStr | $ppStr | $tgStr | $loadStr | $rssStr |\n")
            }
            return sb.toString().trimEnd()
        }
    }
}
