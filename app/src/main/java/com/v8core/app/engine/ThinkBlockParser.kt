package com.v8core.app.engine

/**
 * Streaming Chain-of-Thought parser supporting:
 * - <think>...</think> (Qwen3, DeepSeek, MiniCPM)
 * - <thought>...</thought> and <|thought|>...<|/thought|> (Gemma 4 / reasoning variants)
 * - <|channel>thought ... <channel|> (Gemma 4 channel CoT)
 * - [THINK]...[/THINK]
 * - Implicit-open CoT (when the model's Jinja template injected <think> into the prompt
 *   so generation starts mid-thought and emits only the closing tag).
 */
class ThinkBlockParser(
    private var assumeImplicitOpen: Boolean = false,
) {
    private val raw = StringBuilder()
    private val thinkingBuf = StringBuilder()
    private val answerBuf = StringBuilder()
    private var state = if (assumeImplicitOpen) State.IN_THINK else State.NORMAL
    private var activeCloseTag: String? = if (assumeImplicitOpen) "</think>" else null
    private var pending = StringBuilder()
    private var sawExplicitThink = false

    private enum class State { NORMAL, IN_THINK, AFTER_THINK }

    data class Snapshot(
        val thinking: String,
        val answer: String,
        val isThinkingActive: Boolean,
    )

    companion object {
        private val TAG_PAIRS = listOf(
            "<think>" to "</think>",
            "<thought>" to "</thought>",
            "<|thought|>" to "<|/thought|>",
            "<|channel>thought" to "<channel|>",
            "[THINK]" to "[/THINK]",
        )
        private val ALL_CLOSE_TAGS = TAG_PAIRS.map { it.second }
        private val ALL_OPEN_TAGS = TAG_PAIRS.map { it.first }
    }

    fun reset(implicitOpen: Boolean = false) {
        assumeImplicitOpen = implicitOpen
        raw.clear()
        thinkingBuf.clear()
        answerBuf.clear()
        pending.clear()
        sawExplicitThink = false
        state = if (implicitOpen) State.IN_THINK else State.NORMAL
        activeCloseTag = if (implicitOpen) "</think>" else null
    }

    fun append(chunk: String): Snapshot {
        if (chunk.isEmpty()) return snapshot()
        raw.append(chunk)
        pending.append(chunk)
        processPending(flushAll = false)
        return snapshot()
    }

    fun finish(): Snapshot {
        processPending(flushAll = true)
        if (state == State.IN_THINK && assumeImplicitOpen && !sawExplicitThink && answerBuf.isEmpty()) {
            // Model never emitted </think> despite implicitOpen; keep as answer so reply isn't hidden
            answerBuf.append(thinkingBuf)
            thinkingBuf.clear()
            state = State.NORMAL
        }
        return snapshot()
    }

    fun snapshot(): Snapshot = Snapshot(
        thinking = thinkingBuf.toString().trimStart('\n'),
        answer = answerBuf.toString().trimStart('\n'),
        isThinkingActive = state == State.IN_THINK,
    )

    private fun processPending(flushAll: Boolean) {
        while (pending.isNotEmpty()) {
            val text = pending.toString()
            when (state) {
                State.NORMAL -> {
                    // Check for any explicit open tag first
                    val openMatch = findEarliest(text, ALL_OPEN_TAGS)
                    // Also check for an orphan close tag (implicit-open CoT from prompt template)
                    val closeMatch = findEarliest(text, ALL_CLOSE_TAGS)

                    if (openMatch != null && (closeMatch == null || openMatch.first <= closeMatch.first)) {
                        answerBuf.append(text.substring(0, openMatch.first))
                        pending.delete(0, openMatch.first + openMatch.second.length)
                        activeCloseTag = TAG_PAIRS.first { it.first == openMatch.second }.second
                        sawExplicitThink = true
                        state = State.IN_THINK
                        continue
                    }
                    if (closeMatch != null) {
                        // Retroactively move earlier answer text into thinking block!
                        thinkingBuf.append(answerBuf)
                        answerBuf.clear()
                        thinkingBuf.append(text.substring(0, closeMatch.first))
                        pending.delete(0, closeMatch.first + closeMatch.second.length)
                        sawExplicitThink = true
                        state = State.AFTER_THINK
                        continue
                    }
                    val keep = if (flushAll) 0 else trailingTagPrefixLength(text, ALL_OPEN_TAGS + ALL_CLOSE_TAGS)
                    val emitLen = text.length - keep
                    if (emitLen > 0) {
                        answerBuf.append(text.substring(0, emitLen))
                        pending.delete(0, emitLen)
                    } else {
                        break
                    }
                }

                State.IN_THINK -> {
                    val targets = if (activeCloseTag != null && !assumeImplicitOpen) {
                        listOf(activeCloseTag!!)
                    } else {
                        ALL_CLOSE_TAGS
                    }
                    val closeMatch = findEarliest(text, targets)
                    if (closeMatch != null) {
                        thinkingBuf.append(text.substring(0, closeMatch.first))
                        pending.delete(0, closeMatch.first + closeMatch.second.length)
                        sawExplicitThink = true
                        state = State.AFTER_THINK
                        continue
                    }
                    val keep = if (flushAll) 0 else trailingTagPrefixLength(text, targets)
                    val emitLen = text.length - keep
                    if (emitLen > 0) {
                        thinkingBuf.append(text.substring(0, emitLen))
                        pending.delete(0, emitLen)
                    } else {
                        break
                    }
                }

                State.AFTER_THINK -> {
                    // Allow a second thinking block if a multi-turn or re-think tag appears
                    val openMatch = findEarliest(text, ALL_OPEN_TAGS)
                    if (openMatch != null) {
                        answerBuf.append(text.substring(0, openMatch.first))
                        pending.delete(0, openMatch.first + openMatch.second.length)
                        activeCloseTag = TAG_PAIRS.first { it.first == openMatch.second }.second
                        sawExplicitThink = true
                        state = State.IN_THINK
                        continue
                    }
                    val keep = if (flushAll) 0 else trailingTagPrefixLength(text, ALL_OPEN_TAGS)
                    val emitLen = text.length - keep
                    if (emitLen > 0) {
                        answerBuf.append(text.substring(0, emitLen))
                        pending.delete(0, emitLen)
                    } else {
                        break
                    }
                }
            }
        }
    }

    private fun findEarliest(text: String, tags: List<String>): Pair<Int, String>? {
        var bestIdx = Int.MAX_VALUE
        var bestTag: String? = null
        for (tag in tags) {
            val idx = text.indexOf(tag)
            if (idx in 0 until bestIdx) {
                bestIdx = idx
                bestTag = tag
            }
        }
        return bestTag?.let { bestIdx to it }
    }

    private fun trailingTagPrefixLength(text: String, tags: List<String>): Int {
        var maxPrefix = 0
        for (tag in tags) {
            val maxCheck = minOf(text.length, tag.length - 1)
            for (len in maxCheck downTo 1) {
                if (len > maxPrefix && text.regionMatches(text.length - len, tag, 0, len)) {
                    maxPrefix = len
                    break
                }
            }
        }
        return maxPrefix
    }
}
