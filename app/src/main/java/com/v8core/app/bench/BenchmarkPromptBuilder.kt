package com.v8core.app.bench

object BenchmarkPromptBuilder {
    private val FACTS = listOf(
        "ARM NEON executes SIMD vector lanes in parallel across integer and floating-point registers.",
        "Mobile DRAM bandwidth often limits autoregressive token generation more than raw compute.",
        "Symmetric and asymmetric INT4 quantization compresses transformer weights by roughly four times.",
        "Separate worker processes isolate virtual address space fragmentation on 32-bit Android userspace.",
        "Prefill processes prompt tokens as a matrix-matrix workload with higher arithmetic intensity.",
        "Memory-mapped weight shards allow large models to page safely without exhausting heap limits.",
        "Thermal throttling lowers big-core clock speeds after sustained full-load matrix multiplication.",
        "Consistent zero-temperature greedy decoding stabilizes throughput timing across benchmark runs."
    )

    private const val INSTRUCTION = "Continue listing numbered facts cleanly without stopping:"

    /**
     * Generates a deterministic, non-EOS continuation prompt sized roughly to `ppTarget` tokens
     * (~4 chars per token). Always stays stable across repeats for apples-to-apples PP comparisons.
     */
    fun buildPrompt(ppTarget: Int): String {
        val safeTarget = ppTarget.coerceIn(16, 512)
        val targetChars = safeTarget * 4
        val sb = StringBuilder(targetChars + 128)
        sb.append(INSTRUCTION).append('\n')
        var idx = 1
        while (sb.length < targetChars) {
            val line = "$idx. ${FACTS[(idx - 1) % FACTS.size]}\n"
            sb.append(line)
            idx++
        }
        sb.append("$idx. ")
        // Keep exact upper bound reasonable while preserving instruction header and trailing cue.
        val maxChars = targetChars + 48
        return if (sb.length > maxChars) {
            sb.substring(0, maxChars - 4).trimEnd() + "\n$idx. "
        } else {
            sb.toString()
        }
    }
}
