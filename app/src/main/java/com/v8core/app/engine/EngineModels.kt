package com.v8core.app.engine

import java.util.Locale

enum class MmapMode(val label: String) {
    AUTO("Auto"),
    OFF("OFF"),
    ON("ON")
}

enum class KvCacheQuant(val label: String, val cliArg: String) {
    F16("FP16", "f16"),
    Q8_0("Q8_0", "q8_0"),
    Q4_0("Q4_0", "q4_0");

    companion object {
        fun fromCliArg(raw: String?): KvCacheQuant = when (raw?.trim()?.lowercase(Locale.US)) {
            "f16", "fp16" -> F16
            "q4_0", "q4" -> Q4_0
            else -> Q8_0
        }
    }
}

enum class SdPreviewMode(val label: String, val cliArg: String) {
    OFF("Off", "none"),
    PROJ("Proj", "proj"),
    TAE("TAE", "tae");

    companion object {
        fun fromCliArg(raw: String?): SdPreviewMode = when (raw?.trim()?.lowercase(Locale.US)) {
            "off", "none" -> OFF
            "tae", "taesd" -> TAE
            else -> PROJ
        }
    }
}

object MemoryMode {
    const val LOW_RAM = 0
    const val BALANCED = 2
    const val FAST = 1

    fun label(mode: Int): String = when (mode) {
        LOW_RAM -> "Low RAM"
        BALANCED -> "Balanced"
        FAST -> "Fast"
        else -> "Low RAM"
    }
}

object DiffusionSampler {
    const val LCM = 0
    const val EULER = 1
    const val EULER_A = 2
    const val DPM_PP_2M = 3
    const val HEUN = 4
    const val DPM2 = 5

    val all: List<Pair<Int, String>> = listOf(
        LCM to "LCM",
        EULER to "Euler",
        EULER_A to "Euler a",
        DPM_PP_2M to "DPM++ 2M",
        HEUN to "Heun",
        DPM2 to "DPM2"
    )

    fun label(id: Int): String = when (id) {
        LCM -> "LCM"
        EULER -> "Euler"
        EULER_A -> "Euler a"
        DPM_PP_2M -> "DPM++ 2M"
        HEUN -> "Heun"
        DPM2 -> "DPM2"
        else -> "LCM"
    }

    fun cliName(id: Int): String = when (id) {
        LCM -> "lcm"
        EULER -> "euler"
        EULER_A -> "euler_a"
        DPM_PP_2M -> "dpm++2m"
        HEUN -> "heun"
        DPM2 -> "dpm2"
        else -> "lcm"
    }

    fun fromName(raw: String?): Int = when (raw?.trim()?.lowercase(Locale.US)) {
        "euler" -> EULER
        "euler_a", "euler-a", "eulera" -> EULER_A
        "dpm++2m", "dpmpp2m", "dpm2m" -> DPM_PP_2M
        "heun" -> HEUN
        "dpm2" -> DPM2
        else -> LCM
    }
}

object DiffusionModelTypes {
    const val SD_1_5 = 0
    const val TAIYI = 1
    const val SANA = 2

    fun label(type: Int): String = when (type) {
        SD_1_5 -> "SD 1.5"
        TAIYI -> "Taiyi"
        SANA -> "SANA"
        else -> "SD 1.5"
    }
}

enum class StopReason(val label: String) {
    EOS("EOS"),
    MAX_TOKENS("MAX"),
    USER_CANCEL("STOPPED"),
    ERROR("ERROR");

    companion object {
        fun fromCode(code: Int): StopReason = when (code) {
            0 -> EOS
            1 -> MAX_TOKENS
            2 -> USER_CANCEL
            else -> ERROR
        }
    }
}

data class DiffusionRunRequest(
    val prompt: String,
    val mode: String = "text2img",
    val inputImagePath: String = "",
    val outputPath: String,
    val width: Int = 512,
    val height: Int = 512,
    val steps: Int = 4,
    val seed: Int = -1,
    val useCfg: Boolean = false,
    val cfgScale: Float = 1.5f,
    val clipSkip: Int = 1,
    val negativePrompt: String = "",
    val batchCount: Int = 1,
    val outputFormat: String = "PNG",
    val samplerId: Int = DiffusionSampler.LCM,
    val taesdPath: String? = null,
    val previewMode: SdPreviewMode = SdPreviewMode.PROJ,
    val previewPath: String? = null,
    val incognito: Boolean = false
)

