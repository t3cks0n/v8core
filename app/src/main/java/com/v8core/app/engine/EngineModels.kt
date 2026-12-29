package com.v8core.app.engine

import java.util.Locale

data class RuntimeConfig(
    val threads: Int = 4,
    val useMmap: Boolean = true,
    val maxNewTokens: Int = 512,
    val temperature: Float = 0.7f,
    val topP: Float = 0.9f,
    val diffusionMemoryMode: Int = 0,
    val diffusionSteps: Int = 6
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
            append('}')
        }
    }
}

data class GenerationStats(
    val promptTokens: Int = 0,
    val generatedTokens: Int = 0,
    val prefillUs: Long = 0L,
    val decodeUs: Long = 0L,
    val cancelled: Boolean = false
) {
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
