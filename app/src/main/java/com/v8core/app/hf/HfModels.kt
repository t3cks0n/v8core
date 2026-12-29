package com.v8core.app.hf

enum class HfBrowseCategory(val label: String) {
    OFFICIAL_MNN("Official MNN"),
    DIFFUSION("Diffusion"),
    COMMUNITY_MNN("All MNN"),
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
)

data class HfFileEntry(
    val path: String,
    val sizeBytes: Long,
)

data class HfRepoTree(
    val repoId: String,
    val files: List<HfFileEntry>,
    val totalBytes: Long,
    val isMnnLlm: Boolean,
    val isMnnDiffusion: Boolean,
    val isGgufOnly: Boolean,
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
