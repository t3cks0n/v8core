package com.v8core.app.engine

data class ParsedThinkChunk(
    val thinking: String = "",
    val answer: String = ""
)

class ThinkBlockParser {
    private val buffer = StringBuilder()
    private var inThinking = false

    fun feed(chunk: String): ParsedThinkChunk {
        if (chunk.isEmpty()) return ParsedThinkChunk()
        buffer.append(chunk)
        val thinking = StringBuilder()
        val answer = StringBuilder()

        while (buffer.isNotEmpty()) {
            val tag = if (inThinking) CLOSE_TAG else OPEN_TAG
            val target = if (inThinking) thinking else answer
            val idx = buffer.indexOf(tag)
            if (idx >= 0) {
                target.append(buffer, 0, idx)
                buffer.delete(0, idx + tag.length)
                inThinking = !inThinking
            } else {
                val hold = partialTagSuffixLength(buffer, tag)
                val emitLen = buffer.length - hold
                if (emitLen > 0) {
                    target.append(buffer, 0, emitLen)
                    buffer.delete(0, emitLen)
                }
                break
            }
        }
        return ParsedThinkChunk(thinking.toString(), answer.toString())
    }

    fun finish(): ParsedThinkChunk {
        if (buffer.isEmpty()) {
            inThinking = false
            return ParsedThinkChunk()
        }
        val leftover = buffer.toString()
        buffer.setLength(0)
        val wasThinking = inThinking
        inThinking = false
        return if (wasThinking) ParsedThinkChunk(thinking = leftover) else ParsedThinkChunk(answer = leftover)
    }

    fun reset() {
        buffer.setLength(0)
        inThinking = false
    }

    private fun partialTagSuffixLength(text: CharSequence, tag: String): Int {
        val maxCheck = minOf(text.length, tag.length - 1)
        for (len in maxCheck downTo 1) {
            var match = true
            val start = text.length - len
            for (i in 0 until len) {
                if (text[start + i] != tag[i]) {
                    match = false
                    break
                }
            }
            if (match) return len
        }
        return 0
    }

    private companion object {
        const val OPEN_TAG = "<think>"
        const val CLOSE_TAG = "</think>"
    }
}
