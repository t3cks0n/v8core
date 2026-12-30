package com.v8core.app.data

import com.v8core.app.engine.DiffusionModelTypes
import java.io.File

enum class ModelKind(val dirName: String, val label: String) {
    LLM("llm", "LLM"),
    DIFFUSION("diffusion", "Diffusion")
}

enum class StorageMode(val label: String) {
    IN_PLACE("IN-PLACE"),
    APP_PRIVATE("PRIVATE")
}

data class ModelValidationResult(
    val isValid: Boolean,
    val sizeBytes: Long,
    val sizeMb: Float,
    val missingFiles: List<String>,
    val mnnFileCount: Int,
    val summary: String,
    val autoDiffusionType: Int? = null,
    val supportsImg2Img: Boolean = false,
    val metadataSummary: String = "",
    val backendTag: String = "MNN",
    val quantTag: String? = null,
    val pairedMmprojPath: String? = null
)

data class DiscoveredModel(
    val name: String,
    val relativeGroup: String,
    val kind: ModelKind,
    val path: String,
    val validation: ModelValidationResult
)

object ModelValidator {
    private const val BYTES_PER_MB = 1024f * 1024f
    private const val MIN_GGUF_BYTES = 5L * 1024L * 1024L
    private const val MIN_SD_CKPT_BYTES = 50L * 1024L * 1024L
    private val GGUF_IMAGE_KEYWORDS = listOf(
        "sd15", "sdxl", "flux", "lcm", "unet", "diffusion", "dreamshaper",
        "realistic", "pony", "animagine", "juggernaut", "chroma", "z-image",
        "qwen-image", "hassaku", "sd-"
    )
    private val GGUF_IMAGE_DIRS = setOf("diffusion", "sd", "image", "images", "imagemodels")
    private val QUANT_REGEX = Regex(
        "(?<![A-Za-z0-9])(IQ[1-4]_[A-Z0-9_]+|Q[2-8]_[0-9A-Z_]+|FP16|F16|BF16|FP32|INT4|INT8)(?![A-Za-z0-9])",
        RegexOption.IGNORE_CASE
    )
    private val LLM_MODEL_REGEX = Regex(""""llm_model"\s*:\s*"([^"]+)"""")
    private val QUANT_BIT_REGEX = Regex(""""quant_bit"\s*:\s*(\d+)""")
    private val PRECISION_REGEX = Regex(""""precision"\s*:\s*"([^"]+)"""")
    private val HIDDEN_SIZE_REGEX = Regex(""""hidden_size"\s*:\s*(\d+)""")

    fun validate(dir: File, kind: ModelKind): ModelValidationResult = when (kind) {
        ModelKind.LLM -> validateLlm(dir)
        ModelKind.DIFFUSION -> validateDiffusion(dir)
    }

    fun discoverModels(root: File, maxDepth: Int = 4): List<DiscoveredModel> {
        if (!root.exists() || !root.isDirectory) return emptyList()
        val found = mutableListOf<DiscoveredModel>()
        scanRecursive(root = root, dir = root, depth = 0, maxDepth = maxDepth, out = found)
        return found
    }

    private fun scanRecursive(
        root: File,
        dir: File,
        depth: Int,
        maxDepth: Int,
        out: MutableList<DiscoveredModel>
    ) {
        if (depth > maxDepth) return
        if (depth > 0) {
            if (dir.name.startsWith(".")) return
            if (dir.name.equals("obb", ignoreCase = true) &&
                dir.parentFile?.name.equals("Android", ignoreCase = true)
            ) {
                return
            }
            val detected = detectModelAt(root, dir)
            if (detected != null) {
                out.add(detected)
                // Stop descending once identified so internal subdirs (e.g. sana/llm/) aren't double-counted.
                return
            }
        }
        if (depth == maxDepth) return
        val children = dir.listFiles() ?: return
        for (child in children) {
            if (child.isDirectory) {
                scanRecursive(root, child, depth + 1, maxDepth, out)
            } else if (child.isFile &&
                child.name.endsWith(".gguf", ignoreCase = true) &&
                child.length() >= MIN_GGUF_BYTES &&
                !child.name.startsWith(".") &&
                !child.name.contains("mmproj", ignoreCase = true)
            ) {
                out.add(buildGgufModel(root, child))
            } else if (child.isFile &&
                (child.name.endsWith(".safetensors", ignoreCase = true) ||
                    child.name.endsWith(".ckpt", ignoreCase = true)) &&
                !child.name.contains("taesd", ignoreCase = true) &&
                child.length() >= MIN_SD_CKPT_BYTES &&
                !child.name.startsWith(".")
            ) {
                out.add(buildSdCheckpointModel(root, child))
            }
        }
    }

    private fun buildGgufModel(root: File, file: File): DiscoveredModel {
        val lowerName = file.name.lowercase()
        val parentName = file.parentFile?.name?.lowercase().orEmpty()
        val fullPathLower = file.absolutePath.lowercase()
        val isDiffusion = parentName in GGUF_IMAGE_DIRS ||
            GGUF_IMAGE_KEYWORDS.any { kw -> lowerName.contains(kw) || fullPathLower.contains("/$kw") } ||
            Regex("(^|[^a-z0-9])sd([^a-z0-9]|$)").containsMatchIn(lowerName)
        val kind = if (isDiffusion) ModelKind.DIFFUSION else ModelKind.LLM
        val sizeBytes = file.length()
        val quant = QUANT_REGEX.find(file.name)?.groupValues?.getOrNull(1)?.uppercase()
        val pairedMmproj = if (!isDiffusion) {
            file.parentFile?.listFiles { f ->
                f.isFile && f.name.endsWith(".gguf", ignoreCase = true) &&
                    f.name.contains("mmproj", ignoreCase = true)
            }?.firstOrNull()?.absolutePath
        } else {
            null
        }
        val summary = if (isDiffusion) "stable-diffusion.cpp" else "llama.cpp · ctx 2048"
        return DiscoveredModel(
            name = file.nameWithoutExtension,
            relativeGroup = computeRelativeGroup(root, file),
            kind = kind,
            path = file.absolutePath,
            validation = ModelValidationResult(
                isValid = true,
                sizeBytes = sizeBytes,
                sizeMb = sizeBytes / BYTES_PER_MB,
                missingFiles = emptyList(),
                mnnFileCount = 0,
                summary = summary,
                metadataSummary = summary,
                backendTag = "GGUF",
                quantTag = quant,
                pairedMmprojPath = pairedMmproj
            )
        )
    }

    private fun buildSdCheckpointModel(root: File, file: File): DiscoveredModel {
        val extTag = if (file.name.endsWith(".safetensors", ignoreCase = true)) "SAFETENSORS" else "CKPT"
        val sizeBytes = file.length()
        val summary = "stable-diffusion.cpp"
        return DiscoveredModel(
            name = file.nameWithoutExtension,
            relativeGroup = computeRelativeGroup(root, file),
            kind = ModelKind.DIFFUSION,
            path = file.absolutePath,
            validation = ModelValidationResult(
                isValid = true,
                sizeBytes = sizeBytes,
                sizeMb = sizeBytes / BYTES_PER_MB,
                missingFiles = emptyList(),
                mnnFileCount = 0,
                summary = summary,
                metadataSummary = summary,
                backendTag = extTag
            )
        )
    }

    private fun detectModelAt(root: File, dir: File): DiscoveredModel? {
        val unet = File(dir, "unet.mnn")
        val transformer = File(dir, "transformer.mnn")
        val vaeDecoder = File(dir, "vae_decoder.mnn")

        if (unet.isFile && vaeDecoder.isFile) {
            val type = if (dir.name.contains("taiyi", ignoreCase = true)) {
                DiffusionModelTypes.TAIYI
            } else {
                DiffusionModelTypes.SD_1_5
            }
            val files = collectAllFiles(dir)
            val totalBytes = files.sumOf { it.length() }
            val mnnCount = files.count { it.name.endsWith(".mnn", ignoreCase = true) }
            val label = DiffusionModelTypes.label(type)
            return DiscoveredModel(
                name = dir.name,
                relativeGroup = computeRelativeGroup(root, dir),
                kind = ModelKind.DIFFUSION,
                path = dir.absolutePath,
                validation = ModelValidationResult(
                    isValid = true,
                    sizeBytes = totalBytes,
                    sizeMb = totalBytes / BYTES_PER_MB,
                    missingFiles = emptyList(),
                    mnnFileCount = mnnCount,
                    summary = "$label ($mnnCount .mnn)",
                    autoDiffusionType = type,
                    supportsImg2Img = false,
                    metadataSummary = "512×512 · Native $label"
                )
            )
        }

        if (transformer.isFile && vaeDecoder.isFile) {
            val supportsImg2Img = File(dir, "vae_encoder.mnn").isFile
            val files = collectAllFiles(dir)
            val totalBytes = files.sumOf { it.length() }
            val mnnCount = files.count { it.name.endsWith(".mnn", ignoreCase = true) }
            val meta = if (supportsImg2Img) "SANA · text2img + img2img" else "SANA · text2img"
            return DiscoveredModel(
                name = dir.name,
                relativeGroup = computeRelativeGroup(root, dir),
                kind = ModelKind.DIFFUSION,
                path = dir.absolutePath,
                validation = ModelValidationResult(
                    isValid = true,
                    sizeBytes = totalBytes,
                    sizeMb = totalBytes / BYTES_PER_MB,
                    missingFiles = emptyList(),
                    mnnFileCount = mnnCount,
                    summary = "SANA ($mnnCount .mnn)",
                    autoDiffusionType = DiffusionModelTypes.SANA,
                    supportsImg2Img = supportsImg2Img,
                    metadataSummary = meta
                )
            )
        }

        val configFile = File(dir, "config.json")
        if (configFile.isFile) {
            val configText = runCatching { configFile.readText() }.getOrDefault("")
            val topFiles = dir.listFiles { f -> f.isFile } ?: emptyArray()
            val hasTopMnn = topFiles.any { it.name.endsWith(".mnn", ignoreCase = true) }
            val referencedLlm = LLM_MODEL_REGEX.find(configText)?.groupValues?.getOrNull(1)
            val hasReferencedMnn = referencedLlm != null &&
                referencedLlm.endsWith(".mnn", ignoreCase = true) &&
                File(dir, referencedLlm).isFile

            if (hasTopMnn || hasReferencedMnn) {
                val files = collectAllFiles(dir)
                val totalBytes = files.sumOf { it.length() }
                val mnnCount = files.count { it.name.endsWith(".mnn", ignoreCase = true) }
                val meta = buildLlmMetadata(configText)
                return DiscoveredModel(
                    name = dir.name,
                    relativeGroup = computeRelativeGroup(root, dir),
                    kind = ModelKind.LLM,
                    path = dir.absolutePath,
                    validation = ModelValidationResult(
                        isValid = true,
                        sizeBytes = totalBytes,
                        sizeMb = totalBytes / BYTES_PER_MB,
                        missingFiles = emptyList(),
                        mnnFileCount = mnnCount,
                        summary = if (meta.isNotEmpty()) meta else "Valid LLM ($mnnCount .mnn)",
                        metadataSummary = meta
                    )
                )
            }
        }
        return null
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
        val files = collectAllFiles(dir, maxDepth = 2)
        val totalBytes = files.sumOf { it.length() }
        val configFile = files.find { it.name.equals("config.json", ignoreCase = true) }
        val hasConfig = configFile != null
        val mnnCount = files.count { it.name.endsWith(".mnn", ignoreCase = true) }
        val missing = buildList {
            if (!hasConfig) add("config.json")
            if (mnnCount == 0) add("*.mnn")
        }
        val valid = missing.isEmpty()
        val meta = if (configFile != null) {
            buildLlmMetadata(runCatching { configFile.readText() }.getOrDefault(""))
        } else {
            ""
        }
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
            },
            metadataSummary = meta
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
        val files = collectAllFiles(dir, maxDepth = 2)
        val totalBytes = files.sumOf { it.length() }
        val mnnCount = files.count { it.name.endsWith(".mnn", ignoreCase = true) }
        val unet = File(dir, "unet.mnn").isFile
        val transformer = File(dir, "transformer.mnn").isFile
        val vaeDecoder = File(dir, "vae_decoder.mnn").isFile
        val autoType = when {
            transformer && vaeDecoder -> DiffusionModelTypes.SANA
            unet && vaeDecoder -> if (dir.name.contains("taiyi", ignoreCase = true)) DiffusionModelTypes.TAIYI else DiffusionModelTypes.SD_1_5
            else -> null
        }
        val supportsImg2Img = transformer && vaeDecoder && File(dir, "vae_encoder.mnn").isFile
        val missing = if (mnnCount == 0) listOf("*.mnn (e.g. unet.mnn / vae_decoder.mnn)") else emptyList()
        val valid = missing.isEmpty()
        return ModelValidationResult(
            isValid = valid,
            sizeBytes = totalBytes,
            sizeMb = totalBytes / BYTES_PER_MB,
            missingFiles = missing,
            mnnFileCount = mnnCount,
            summary = if (valid) {
                val label = autoType?.let { DiffusionModelTypes.label(it) } ?: "Diffusion"
                "Valid $label ($mnnCount .mnn)"
            } else {
                "Missing: ${missing.joinToString(", ")}"
            },
            autoDiffusionType = autoType,
            supportsImg2Img = supportsImg2Img
        )
    }

    private fun buildLlmMetadata(configText: String): String {
        val parts = mutableListOf<String>()
        QUANT_BIT_REGEX.find(configText)?.groupValues?.getOrNull(1)?.let { parts.add("int$it") }
            ?: PRECISION_REGEX.find(configText)?.groupValues?.getOrNull(1)?.let { parts.add(it) }
        HIDDEN_SIZE_REGEX.find(configText)?.groupValues?.getOrNull(1)?.let { parts.add("h$it") }
        LLM_MODEL_REGEX.find(configText)?.groupValues?.getOrNull(1)?.let { parts.add(it) }
        return parts.joinToString(" · ")
    }

    private fun computeRelativeGroup(root: File, dir: File): String {
        val parent = dir.parentFile ?: return ""
        val rootPath = runCatching { root.canonicalPath }.getOrDefault(root.absolutePath)
        val parentPath = runCatching { parent.canonicalPath }.getOrDefault(parent.absolutePath)
        if (parentPath == rootPath) return ""
        val rel = parentPath.removePrefix(rootPath).trimStart(File.separatorChar, '/')
        return rel.replace(File.separatorChar, '/').replace("/", " / ")
    }

    private fun collectAllFiles(dir: File, maxDepth: Int = 4): List<File> =
        dir.walkTopDown().maxDepth(maxDepth).filter { it.isFile }.toList()
}
