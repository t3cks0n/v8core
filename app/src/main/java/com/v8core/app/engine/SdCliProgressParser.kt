package com.v8core.app.engine

import java.util.Locale

data class SdCliProgress(
    val step: Int,
    val totalSteps: Int,
    val percent: Int,
    val secPerStep: Float,
    val etaSeconds: Int,
    val rawLine: String
)

object SdCliProgressParser {
    private val ANSI_REGEX = Regex("\u001B\\[[;\\d]*[ -/]*[@-~]")
    private val STEP_REGEX = Regex("""(\d+)\s*/\s*(\d+)""")
    private val SEC_PER_IT_REGEX = Regex("""(\d+(?:\.\d+)?)\s*s/it""", RegexOption.IGNORE_CASE)
    private val IT_PER_SEC_REGEX = Regex("""(\d+(?:\.\d+)?)\s*it/s""", RegexOption.IGNORE_CASE)
    private val PCT_REGEX = Regex("""(\d{1,3})\s*%""")

    fun cleanLine(raw: String): String =
        ANSI_REGEX.replace(raw, "").trim()

    fun parseLine(rawLine: String, fallbackTotalSteps: Int): SdCliProgress? {
        val clean = cleanLine(rawLine)
        if (clean.isEmpty()) return null

        val hasProgressHint = clean.contains("|") ||
            clean.contains("s/it", ignoreCase = true) ||
            clean.contains("it/s", ignoreCase = true) ||
            clean.contains("step", ignoreCase = true)
        if (!hasProgressHint) return null

        val stepMatch = STEP_REGEX.find(clean)
        val step = stepMatch?.groupValues?.getOrNull(1)?.toIntOrNull() ?: return null
        val total = stepMatch.groupValues.getOrNull(2)?.toIntOrNull() ?: fallbackTotalSteps
        if (total <= 0 || step < 0 || step > total) return null

        val sPerIt = SEC_PER_IT_REGEX.find(clean)?.groupValues?.getOrNull(1)?.toFloatOrNull()
            ?: IT_PER_SEC_REGEX.find(clean)?.groupValues?.getOrNull(1)?.toFloatOrNull()?.let { ips ->
                if (ips > 0.001f) 1f / ips else 0f
            }
            ?: 0f

        val pct = PCT_REGEX.find(clean)?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 100)
            ?: ((step * 100) / total).coerceIn(0, 100)

        val remaining = (total - step).coerceAtLeast(0)
        val eta = if (sPerIt > 0f) (remaining * sPerIt).toInt() else 0

        return SdCliProgress(
            step = step,
            totalSteps = total,
            percent = pct,
            secPerStep = sPerIt,
            etaSeconds = eta,
            rawLine = clean
        )
    }

    fun buildArgv(
        binaryPath: String,
        modelPath: String,
        request: DiffusionRunRequest,
        threads: Int,
        memoryMode: Int,
        supportsBatchedCfgOff: Boolean = false
    ): List<String> = buildList {
        add(binaryPath)
        add("-m"); add(modelPath)
        add("-p"); add(request.prompt)
        if (request.negativePrompt.isNotBlank()) {
            add("-n"); add(request.negativePrompt)
        }
        add("-W"); add(request.width.coerceIn(256, 1024).toString())
        add("-H"); add(request.height.coerceIn(256, 1024).toString())
        add("--steps"); add(request.steps.coerceIn(1, 50).toString())
        add("--cfg-scale"); add(String.format(Locale.US, "%.2f", request.cfgScale))
        if (request.clipSkip > 0) {
            add("--clip-skip"); add(request.clipSkip.coerceIn(1, 4).toString())
        }
        add("--sampling-method"); add(DiffusionSampler.cliName(request.samplerId))
        add("-s"); add(request.seed.toString())
        if (request.batchCount > 1) {
            add("-b"); add(request.batchCount.coerceIn(1, 4).toString())
        }
        add("-t"); add(threads.coerceIn(1, 8).toString())
        val validTaesd = request.taesdPath?.takeIf { it.isNotBlank() }
        if (validTaesd != null) {
            // TAESD uses minimal RAM and avoids tiling overhead.
            add("--taesd"); add(validTaesd)
        } else if (memoryMode == MemoryMode.LOW_RAM || memoryMode == MemoryMode.BALANCED) {
            add("--vae-tiling")
        }
        if (memoryMode == MemoryMode.LOW_RAM && supportsBatchedCfgOff) {
            add("--batched-cfg"); add("off")
        }
        val previewPath = request.previewPath?.takeIf { it.isNotBlank() }
        if (request.previewMode != SdPreviewMode.OFF && previewPath != null) {
            val effectiveMode = if (request.previewMode == SdPreviewMode.TAE && validTaesd == null) {
                SdPreviewMode.PROJ
            } else {
                request.previewMode
            }
            add("--preview"); add(effectiveMode.cliArg)
            add("--preview-path"); add(previewPath)
            add("--preview-interval"); add("1")
        }
        add("-o"); add(request.outputPath)
    }
}
