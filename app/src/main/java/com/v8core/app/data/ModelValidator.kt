package com.v8core.app.data

import java.io.File

enum class ModelKind(val dirName: String, val label: String) {
    LLM("llm", "LLM"),
    DIFFUSION("diffusion", "Diffusion")
}

data class ModelValidationResult(
    val isValid: Boolean,
    val sizeBytes: Long,
    val sizeMb: Float,
    val missingFiles: List<String>,
    val mnnFileCount: Int,
    val summary: String
)

object ModelValidator {
    private const val BYTES_PER_MB = 1024f * 1024f

    fun validate(dir: File, kind: ModelKind): ModelValidationResult = when (kind) {
        ModelKind.LLM -> validateLlm(dir)
        ModelKind.DIFFUSION -> validateDiffusion(dir)
    }

    fun validateLlm(dir: File): ModelValidationResult {
        if (!dir.exists() || !dir.isDirectory) {
            return ModelValidationResult(
                isValid = false,
                sizeBytes = 0L,
                sizeMb = 0f,
                missingFiles = listOf("folder missing"),
                mnnFileCount = 0,
                summary = "Directory does not exist"
            )
        }
        val files = collectFiles(dir)
        val totalBytes = files.sumOf { it.length() }
        val hasConfig = files.any { it.name.equals("config.json", ignoreCase = true) }
        val mnnCount = files.count { it.name.endsWith(".mnn", ignoreCase = true) }
        val missing = buildList {
            if (!hasConfig) add("config.json")
            if (mnnCount == 0) add("*.mnn")
        }
        val valid = missing.isEmpty()
        return ModelValidationResult(
            isValid = valid,
            sizeBytes = totalBytes,
            sizeMb = totalBytes / BYTES_PER_MB,
            missingFiles = missing,
            mnnFileCount = mnnCount,
            summary = if (valid) {
                "Valid LLM ($mnnCount .mnn)"
            } else {
                "Missing: ${missing.joinToString(", ")}"
            }
        )
    }

    fun validateDiffusion(dir: File): ModelValidationResult {
        if (!dir.exists() || !dir.isDirectory) {
            return ModelValidationResult(
                isValid = false,
                sizeBytes = 0L,
                sizeMb = 0f,
                missingFiles = listOf("folder missing"),
                mnnFileCount = 0,
                summary = "Directory does not exist"
            )
        }
        val files = collectFiles(dir)
        val totalBytes = files.sumOf { it.length() }
        val mnnCount = files.count { it.name.endsWith(".mnn", ignoreCase = true) }
        val missing = if (mnnCount == 0) listOf("*.mnn (e.g. unet.mnn / vae_decoder.mnn)") else emptyList()
        val valid = missing.isEmpty()
        return ModelValidationResult(
            isValid = valid,
            sizeBytes = totalBytes,
            sizeMb = totalBytes / BYTES_PER_MB,
            missingFiles = missing,
            mnnFileCount = mnnCount,
            summary = if (valid) {
                "Valid Diffusion ($mnnCount .mnn)"
            } else {
                "Missing: ${missing.joinToString(", ")}"
            }
        )
    }

    private fun collectFiles(dir: File): List<File> =
        dir.walkTopDown().maxDepth(2).filter { it.isFile }.toList()
}
