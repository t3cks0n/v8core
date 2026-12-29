package com.v8core.app.engine

import org.json.JSONObject

data class SseTimings(
    val ppTps: Float = 0f,
    val tgTps: Float = 0f,
    val prefillUs: Long = 0L,
    val decodeUs: Long = 0L
)

data class SseChunk(
    val isDone: Boolean = false,
    val contentDelta: String = "",
    val reasoningDelta: String = "",
    val finishReason: String? = null,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val timings: SseTimings? = null,
    val error: String? = null
)

object MnnServerSseParser {
    /**
     * Parses a single SSE line from mnn-server's /v1/chat/completions stream.
     * Returns null for blank lines, comments, or non-data lines.
     */
    fun parseLine(rawLine: String): SseChunk? {
        val line = rawLine.trim()
        if (line.isEmpty() || line.startsWith(":") || !line.startsWith("data:")) {
            return null
        }
        val payload = line.removePrefix("data:").trim()
        if (payload.isEmpty()) return null
        if (payload == "[DONE]") return SseChunk(isDone = true)

        return try {
            val obj = JSONObject(payload)
            if (obj.has("error") && !obj.isNull("error")) {
                val errObj = obj.optJSONObject("error")
                val errMsg = errObj?.optString("message")?.takeIf { it.isNotBlank() }
                    ?: obj.optString("error", "Server error")
                return SseChunk(error = errMsg)
            }

            var contentDelta = ""
            var reasoningDelta = ""
            var finishReason: String? = null

            val choices = obj.optJSONArray("choices")
            if (choices != null && choices.length() > 0) {
                val choice = choices.optJSONObject(0)
                if (choice != null) {
                    val delta = choice.optJSONObject("delta")
                    if (delta != null) {
                        if (!delta.isNull("content")) {
                            contentDelta = delta.optString("content", "")
                        }
                        if (!delta.isNull("reasoning_content")) {
                            reasoningDelta = delta.optString("reasoning_content", "")
                        }
                    } else {
                        val message = choice.optJSONObject("message")
                        if (message != null) {
                            if (!message.isNull("content")) {
                                contentDelta = message.optString("content", "")
                            }
                            if (!message.isNull("reasoning_content")) {
                                reasoningDelta = message.optString("reasoning_content", "")
                            }
                        }
                    }
                    if (!choice.isNull("finish_reason")) {
                        val fr = choice.optString("finish_reason", "")
                        if (fr.isNotBlank()) finishReason = fr
                    }
                }
            }

            var promptTokens = 0
            var completionTokens = 0
            val usage = obj.optJSONObject("usage")
            if (usage != null) {
                promptTokens = usage.optInt("prompt_tokens", 0)
                completionTokens = usage.optInt("completion_tokens", 0)
            }

            val timingsObj = obj.optJSONObject("mnn_timings") ?: obj.optJSONObject("timings")
            val timings = if (timingsObj != null) {
                val ppTps = timingsObj.optDouble("pp_tps", timingsObj.optDouble("prompt_per_second", 0.0)).toFloat()
                val tgTps = timingsObj.optDouble("tg_tps", timingsObj.optDouble("predicted_per_second", 0.0)).toFloat()
                val prefillUs = when {
                    timingsObj.has("prefill_us") -> timingsObj.optLong("prefill_us", 0L)
                    timingsObj.has("pp_ms") -> (timingsObj.optDouble("pp_ms", 0.0) * 1000.0).toLong()
                    timingsObj.has("prompt_ms") -> (timingsObj.optDouble("prompt_ms", 0.0) * 1000.0).toLong()
                    else -> 0L
                }
                val decodeUs = when {
                    timingsObj.has("decode_us") -> timingsObj.optLong("decode_us", 0L)
                    timingsObj.has("tg_ms") -> (timingsObj.optDouble("tg_ms", 0.0) * 1000.0).toLong()
                    timingsObj.has("predicted_ms") -> (timingsObj.optDouble("predicted_ms", 0.0) * 1000.0).toLong()
                    else -> 0L
                }
                SseTimings(
                    ppTps = if (ppTps.isFinite() && ppTps > 0f) ppTps else 0f,
                    tgTps = if (tgTps.isFinite() && tgTps > 0f) tgTps else 0f,
                    prefillUs = prefillUs.coerceAtLeast(0L),
                    decodeUs = decodeUs.coerceAtLeast(0L)
                )
            } else {
                null
            }

            SseChunk(
                contentDelta = contentDelta,
                reasoningDelta = reasoningDelta,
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
