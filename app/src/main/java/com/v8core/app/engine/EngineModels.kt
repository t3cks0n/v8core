package com.v8core.app.engine

import java.util.Locale

data class RuntimeConfig(
    val threads: Int = 4,
    val useMmap: Boolean = true,
    val maxNewTokens: Int = 512,
    val temperature: Float = 0.7f,
    val topP: Float = 0.9f,
    val systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
    val diffusionMemoryMode: Int = 0,
    val diffusionSteps: Int = 6,
    val diffusionModelType: Int = 0
) {
    fun toMnnOverrideJson(): String {
        val tempStr = String.format(Locale.US, "%.4f", temperature)
        val topPStr = String.format(Locale.US, "%.4f", topP)
        return buildString {
            append('{')
            append("\"backend_type\":\"cpu\",")
            append("\"thread_num\":").append(threads).append(',')
            append("\"precision\":\"low\",")
            append("\"memory\":\"low\",")
            append("\"use_mmap\":").append(useMmap).append(',')
            append("\"max_new_tokens\":").append(maxNewTokens).append(',')
            append("\"temperature\":").append(tempStr).append(',')
            append("\"topP\":").append(topPStr)
            if (systemPrompt.isNotBlank()) {
                append(",\"system_prompt\":\"").append(escapeJson(systemPrompt)).append('"')
            }
            append('}')
        }
    }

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

        fun helioG36Optimal(systemPrompt: String = DEFAULT_SYSTEM_PROMPT): RuntimeConfig =
            RuntimeConfig(
                threads = 4,
                useMmap = true,
                maxNewTokens = 512,
                temperature = 0.7f,
                topP = 0.9f,
                systemPrompt = systemPrompt,
                diffusionMemoryMode = 0,
                diffusionSteps = 6,
                diffusionModelType = 0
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
