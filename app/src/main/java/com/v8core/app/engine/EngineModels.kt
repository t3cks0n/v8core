package com.v8core.app.engine

import java.util.Locale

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

data class DiffusionRunRequest(
    val prompt: String,
    val mode: String = "text2img",
    val inputImagePath: String = "",
    val outputPath: String,
    val width: Int = 512,
    val height: Int = 512,
    val steps: Int = 6,
    val seed: Int = -1,
    val useCfg: Boolean = false,
    val cfgScale: Float = 4.5f,
    val batchCount: Int = 1,
    val outputFormat: String = "PNG"
)

data class RuntimeConfig(
    val threads: Int = 4,
    val powerMode: String = "high",
    val useMmap: Boolean = false,
    val maxNewTokens: Int = 512,
    val temperature: Float = 0.7f,
    val topP: Float = 0.9f,
    val systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
    val enableThinking: Boolean = false,
    val immersiveFullscreen: Boolean = false,
    val diffusionMemoryMode: Int = MemoryMode.LOW_RAM,
    val diffusionSteps: Int = 6,
    val diffusionModelType: Int = DiffusionModelTypes.SD_1_5
) {
    fun toMnnOverrideJson(): String {
        val tempStr = String.format(Locale.US, "%.4f", temperature)
        val topPStr = String.format(Locale.US, "%.4f", topP)
        val safePower = if (powerMode == "normal" || powerMode == "low") powerMode else "high"
        return buildString {
            append('{')
            append("\"backend_type\":\"cpu\",")
            append("\"thread_num\":").append(threads).append(',')
            append("\"power\":\"").append(safePower).append("\",")
            append("\"precision\":\"low\",")
            append("\"memory\":\"low\",")
            append("\"use_mmap\":").append(useMmap).append(',')
            append("\"reuse_kv\":true,")
            append("\"max_new_tokens\":").append(maxNewTokens).append(',')
            append("\"temperature\":").append(tempStr).append(',')
            append("\"topP\":").append(topPStr).append(',')
            append("\"jinja\":{\"context\":{\"enable_thinking\":").append(enableThinking).append("}}")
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

        fun helioG36Optimal(
            systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
            immersiveFullscreen: Boolean = false
        ): RuntimeConfig =
            RuntimeConfig(
                threads = 4,
                powerMode = "high",
                useMmap = false,
                maxNewTokens = 512,
                temperature = 0.7f,
                topP = 0.9f,
                systemPrompt = systemPrompt,
                enableThinking = false,
                immersiveFullscreen = immersiveFullscreen,
                diffusionMemoryMode = MemoryMode.LOW_RAM,
                diffusionSteps = 6,
                diffusionModelType = DiffusionModelTypes.SD_1_5
            )
    }
}

data class GenerationStats(
    val promptTokens: Int = 0,
    val generatedTokens: Int = 0,
    val prefillUs: Long = 0L,
    val decodeUs: Long = 0L,
    val cancelled: Boolean = false
) {
    val prefillMs: Long
        get() = prefillUs / 1_000L

    val decodeTokensPerSecond: Float
        get() = if (decodeUs > 0L) generatedTokens * 1_000_000f / decodeUs else 0f
}

enum class EngineMode {
    IDLE,
    LLM,
    DIFFUSION
}

sealed interface LlmEvent {
    data class ThinkingDelta(val text: String) : LlmEvent
    data class AnswerDelta(val text: String) : LlmEvent
    data class Completed(val stats: GenerationStats) : LlmEvent
    data class Failed(val message: String) : LlmEvent
}
