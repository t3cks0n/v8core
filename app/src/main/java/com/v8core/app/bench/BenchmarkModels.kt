package com.v8core.app.bench

enum class BenchmarkPreset(
    val label: String,
    val shortLabel: String,
    val ppTarget: Int,
    val tgTarget: Int
) {
    QUICK("Quick", "Quick (32/16)", ppTarget = 32, tgTarget = 16),
    STANDARD("Standard", "Std (64/32)", ppTarget = 64, tgTarget = 32),
    HEAVY("Heavy", "Heavy (128/64)", ppTarget = 128, tgTarget = 64)
}

data class BenchmarkConfig(
    val preset: BenchmarkPreset = BenchmarkPreset.QUICK,
    val ppTarget: Int = BenchmarkPreset.QUICK.ppTarget,
    val tgTarget: Int = BenchmarkPreset.QUICK.tgTarget,
    val repeats: Int = 2,
    val threads: Int = 4,
    val dynamicOption: Int = 8,
    val pinBigCores: Boolean = true,
    val kvReuse: Boolean = false
)

data class BenchmarkRunSample(
    val runIndex: Int,
    val promptTokens: Int,
    val genTokens: Int,
    val ppTps: Float,
    val tgTps: Float,
    val ttftMs: Long,
    val totalMs: Long,
    val peakRssMb: Int,
    val peakVszMb: Int
)

data class BenchmarkRecord(
    val id: String,
    val modelName: String,
    val modelPath: String,
    val modelSizeMb: Float,
    val timestampMs: Long,
    val ppTarget: Int,
    val tgTarget: Int,
    val threads: Int,
    val dynamicOption: Int,
    val pinBigCores: Boolean,
    val loadMs: Long,
    val avgPpTps: Float,
    val avgTgTps: Float,
    val avgTtftMs: Long,
    val peakRssMb: Int,
    val peakVszMb: Int,
    val samples: List<BenchmarkRunSample>
) {
    val configTag: String
        get() = "${threads}T · dyo$dynamicOption · $ppTarget/$tgTarget"
}

enum class BenchmarkPhase(val label: String) {
    IDLE("IDLE"),
    UNLOADING("UNLOADING"),
    LOADING("LOADING"),
    RUNNING_PREFILL("PREFILL"),
    RUNNING_DECODE("DECODE"),
    DONE("DONE"),
    ERROR("ERROR"),
    CANCELLED("CANCELLED")
}

data class BenchmarkProgress(
    val modelName: String = "",
    val phase: BenchmarkPhase = BenchmarkPhase.IDLE,
    val currentRepeat: Int = 0,
    val totalRepeats: Int = 0,
    val currentModelIdx: Int = 0,
    val totalModels: Int = 0,
    val loadMs: Long = 0L,
    val livePpTps: Float = 0f,
    val liveTgTps: Float = 0f,
    val liveRssMb: Int = 0,
    val liveVszMb: Int = 0,
    val genTokensSoFar: Int = 0,
    val targetTgTokens: Int = 0,
    val statusLine: String = ""
) {
    val isActive: Boolean
        get() = phase == BenchmarkPhase.UNLOADING ||
            phase == BenchmarkPhase.LOADING ||
            phase == BenchmarkPhase.RUNNING_PREFILL ||
            phase == BenchmarkPhase.RUNNING_DECODE
}

enum class BenchmarkSort(val label: String) {
    FASTEST_TG("TG"),
    FASTEST_PP("PP"),
    RECENT("Recent")
}
