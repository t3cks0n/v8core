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

class HfHubClient(
    private val endpointProvider: () -> String = { "https://huggingface.co" },
    private val tokenProvider: () -> String = { "" },
) {
    companion object {
        private const val USER_AGENT = "v8core-android/1.0"
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 25_000
        private const val MAX_TREE_PAGES = 10
        private val SKIP_FILES = setOf(".gitattributes", ".gitignore", "README.md", "LICENSE", "LICENSE.txt")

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
                val lower = id.lowercase()
                val isDiff = pipeline.contains("image", true) ||
                    lower.contains("diffusion") ||
                    lower.contains("sana") ||
                    lower.contains("sd15") ||
                    lower.contains("flux")
                val gatedRaw = obj.opt("gated")
                val isGated = (gatedRaw is Boolean && gatedRaw) ||
                    (gatedRaw is String && gatedRaw.isNotBlank() && gatedRaw != "false")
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
                files += HfFileEntry(path = path, sizeBytes = size)
            }
            return files
        }

        fun buildRepoTree(repoId: String, rawFiles: List<HfFileEntry>): HfRepoTree {
            val dedup = LinkedHashMap<String, HfFileEntry>()
            rawFiles.forEach { dedup[it.path] = it }
            val files = dedup.values.sortedBy { it.path }

            var hasConfigJson = false
            var hasMnn = false
            var hasUnetOrTransformer = false
            var hasVaeDecoder = false
            var hasGguf = false
            for (entry in files) {
                val lower = entry.path.substringAfterLast("/").lowercase()
                if (lower == "config.json") hasConfigJson = true
                if (lower.endsWith(".mnn")) hasMnn = true
                if (lower == "unet.mnn" || lower == "transformer.mnn") hasUnetOrTransformer = true
                if (lower == "vae_decoder.mnn") hasVaeDecoder = true
                if (lower.endsWith(".gguf")) hasGguf = true
            }
            val isDiff = hasUnetOrTransformer && hasVaeDecoder
            val isLlm = !isDiff && hasConfigJson && hasMnn
            return HfRepoTree(
                repoId = repoId,
                files = files,
                totalBytes = files.sumOf { it.sizeBytes },
                isMnnLlm = isLlm,
                isMnnDiffusion = isDiff,
                isGgufOnly = !isLlm && !isDiff && hasGguf,
            )
        }
    }

    suspend fun searchModels(
        category: HfBrowseCategory,
        query: String,
        limit: Int = 35,
    ): List<HfRepoSummary> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.contains("/") && !trimmed.contains(" ")) {
            val single = fetchSingleModel(trimmed)
            return@withContext if (single != null) listOf(single) else emptyList()
        }

        val base = endpointProvider().trimEnd('/')
        val params = mutableListOf("sort=downloads", "direction=-1", "limit=$limit")
        when (category) {
            HfBrowseCategory.OFFICIAL_MNN -> {
                params += "author=taobao-mnn"
                if (trimmed.isNotBlank()) params += "search=${URLEncoder.encode(trimmed, "UTF-8")}"
            }
            HfBrowseCategory.DIFFUSION -> {
                params += "author=taobao-mnn"
                val q = if (trimmed.isNotBlank()) trimmed else "diffusion"
                params += "search=${URLEncoder.encode(q, "UTF-8")}"
            }
            HfBrowseCategory.COMMUNITY_MNN -> {
                val q = if (trimmed.isNotBlank()) "$trimmed MNN" else "MNN"
                params += "search=${URLEncoder.encode(q, "UTF-8")}"
            }
        }
        val body = httpGetWithHeaders("$base/api/models?${params.joinToString("&")}").first
        val parsed = parseRepoSummaries(body)

        if (category == HfBrowseCategory.DIFFUSION && trimmed.isBlank()) {
            val sanaBody = runCatching {
                httpGetWithHeaders("$base/api/models?author=taobao-mnn&search=Sana&limit=10").first
            }.getOrNull()
            val merged = LinkedHashMap<String, HfRepoSummary>()
            parsed.forEach { merged[it.repoId] = it }
            if (sanaBody != null) {
                parseRepoSummaries(sanaBody).forEach { merged.putIfAbsent(it.repoId, it) }
            }
            return@withContext merged.values.toList()
        }
        parsed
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
                if (rangeStart > 0L) {
                    setRequestProperty("Range", "bytes=$rangeStart-")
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