data class RuntimeConfig(
    val threads: Int = 4,
    val powerMode: String = "high",
    val mmapMode: MmapMode = MmapMode.AUTO,
    val dynamicOption: Int = 8,
    val pinBigCores: Boolean = true,
    val maxNewTokens: Int = 512,
    val temperature: Float = 0.7f,
    val topP: Float = 0.9f,
    val systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
    val enableThinking: Boolean = false,
    val verboseTelemetry: Boolean = true,
    val immersiveFullscreen: Boolean = false,
    val debugServerEnabled: Boolean = true,
    val diffusionMemoryMode: Int = MemoryMode.LOW_RAM,
    val diffusionSteps: Int = 4,
    val diffusionSampler: Int = DiffusionSampler.LCM,
    val diffusionModelType: Int = DiffusionModelTypes.SD_1_5,
    val sdUseTaesd: Boolean = true,
    val sdPreviewMode: SdPreviewMode = SdPreviewMode.PROJ,
    val incognitoBlockScreenshots: Boolean = false,
    val kvCacheQuant: KvCacheQuant = KvCacheQuant.Q8_0,
    val flashAttention: Boolean = true,
    val kvPrefixReuse: Boolean = true,
    val contextSize: Int = 2048,
    val prefillThreads: Int = 4
) {
    fun resolveUseMmap(modelSizeMb: Float): Boolean = when (mmapMode) {
        MmapMode.AUTO -> modelSizeMb >= AUTO_MMAP_THRESHOLD_MB
        MmapMode.OFF -> false
        MmapMode.ON -> true
    }

    fun toMnnOverrideJson(
        modelSizeMb: Float = 0f,
        tmpPath: String = "",
        supportsThinking: Boolean = true,
        allowReuseKv: Boolean = true,
        allowKvCacheMmap: Boolean = true,
        useCachedMmap: Boolean = false
    ): String {
        val tempStr = String.format(Locale.US, "%.4f", temperature)
        val topPStr = String.format(Locale.US, "%.4f", topP)
        val safePower = if (powerMode == "normal" || powerMode == "low") powerMode else "high"
        val useMmap = resolveUseMmap(modelSizeMb)
        return buildString {
            append('{')
            append("\"backend_type\":\"cpu\",")
            append("\"thread_num\":").append(threads).append(',')
            append("\"power\":\"").append(safePower).append("\",")
            append("\"precision\":\"low\",")
            append("\"memory\":\"low\",")
            append("\"use_mmap\":").append(useMmap).append(',')
            if (useMmap) {
                // 32-bit armeabi-v7a VA space lacks contiguous 1 GB holes (MNN default mmap_size=1024).
                append("\"mmap_size\":64,")
                append("\"use_cached_mmap\":").append(useCachedMmap).append(',')
                if (tmpPath.isNotBlank()) {
                    if (allowKvCacheMmap) {
                        append("\"kvcache_mmap\":true,")
                    }
                    append("\"tmp_path\":\"").append(escapeJson(tmpPath)).append("\",")
                }
            }
            append("\"reuse_kv\":").append(allowReuseKv).append(',')
            append("\"max_new_tokens\":").append(maxNewTokens).append(',')
            append("\"temperature\":").append(tempStr).append(',')
            append("\"topP\":").append(topPStr)
            if (supportsThinking) {
                append(",\"jinja\":{\"context\":{\"enable_thinking\":").append(enableThinking).append("}}")
            }
            if (systemPrompt.isNotBlank()) {
                append(",\"system_prompt\":\"").append(escapeJson(systemPrompt)).append('"')
            }
            append('}')
        }
    }

    fun toThinkingOverrideJson(): String =
        "{\"jinja\":{\"context\":{\"enable_thinking\":$enableThinking}}}"

    private fun escapeJson(value: String): String = buildString(value.length + 8) {
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }

    companion object {
        const val DEFAULT_SYSTEM_PROMPT = "You are a helpful, concise assistant."
        const val AUTO_MMAP_THRESHOLD_MB = 1400f

        fun helioG36Optimal(
            systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
            immersiveFullscreen: Boolean = false
        ): RuntimeConfig =
            RuntimeConfig(
                threads = 4,
                powerMode = "high",
                mmapMode = MmapMode.AUTO,
                dynamicOption = 8,
                pinBigCores = true,
                maxNewTokens = 512,
                temperature = 0.7f,
                topP = 0.9f,
                systemPrompt = systemPrompt,
                enableThinking = false,
                verboseTelemetry = true,
                immersiveFullscreen = immersiveFullscreen,
                debugServerEnabled = true,
                diffusionMemoryMode = MemoryMode.LOW_RAM,
                diffusionSteps = 4,
                diffusionSampler = DiffusionSampler.LCM,
                diffusionModelType = DiffusionModelTypes.SD_1_5
            )
    }
}

data class GenerationStats(
    val promptTokens: Int = 0,
    val generatedTokens: Int = 0,
    val prefillUs: Long = 0L,
    val decodeUs: Long = 0L,
    val sampleUs: Long = 0L,
    val cancelled: Boolean = false,
    val stopReason: StopReason = if (cancelled) StopReason.USER_CANCEL else StopReason.EOS,
    val rssMb: Int = 0,
    val firstTokenSummary: String = ""
) {
    val prefillMs: Long
        get() = prefillUs / 1_000L

    val decodeMs: Long
        get() = decodeUs / 1_000L

    val ttftMs: Long
        get() = prefillMs

    val totalMs: Long
        get() = (prefillUs + decodeUs) / 1_000L

    val prefillTokensPerSecond: Float
        get() = if (prefillUs > 0L) promptTokens * 1_000_000f / prefillUs else 0f

    val decodeTokensPerSecond: Float
        get() = if (decodeUs > 0L) generatedTokens * 1_000_000f / decodeUs else 0f
}

data class EngineLoadState(
    val modelName: String,
    val backend: String,
    val phase: String,
    val elapsedMs: Long = 0L,
    val workerPid: Int? = null,
    val liveRssMb: Int = 0,
    val liveVszMb: Int = 0,
    val expectedSizeMb: Float = 0f,
    val configSummary: String = "",
    val latestLogLine: String = ""
)

enum class EngineMode {
    IDLE,
    LLM,
    DIFFUSION
}

sealed interface LlmEvent {
    data class ThinkingDelta(val text: String) : LlmEvent
    data class AnswerDelta(val text: String) : LlmEvent
    data class ContentReplaced(
        val thinking: String,
        val answer: String,
        val isThinkingActive: Boolean
    ) : LlmEvent
    data class Progress(
        val phase: String,
        val generatedTokens: Int,
        val promptChars: Int,
        val ttftMs: Long,
        val elapsedMs: Long,
        val decodeTokPerSec: Float,
        val etaSec: Int,
        val rssMb: Int
    ) : LlmEvent
    data class Completed(val stats: GenerationStats) : LlmEvent
    data class Failed(val message: String) : LlmEvent
}
