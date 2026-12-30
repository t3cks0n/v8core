package com.v8core.app.engine

import org.json.JSONObject

data class LlamaSseTimings(
    val promptPerSecond: Float = 0f,
    val predictedPerSecond: Float = 0f,
    val promptN: Int = 0,
    val predictedN: Int = 0,
    val promptUs: Long = 0L,
    val predictedUs: Long = 0L
)

data class LlamaSseChunk(
    val isDone: Boolean = false,
    val contentDelta: String = "",
    val reasoningDelta: String = "",
    val finishReason: String? = null,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val timings: LlamaSseTimings? = null,
    val error: String? = null
)

object LlamaServerSseParser {
    fun parseLine(rawLine: String): LlamaSseChunk? {
        val line = rawLine.trim()
        if (line.isEmpty() || line.startsWith(":") || !line.startsWith("data:")) return null
        val payload = line.removePrefix("data:").trim()
        if (payload.isEmpty()) return null
        if (payload == "[DONE]") return LlamaSseChunk(isDone = true)

        return try {
            val obj = JSONObject(payload)
            if (obj.has("error") && !obj.isNull("error")) {
                val errObj = obj.optJSONObject("error")
                val msg = errObj?.optString("message")?.takeIf { it.isNotBlank() }
                    ?: obj.optString("error", "llama-server error")
                return LlamaSseChunk(error = msg)
            }

            var content = ""
            var reasoning = ""
            var finishReason: String? = null

            val choices = obj.optJSONArray("choices")
            if (choices != null && choices.length() > 0) {
                val choice = choices.optJSONObject(0)
                if (choice != null) {
                    val delta = choice.optJSONObject("delta") ?: choice.optJSONObject("message")
                    if (delta != null) {
                        if (!delta.isNull("content")) content = delta.optString("content", "")
                        if (!delta.isNull("reasoning_content")) reasoning = delta.optString("reasoning_content", "")
                    }
                    if (!choice.isNull("finish_reason")) {
                        val fr = choice.optString("finish_reason", "")
                        if (fr.isNotBlank()) finishReason = fr
                    }
                }
            }

            var promptTokens = 0
            var completionTokens = 0
            obj.optJSONObject("usage")?.let { usage ->
                promptTokens = usage.optInt("prompt_tokens", 0)
                completionTokens = usage.optInt("completion_tokens", 0)
            }

            val timings = obj.optJSONObject("timings")?.let { t ->
                val pp = t.optDouble("prompt_per_second", 0.0).toFloat()
                val tg = t.optDouble("predicted_per_second", 0.0).toFloat()
                val pn = t.optInt("prompt_n", 0)
                val gn = t.optInt("predicted_n", 0)
                val pUs = (t.optDouble("prompt_ms", 0.0) * 1000.0).toLong()
                val gUs = (t.optDouble("predicted_ms", 0.0) * 1000.0).toLong()
                LlamaSseTimings(
                    promptPerSecond = if (pp.isFinite() && pp > 0f) pp else 0f,
                    predictedPerSecond = if (tg.isFinite() && tg > 0f) tg else 0f,
                    promptN = pn.coerceAtLeast(0),
                    predictedN = gn.coerceAtLeast(0),
                    promptUs = pUs.coerceAtLeast(0L),
                    predictedUs = gUs.coerceAtLeast(0L)
                )
            }

            LlamaSseChunk(
                contentDelta = content,
                reasoningDelta = reasoning,
                finishReason = finishReason,
                promptTokens = promptTokens,
                completionTokens = completionTokens,
                timings = timings
            )
        } catch (_: Throwable) {
            null
        }
    }
}
