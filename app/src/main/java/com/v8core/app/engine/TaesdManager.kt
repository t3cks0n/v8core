package com.v8core.app.engine

import android.content.Context
import android.util.Log
import com.v8core.app.hf.HfHubClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Manages the lightweight TAESD 1.3 decoder (~4.9 MB) for ~100x faster CPU VAE decode
 * with `stable-diffusion.cpp` (`--taesd`).
 */
class TaesdManager(
    context: Context,
    private val client: HfHubClient
) {
    val auxDir: File = File(context.filesDir, "sd_aux").apply { mkdirs() }
    val taesdFile: File = File(auxDir, TAESD_FILE_NAME)

    fun isInstalled(): Boolean = taesdFile.exists() && taesdFile.length() > MIN_VALID_BYTES

    fun installedPath(): String? = if (isInstalled()) taesdFile.absolutePath else null

    /**
     * Resolves TAESD path: prefers app-downloaded `filesDir/sd_aux/taesd_decoder.safetensors`,
     * falling back to any user-placed `*taesd*.safetensors` inside provided roots.
     */
    fun resolveTaesdPath(extraSearchRoots: List<File> = emptyList()): String? {
        installedPath()?.let { return it }
        for (root in extraSearchRoots) {
            if (!root.exists() || !root.isDirectory) continue
            val match = root.walkTopDown()
                .maxDepth(4)
                .firstOrNull { f ->
                    f.isFile &&
                        f.name.contains("taesd", ignoreCase = true) &&
                        f.name.endsWith(".safetensors", ignoreCase = true) &&
                        f.length() > MIN_VALID_BYTES
                }
            if (match != null) return match.absolutePath
        }
        return null
    }

    suspend fun download(
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            auxDir.mkdirs()
            val partFile = File(auxDir, "$TAESD_FILE_NAME.part")
            val conn = client.openDownloadConnection(TAESD_URL)
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IOException("TAESD download HTTP $code")
                }
                val total = conn.contentLengthLong.coerceAtLeast(EXPECTED_BYTES_FALLBACK)
                var done = 0L
                val buf = ByteArray(32 * 1024)
                var lastEmitNs = 0L

                conn.inputStream.use { inp ->
                    FileOutputStream(partFile, false).use { out ->
                        while (true) {
                            val n = inp.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            done += n
                            val now = System.nanoTime()
                            if (now - lastEmitNs >= 150_000_000L) {
                                lastEmitNs = now
                                onProgress(done, total)
                            }
                        }
                    }
                }
                onProgress(done, maxOf(done, total))
                if (done < MIN_VALID_BYTES) {
                    partFile.delete()
                    throw IOException("TAESD file too small ($done bytes)")
                }
                if (taesdFile.exists()) taesdFile.delete()
                if (!partFile.renameTo(taesdFile)) {
                    partFile.copyTo(taesdFile, overwrite = true)
                    partFile.delete()
                }
                Log.i(TAG, "Downloaded TAESD -> ${taesdFile.absolutePath} (${taesdFile.length()} B)")
                taesdFile
            } finally {
                conn.disconnect()
            }
        }
    }

    companion object {
        private const val TAG = "v8core_taesd"
        const val TAESD_FILE_NAME = "taesd.safetensors"
        const val TAESD_URL = "https://huggingface.co/madebyollin/taesd/resolve/main/diffusion_pytorch_model.safetensors"
        private const val MIN_VALID_BYTES = 8L * 1024L * 1024L
        private const val EXPECTED_BYTES_FALLBACK = 9_793_292L
    }
}
