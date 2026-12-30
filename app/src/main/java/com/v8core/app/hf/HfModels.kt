package com.v8core.app.hf

enum class HfBrowseCategory(val label: String) {
    MNN("MNN"),
    GGUF_LLM("GGUF LLM"),
    SD_IMAGE("SD / Image"),
    ALL("All"),
}

enum class HfRepoKind(val label: String) {
    MNN_LLM("MNN"),
    MNN_DIFFUSION("MNN SD"),
    GGUF_LLM("GGUF"),
    SD_CHECKPOINT("SD"),
    MIXED("MIXED"),
}

data class HfRepoSummary(
    val repoId: String,
    val author: String,
    val name: String,
    val downloads: Long,
    val likes: Int,
    val pipelineTag: String,
    val lastModified: String,
    val isGated: Boolean,
    val isDiffusionHint: Boolean,
    val formatHint: String = "MNN",
)

data class HfFileEntry(
    val path: String,
    val sizeBytes: Long,
    val quantTag: String? = null,
    val formatTag: String = "OTHER",
    val isSelectableWeight: Boolean = false,
) {
    val fileName: String
        get() = path.substringAfterLast("/")
}

data class HfRepoTree(
    val repoId: String,
    val files: List<HfFileEntry>,
    val totalBytes: Long,
    val isMnnLlm: Boolean,
    val isMnnDiffusion: Boolean,
    val isGgufOnly: Boolean,
    val repoKind: HfRepoKind = when {
        isMnnDiffusion -> HfRepoKind.MNN_DIFFUSION
        isMnnLlm -> HfRepoKind.MNN_LLM
        isGgufOnly -> HfRepoKind.GGUF_LLM
        else -> HfRepoKind.MIXED
    },
)

data class HfRepoDetail(
    val repoId: String,
    val summary: String,
    val tags: List<String>,
    val license: String,
    val baseModel: String,
    val pipelineTag: String,
    val downloads: Long,
    val likes: Int,
    val lastModified: String,
    val tree: HfRepoTree,
)

enum class HfDownloadStatus { QUEUED, DOWNLOADING, PAUSED, COMPLETED, FAILED, CANCELLED }

data class HfDownloadState(
    val repoId: String,
    val status: HfDownloadStatus,
    val currentFile: String = "",
    val fileIndex: Int = 0,
    val totalFiles: Int = 0,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val bytesPerSec: Long = 0L,
    val etaSeconds: Long = -1L,
    val destinationPath: String = "",
    val error: String? = null,
)
