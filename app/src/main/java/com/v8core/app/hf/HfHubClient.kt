package com.v8core.app.hf

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

class HfHubClient(
    private val endpointProvider: () -> String = { "https://huggingface.co" },
    private val tokenProvider: () -> String = { "" },
) {
    companion object {
        private const val USER_AGENT = "v8core-android/1.0"
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 25_000
        private const val MAX_TREE_PAGES = 10
        private const val README_RANGE_END = 16_383L
        private val SKIP_FILES = setOf(".gitattributes", ".gitignore", "README.md", "LICENSE", "LICENSE.txt")
        private val QUANT_REGEX = Regex(
            "(?<![A-Za-z0-9])(IQ[1-4]_[A-Z0-9_]+|Q[2-8]_[0-9A-Z_]+|FP16|F16|BF16|FP32|INT4|INT8)(?![A-Za-z0-9])",
            RegexOption.IGNORE_CASE
        )
        private val YAML_FRONTMATTER_REGEX = Regex("\\A---\\s*\\r?\\n[\\s\\S]*?\\r?\\n---\\s*\\r?\\n?")
        private val MD_BADGE_LINK_REGEX = Regex("\\[!\\[[^]]*]\\([^)]*\\)]\\([^)]*\\)")
        private val MD_IMAGE_REGEX = Regex("!\\[[^]]*]\\([^)]*\\)")
        private val HTML_TAG_REGEX = Regex("<[^>]+>")
        private val MD_LINK_REGEX = Regex("\\[([^]]+)]\\([^)]*\\)")
        private val MOE_PARAM_REGEX = Regex("""(?<![A-Za-z0-9])(\d+(?:\.\d+)?)B[-_]A\d+(?:\.\d+)?B(?![A-Za-z0-9])""", RegexOption.IGNORE_CASE)
        private val E_PARAM_REGEX = Regex("""(?<![A-Za-z0-9])E(\d+(?:\.\d+)?)B(?![A-Za-z0-9])""", RegexOption.IGNORE_CASE)
        private val B_PARAM_REGEX = Regex("""(?<![A-Za-z0-9])(\d+(?:\.\d+)?)B(?![A-Za-z0-9])""", RegexOption.IGNORE_CASE)
        private val M_PARAM_REGEX = Regex("""(?<![A-Za-z0-9])(\d{2,4})M(?![A-Za-z0-9])""", RegexOption.IGNORE_CASE)

        fun parseParamSizeFromName(repoId: String): Pair<Float, String>? {
            val target = repoId.substringAfter("/", repoId)
            MOE_PARAM_REGEX.find(target)?.let { m ->
                val total = m.groupValues[1].toFloatOrNull() ?: return@let
                return total to m.value.uppercase(Locale.US)
            }
            E_PARAM_REGEX.find(target)?.let { m ->
                val b = m.groupValues[1].toFloatOrNull() ?: return@let
                return b to "E${m.groupValues[1]}B"
            }
            B_PARAM_REGEX.find(target)?.let { m ->
                val b = m.groupValues[1].toFloatOrNull() ?: return@let
                if (b in 0.05f..1000f) {
                    return b to "${m.groupValues[1]}B"
                }
            }
            M_PARAM_REGEX.find(target)?.let { m ->
                val mb = m.groupValues[1].toFloatOrNull() ?: return@let
                if (mb in 10f..999f) {
                    return (mb / 1000f) to "${m.groupValues[1]}M"
                }
            }
            return null
        }

        fun matchesParamFilter(billions: Float?, filter: HfParamFilter): Boolean {
            if (filter == HfParamFilter.ANY) return true
            if (billions == null) return false
            val minOk = filter.minB == null || billions >= filter.minB
            val maxOk = filter.maxB == null || billions <= filter.maxB
            return minOk && maxOk
        }

        fun buildSearchQueryParams(
            category: HfBrowseCategory,
            query: String,
            paramFilter: HfParamFilter,
            sortOrder: HfSortOrder,
            limit: Int
        ): String {
            val trimmed = query.trim()
            val effectiveLimit = if (category == HfBrowseCategory.MNN && paramFilter != HfParamFilter.ANY) {
                maxOf(limit, 100)
            } else {
                limit
            }
            val params = mutableListOf("sort=${sortOrder.apiKey}")
            if (sortOrder == HfSortOrder.DOWNLOADS || sortOrder == HfSortOrder.LIKES) {
                params += "direction=-1"
            }
            params += "limit=$effectiveLimit"
            when (category) {
                HfBrowseCategory.MNN -> {
                    if (trimmed.isNotBlank()) {
                        params += "search=${URLEncoder.encode("$trimmed MNN", "UTF-8")}"
                    } else {
                        params += "author=taobao-mnn"
                    }
                }
                HfBrowseCategory.GGUF_LLM -> {
                    params += "filter=gguf"
                    params += "pipeline_tag=text-generation"
                    if (paramFilter.apiParam != null) {
                        params += "num_parameters=${URLEncoder.encode(paramFilter.apiParam, "UTF-8")}"
                    }
                    if (trimmed.isNotBlank()) {
                        params += "search=${URLEncoder.encode(trimmed, "UTF-8")}"
                    }
                }
                HfBrowseCategory.SD_IMAGE -> {
                    params += "pipeline_tag=text-to-image"
                    val q = if (trimmed.isNotBlank()) trimmed else "lcm"
                    params += "search=${URLEncoder.encode(q, "UTF-8")}"
                }
                HfBrowseCategory.ALL -> {
                    if (paramFilter.apiParam != null) {
                        params += "num_parameters=${URLEncoder.encode(paramFilter.apiParam, "UTF-8")}"
                    }
                    if (trimmed.isNotBlank()) {
                        params += "search=${URLEncoder.encode(trimmed, "UTF-8")}"
                    }
                }
            }
            return params.joinToString("&")
        }

        fun formatCompactCount(n: Long): String = when {
            n >= 1_000_000L -> String.format(Locale.US, "%.1fM", n / 1_000_000.0)
            n >= 1_000L -> String.format(Locale.US, "%.1fk", n / 1_000.0)
            else -> n.coerceAtLeast(0L).toString()
        }

        fun formatFileSize(bytes: Long): String = when {
            bytes >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
            bytes >= 1024L * 1024L -> String.format(Locale.US, "%.0f MB", bytes / (1024.0 * 1024.0))
            bytes >= 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
            else -> "$bytes B"
        }

        fun parseQuantTag(path: String): String? {
            val fileName = path.substringAfterLast("/")
            return QUANT_REGEX.find(fileName)?.groupValues?.getOrNull(1)?.uppercase(Locale.US)
        }

        fun detectFormatTag(path: String): String {
            val lower = path.substringAfterLast("/").lowercase(Locale.US)
            return when {
                lower.contains("mmproj") && lower.endsWith(".gguf") -> "MMPROJ"
                lower.endsWith(".gguf") -> "GGUF"
                lower.endsWith(".safetensors") -> "SAFETENSORS"
                lower.endsWith(".ckpt") -> "CKPT"
                lower.endsWith(".mnn") -> "MNN"
                else -> "OTHER"
            }
        }

        fun isSelectableWeight(path: String): Boolean {
            val lower = path.substringAfterLast("/").lowercase(Locale.US)
            return lower.endsWith(".gguf") || lower.endsWith(".safetensors") || lower.endsWith(".ckpt")
        }

        fun stripReadmeToSummary(raw: String, maxChars: Int = 900): String {
            if (raw.isBlank()) return ""
            var text = raw.replace("\r\n", "\n")
            text = YAML_FRONTMATTER_REGEX.replace(text, "")
            text = MD_BADGE_LINK_REGEX.replace(text, "")
            text = MD_IMAGE_REGEX.replace(text, "")
            text = HTML_TAG_REGEX.replace(text, " ")
            text = MD_LINK_REGEX.replace(text, "$1")
            // Clean markdown headings and code fences to compact readable prose
            val lines = text.lines().mapNotNull { rawLine ->
                val line = rawLine.trim()
                when {
                    line.isEmpty() -> ""
                    line.startsWith("```") -> null
                    line.startsWith("|") && line.contains("---") -> null
                    line.startsWith("#") -> line.trimStart('#', ' ')
                    else -> line
                }
            }
            val collapsed = lines.joinToString("\n")
                .replace(Regex("[ \t]{2,}"), " ")
                .replace(Regex("\n{3,}"), "\n\n")
                .trim()
            return if (collapsed.length > maxChars) {
                collapsed.take(maxChars).substringBeforeLast(" ").trimEnd() + "…"
            } else {
                collapsed
            }
        }

        fun encodeRepoPath(path: String): String =
            path.split("/").joinToString("/") { seg ->
                URLEncoder.encode(seg, "UTF-8").replace("+", "%20")
            }

        fun parseNextLink(linkHeader: String?): String? {
            if (linkHeader.isNullOrBlank()) return null
            for (part in linkHeader.split(",")) {
                if (part.contains("rel=\"next\"") || part.contains("rel=next")) {
                    val start = part.indexOf('<')
                    val end = part.indexOf('>', start + 1)
                    if (start >= 0 && end > start) return part.substring(start + 1, end).trim()
                }
            }
            return null
        }

        fun parseRepoSummaries(jsonText: String): List<HfRepoSummary> {
            val arr = JSONArray(jsonText)
            val out = ArrayList<HfRepoSummary>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").ifBlank { obj.optString("modelId") }
                if (id.isBlank()) continue
                val author = id.substringBefore("/", "")
                val name = id.substringAfter("/", id)
                val pipeline = obj.optString("pipeline_tag", "")
                val lower = id.lowercase(Locale.US)
                val tags = mutableListOf<String>()
                obj.optJSONArray("tags")?.let { tArr ->
                    for (t in 0 until tArr.length()) {
                        tags += tArr.optString(t).lowercase(Locale.US)
                    }
                }
                val isDiff = pipeline.contains("image", true) ||
                    lower.contains("diffusion") ||
                    lower.contains("sana") ||
                    lower.contains("sd15") ||
                    lower.contains("sdxl") ||
                    lower.contains("dreamshaper") ||
                    lower.contains("flux") ||
                    lower.contains("lcm")
                val hasMnn = lower.contains("mnn") || author.equals("taobao-mnn", ignoreCase = true)
                val hasGguf = lower.contains("gguf") || "gguf" in tags
                val formatHint = when {
                    hasMnn && isDiff -> "MNN SD"
                    hasMnn -> "MNN"
                    hasGguf -> "GGUF"
                    isDiff -> "SD"
                    else -> "HF"
                }
                val gatedRaw = obj.opt("gated")
                val isGated = (gatedRaw is Boolean && gatedRaw) ||
                    (gatedRaw is String && gatedRaw.isNotBlank() && gatedRaw != "false")
                val parsedParam = parseParamSizeFromName(id) ?: run {
                    val totalParams = obj.optJSONObject("safetensors")?.optLong("total", 0L)?.takeIf { it > 0L }
                        ?: obj.optJSONObject("gguf")?.optLong("total", 0L)?.takeIf { it > 0L }
                    if (totalParams != null && totalParams >= 50_000_000L) {
                        val b = totalParams / 1_000_000_000f
                        b to if (b >= 1f) String.format(Locale.US, "%.1fB", b).replace(".0B", "B") else "${(b * 1000).toInt()}M"
                    } else {
                        null
                    }
                }
                out += HfRepoSummary(
                    repoId = id,
                    author = author,
                    name = name,
                    downloads = obj.optLong("downloads", 0L),
                    likes = obj.optInt("likes", 0),
                    pipelineTag = pipeline,
                    lastModified = obj.optString("lastModified", "").take(10),
                    isGated = isGated,
                    isDiffusionHint = isDiff,
                    formatHint = formatHint,
                    paramBillions = parsedParam?.first,
                    paramLabel = parsedParam?.second,
                )
            }
            return out
        }

        fun parseRepoTree(repoId: String, jsonText: String): HfRepoTree =
            buildRepoTree(repoId, parseTreePage(jsonText))

        fun parseTreePage(jsonText: String): List<HfFileEntry> {
            val arr = JSONArray(jsonText)
            val files = ArrayList<HfFileEntry>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                if (obj.optString("type") != "file") continue
                val path = obj.optString("path")
                if (path.isBlank()) continue
                val fileName = path.substringAfterLast("/")
                if (fileName in SKIP_FILES || fileName.startsWith(".")) continue
                val lfsObj = obj.optJSONObject("lfs")
                val size = lfsObj?.optLong("size", 0L)?.takeIf { it > 0L }
                    ?: obj.optLong("size", 0L)
                files += HfFileEntry(
                    path = path,
                    sizeBytes = size,
                    quantTag = parseQuantTag(path),
                    formatTag = detectFormatTag(path),
                    isSelectableWeight = isSelectableWeight(path),
                )
            }
            return files
        }

        fun buildRepoTree(repoId: String, rawFiles: List<HfFileEntry>): HfRepoTree {
            val dedup = LinkedHashMap<String, HfFileEntry>()
            rawFiles.forEach { entry ->
                dedup[entry.path] = entry.copy(
                    quantTag = entry.quantTag ?: parseQuantTag(entry.path),
                    formatTag = if (entry.formatTag == "OTHER") detectFormatTag(entry.path) else entry.formatTag,
                    isSelectableWeight = entry.isSelectableWeight || isSelectableWeight(entry.path),
                )
            }
            val files = dedup.values.sortedBy { it.path }

            var hasConfigJson = false
            var hasMnn = false
            var hasUnetOrTransformer = false
            var hasVaeDecoder = false
            var hasGguf = false
            var hasSafetensorsOrCkpt = false
            for (entry in files) {
                val lower = entry.path.substringAfterLast("/").lowercase(Locale.US)
                if (lower == "config.json") hasConfigJson = true
                if (lower.endsWith(".mnn")) hasMnn = true
                if (lower == "unet.mnn" || lower == "transformer.mnn") hasUnetOrTransformer = true
                if (lower == "vae_decoder.mnn") hasVaeDecoder = true
                if (lower.endsWith(".gguf")) hasGguf = true
                if (lower.endsWith(".safetensors") || lower.endsWith(".ckpt")) hasSafetensorsOrCkpt = true
            }
            val isDiff = hasUnetOrTransformer && hasVaeDecoder
            val isLlm = !isDiff && hasConfigJson && hasMnn
            val lowerId = repoId.lowercase(Locale.US)
            val isSdHint = lowerId.contains("diffusion") ||
                lowerId.contains("sd-") ||
                lowerId.contains("sd15") ||
                lowerId.contains("sdxl") ||
                lowerId.contains("lcm") ||
                lowerId.contains("dreamshaper") ||
                lowerId.contains("flux") ||
                lowerId.contains("hassaku") ||
                lowerId.contains("pony") ||
                lowerId.contains("animagine")
            val repoKind = when {
                isDiff -> HfRepoKind.MNN_DIFFUSION
                isLlm -> HfRepoKind.MNN_LLM
                hasSafetensorsOrCkpt && isSdHint -> HfRepoKind.SD_CHECKPOINT
                hasGguf && isSdHint -> HfRepoKind.SD_CHECKPOINT
                hasGguf -> HfRepoKind.GGUF_LLM
                hasSafetensorsOrCkpt -> HfRepoKind.SD_CHECKPOINT
                else -> HfRepoKind.MIXED
            }
            return HfRepoTree(
                repoId = repoId,
                files = files,
                totalBytes = files.sumOf { it.sizeBytes },
                isMnnLlm = isLlm,
                isMnnDiffusion = isDiff,
                isGgufOnly = !isLlm && !isDiff && hasGguf,
                repoKind = repoKind,
            )
        }
    }

    suspend fun searchModels(
        category: HfBrowseCategory,
        query: String,
        paramFilter: HfParamFilter = HfParamFilter.UNDER_4B,
        sortOrder: HfSortOrder = HfSortOrder.DOWNLOADS,
        limit: Int = 35,
    ): List<HfRepoSummary> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.contains("/") && !trimmed.contains(" ")) {
            val single = fetchSingleModel(trimmed)
            return@withContext if (single != null) listOf(single) else emptyList()
        }

        val base = endpointProvider().trimEnd('/')
        val qs = buildSearchQueryParams(category, trimmed, paramFilter, sortOrder, limit)
        val body = httpGetWithHeaders("$base/api/models?$qs").first
        val parsed = parseRepoSummaries(body)

        val filtered = when {
            category == HfBrowseCategory.SD_IMAGE -> parsed
            paramFilter == HfParamFilter.ANY -> parsed
            category == HfBrowseCategory.MNN -> parsed.filter { repo ->
                matchesParamFilter(repo.paramBillions, paramFilter)
            }
            else -> parsed.filter { repo ->
                // Filter out MoE / mis-indexed repos whose name explicitly exceeds maxB or falls below minB.
                if (repo.paramBillions != null) {
                    matchesParamFilter(repo.paramBillions, paramFilter)
                } else {
                    true
                }
            }
        }

        if (category == HfBrowseCategory.SD_IMAGE && trimmed.isBlank()) {
            val extra = runCatching {
                httpGetWithHeaders("$base/api/models?search=stable-diffusion-v1-5&sort=${sortOrder.apiKey}&limit=10").first
            }.getOrNull()
            val merged = LinkedHashMap<String, HfRepoSummary>()
            filtered.forEach { merged[it.repoId] = it }
            if (extra != null) {
                parseRepoSummaries(extra).forEach { merged.putIfAbsent(it.repoId, it) }
            }
            return@withContext merged.values.toList()
        }
        filtered
    }

    suspend fun fetchRepoDetail(repoId: String): HfRepoDetail = withContext(Dispatchers.IO) {
        val base = endpointProvider().trimEnd('/')
        val metaBody = httpGetWithHeaders("$base/api/models/$repoId").first
        val obj = JSONObject(metaBody)
        val tree = fetchRepoTree(repoId)

        val tags = mutableListOf<String>()
        var license = ""
        var baseModel = ""
        obj.optJSONArray("tags")?.let { arr ->
            for (i in 0 until arr.length()) {
                val t = arr.optString(i)
                if (t.startsWith("license:")) {
                    license = t.removePrefix("license:")
                } else if (t.startsWith("base_model:")) {
                    baseModel = t.removePrefix("base_model:")
                } else if (t.isNotBlank() && !t.contains(":")) {
                    tags += t
                }
            }
        }
        if (license.isBlank()) {
            obj.optJSONObject("cardData")?.optString("license")?.takeIf { it.isNotBlank() }?.let { license = it }
        }
        val rawReadme = runCatching { fetchReadmeSnippet(repoId) }.getOrDefault("")
        val summary = stripReadmeToSummary(rawReadme).ifBlank {
            buildFallbackSummary(tags, baseModel, obj.optString("pipeline_tag", ""), tree.repoKind)
        }
        HfRepoDetail(
            repoId = repoId,
            summary = summary,
            tags = tags.distinct().take(8),
            license = license,
            baseModel = baseModel,
            pipelineTag = obj.optString("pipeline_tag", ""),
            downloads = obj.optLong("downloads", 0L),
            likes = obj.optInt("likes", 0),
            lastModified = obj.optString("lastModified", "").take(10),
            tree = tree,
        )
    }

    private fun buildFallbackSummary(
        tags: List<String>,
        baseModel: String,
        pipeline: String,
        kind: HfRepoKind,
    ): String = buildString {
        append("${kind.label} repository")
        if (pipeline.isNotBlank()) append(" ($pipeline)")
        append('.')
        if (baseModel.isNotBlank()) append(" Base model: $baseModel.")
        if (tags.isNotEmpty()) append(" Tags: ${tags.take(6).joinToString(", ")}.")
    }

    private fun fetchReadmeSnippet(repoId: String): String {
        val url = buildResolveUrl(repoId, "README.md")
        val conn = openDownloadConnection(url, rangeStart = 0L, rangeEnd = README_RANGE_END)
        try {
            val code = conn.responseCode
            if (code !in 200..299 && code != 206) return ""
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchSingleModel(repoId: String): HfRepoSummary? {
        val base = endpointProvider().trimEnd('/')
        val body = runCatching { httpGetWithHeaders("$base/api/models/$repoId").first }.getOrNull() ?: return null
        return parseRepoSummaries("[$body]").firstOrNull()
    }

    suspend fun fetchRepoTree(repoId: String): HfRepoTree = withContext(Dispatchers.IO) {
        val base = endpointProvider().trimEnd('/')
        var nextUrl: String? = "$base/api/models/$repoId/tree/main?recursive=true"
        val allFiles = ArrayList<HfFileEntry>()
        var pages = 0
        while (nextUrl != null && pages < MAX_TREE_PAGES) {
            val (body, linkHeader) = httpGetWithHeaders(nextUrl)
            allFiles += parseTreePage(body)
            nextUrl = parseNextLink(linkHeader)
            pages++
        }
        buildRepoTree(repoId, allFiles)
    }

    fun buildResolveUrl(repoId: String, filePath: String): String {
        val base = endpointProvider().trimEnd('/')
        return "$base/$repoId/resolve/main/${encodeRepoPath(filePath)}"
    }

    /**
     * Manual redirect follower: strips Authorization whenever redirecting off the
     * HF origin host (e.g. to Xet bridge cas-bridge.xethub.hf.co or CDN hosts) to
     * prevent token leaks and cross-host auth failures, while keeping Range intact.
     */
    fun openDownloadConnection(
        initialUrl: String,
        rangeStart: Long = 0L,
        rangeEnd: Long? = null,
    ): HttpURLConnection {
        val token = tokenProvider().trim()
        val originHost = URI(initialUrl).host
        var currentUrl = initialUrl
        repeat(8) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("User-Agent", USER_AGENT)
                val targetHost = URI(currentUrl).host
                if (token.isNotEmpty() && targetHost.equals(originHost, ignoreCase = true)) {
                    setRequestProperty("Authorization", "Bearer $token")
                }
                when {
                    rangeEnd != null && rangeEnd >= rangeStart -> setRequestProperty("Range", "bytes=$rangeStart-$rangeEnd")
                    rangeStart > 0L -> setRequestProperty("Range", "bytes=$rangeStart-")
                }
            }
            val code = conn.responseCode
            if (code in 301..308 && code != 304) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) throw IOException("Redirect without Location ($code)")
                currentUrl = URI(currentUrl).resolve(loc).toString()
            } else {
                return conn
            }
        }
        throw IOException("Too many redirects for $initialUrl")
    }

    private fun httpGetWithHeaders(url: String): Pair<String, String?> {
        val conn = openDownloadConnection(url)
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.let { BufferedReader(InputStreamReader(it)).use(BufferedReader::readText) }.orEmpty()
            if (code !in 200..299) {
                val msg = runCatching { JSONObject(text).optString("error") }.getOrNull().orEmpty()
                throw IOException("HF HTTP $code${if (msg.isNotBlank()) ": $msg" else ""}")
            }
            return text to conn.getHeaderField("Link")
        } finally {
            conn.disconnect()
        }
    }
}
