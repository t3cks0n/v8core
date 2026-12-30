package com.v8core.app.hf

enum class HfBrowseCategory(val label: String) {
    MNN("MNN"),
    GGUF_LLM("GGUF LLM"),
    SD_IMAGE("SD / Image"),
    ALL("All"),
}

enum class HfParamFilter(
    val label: String,
    val shortLabel: String,
    val apiParam: String?,
    val minB: Float?,
    val maxB: Float?
) {
    UNDER_4B("<= 4B (Phone)", "<= 4B", "min:0,max:4B", 0f, 4.5f),
    UNDER_1B("<= 1B", "<= 1B", "min:0,max:1B", 0f, 1.05f),
    RANGE_1_2B("1B – 2B", "1B–2B", "min:1B,max:2B", 1.0f, 2.5f),
    RANGE_2_4B("2B – 4B", "2B–4B", "min:2B,max:4B", 2.0f, 4.5f),
    RANGE_4_8B("4B – 8B", "4B–8B", "min:4B,max:8B", 4.0f, 8.5f),
    OVER_8B("8B+", "8B+", "min:8B", 8.0f, null),
    ANY("Any size", "Any", null, null, null);

    companion object {
        fun fromKey(raw: String?): HfParamFilter = when (raw?.trim()?.lowercase()) {
            "under_1b", "<=1b" -> UNDER_1B
            "1_2b", "range_1_2b" -> RANGE_1_2B
            "2_4b", "range_2_4b" -> RANGE_2_4B
            "4_8b", "range_4_8b" -> RANGE_4_8B
            "over_8b", "8b+" -> OVER_8B
            "any" -> ANY
            else -> UNDER_4B
        }
    }
}

enum class HfSortOrder(val label: String, val apiKey: String) {
    DOWNLOADS("Downloads", "downloads"),
    TRENDING("Trending", "trendingScore"),
    LIKES("Likes", "likes"),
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
    val paramBillions: Float? = null,
    val paramLabel: String? = null,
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
