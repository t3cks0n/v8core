package com.v8core.app.hf

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

class HfDownloadManager(
    private val context: Context,
    private val client: HfHubClient,
    private val scope: CoroutineScope,
    private val onDownloadCompleted: (File) -> Unit = {},
) {
    private val _downloads = MutableStateFlow<Map<String, HfDownloadState>>(emptyMap())
    val downloads: StateFlow<Map<String, HfDownloadState>> = _downloads.asStateFlow()

    private val jobs = ConcurrentHashMap<String, Job>()
    private val pauseFlags = ConcurrentHashMap<String, Boolean>()
    private val cancelFlags = ConcurrentHashMap<String, Boolean>()
    private val cachedTrees = ConcurrentHashMap<String, HfRepoTree>()
    private val cachedRoots = ConcurrentHashMap<String, File>()
    private val cachedSingleMode = ConcurrentHashMap<String, Boolean>()

    fun startSelectedFilesDownload(
        repoId: String,
        files: List<HfFileEntry>,
        destDir: File,
        singleFileMode: Boolean,
    ) {
        if (files.isEmpty()) return
        val subsetTree = HfRepoTree(
            repoId = repoId,
            files = files,
            totalBytes = files.sumOf { it.sizeBytes },
            isMnnLlm = false,
            isMnnDiffusion = false,
            isGgufOnly = singleFileMode,
        )
        if (!singleFileMode) {
            startDownload(subsetTree, destDir)
            return
        }
        if (jobs[repoId]?.isActive == true) return
        cachedTrees[repoId] = subsetTree
        cachedRoots[repoId] = destDir
        cachedSingleMode[repoId] = true
        pauseFlags[repoId] = false
        cancelFlags[repoId] = false
        destDir.mkdirs()

        val totalBytes = subsetTree.totalBytes.coerceAtLeast(0L)
        updateState(
            HfDownloadState(
                repoId = repoId,
                status = HfDownloadStatus.QUEUED,
                totalFiles = files.size,
                totalBytes = totalBytes,
                destinationPath = destDir.absolutePath,
            )
        )
        ensureServiceRunning()

        val job = scope.launch(Dispatchers.IO) {
            try {
                var baseCompletedBytes = 0L
                val buffer = ByteArray(64 * 1024)
                var emaSpeed = 0.0
                var lastUiNs = 0L
                var lastSampleNs: Long
                var lastSampleBytes: Long

                for ((idx, entry) in files.withIndex()) {
                    checkFlags(repoId)
                    val safeName = entry.path.substringAfterLast("/").replace(Regex("[^A-Za-z0-9._-]"), "_")
                    val targetFile = File(destDir, safeName)
                    val partFile = File(destDir, "$safeName.part")

                    if (targetFile.exists() && (entry.sizeBytes <= 0L || targetFile.length() == entry.sizeBytes)) {
                        baseCompletedBytes += targetFile.length()
                        continue
                    }

                    var existingBytes = if (partFile.exists()) partFile.length() else 0L
                    val url = client.buildResolveUrl(repoId, entry.path)
                    val conn = client.openDownloadConnection(url, rangeStart = existingBytes)
                    try {
                        val code = conn.responseCode
                        val append = when (code) {
                            206 -> existingBytes > 0L
                            200 -> {
                                existingBytes = 0L
                                false
                            }
                            else -> throw IOException("HTTP $code for ${entry.path}")
                        }
                        var fileBytes = existingBytes
                        lastSampleNs = System.nanoTime()
                        lastSampleBytes = baseCompletedBytes + fileBytes

                        updateState(
                            HfDownloadState(
                                repoId = repoId,
                                status = HfDownloadStatus.DOWNLOADING,
                                currentFile = safeName,
                                fileIndex = idx + 1,
                                totalFiles = files.size,
                                downloadedBytes = baseCompletedBytes + fileBytes,
                                totalBytes = totalBytes,
                                bytesPerSec = emaSpeed.toLong(),
                                etaSeconds = computeEta(totalBytes, baseCompletedBytes + fileBytes, emaSpeed),
                                destinationPath = targetFile.absolutePath,
                            )
                        )

                        conn.inputStream.use { input ->
                            FileOutputStream(partFile, append).use { output ->
                                while (isActive) {
                                    checkFlags(repoId)
                                    val read = input.read(buffer)
                                    if (read <= 0) break
                                    output.write(buffer, 0, read)
                                    fileBytes += read

                                    val nowNs = System.nanoTime()
                                    if (nowNs - lastUiNs >= 250_000_000L) {
                                        val downloadedNow = baseCompletedBytes + fileBytes
                                        val dtSec = ((nowNs - lastSampleNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                                        val instSpeed = ((downloadedNow - lastSampleBytes).coerceAtLeast(0L)) / dtSec
                                        emaSpeed = if (emaSpeed <= 0.0) instSpeed else (emaSpeed * 0.7 + instSpeed * 0.3)
                                        lastSampleNs = nowNs
                                        lastSampleBytes = downloadedNow
                                        lastUiNs = nowNs
                                        updateState(
                                            HfDownloadState(
                                                repoId = repoId,
                                                status = HfDownloadStatus.DOWNLOADING,
                                                currentFile = safeName,
                                                fileIndex = idx + 1,
                                                totalFiles = files.size,
                                                downloadedBytes = downloadedNow,
                                                totalBytes = totalBytes,
                                                bytesPerSec = emaSpeed.toLong(),
                                                etaSeconds = computeEta(totalBytes, downloadedNow, emaSpeed),
                                                destinationPath = targetFile.absolutePath,
                                            )
                                        )
                                    }
                                }
                            }
                        }

                        checkFlags(repoId)
                        if (targetFile.exists()) targetFile.delete()
                        if (!partFile.renameTo(targetFile)) {
                            partFile.copyTo(targetFile, overwrite = true)
                            partFile.delete()
                        }
                        baseCompletedBytes += targetFile.length()
                        onDownloadCompleted(targetFile)
                    } finally {
                        conn.disconnect()
                    }
                }

                updateState(
                    HfDownloadState(
                        repoId = repoId,
                        status = HfDownloadStatus.COMPLETED,
                        fileIndex = files.size,
                        totalFiles = files.size,
                        downloadedBytes = totalBytes.coerceAtLeast(baseCompletedBytes),
                        totalBytes = totalBytes.coerceAtLeast(baseCompletedBytes),
                        destinationPath = destDir.absolutePath,
                    )
                )
                Log.i(TAG, "Downloaded ${files.size} selected file(s) from $repoId -> ${destDir.absolutePath}")
            } catch (_: CancellationException) {
                if (cancelFlags[repoId] == true) {
                    files.forEach { e ->
                        val sn = e.path.substringAfterLast("/").replace(Regex("[^A-Za-z0-9._-]"), "_")
                        File(destDir, "$sn.part").delete()
                    }
                    updateState(HfDownloadState(repoId = repoId, status = HfDownloadStatus.CANCELLED))
                } else {
                    val prev = _downloads.value[repoId]
                    updateState(
                        (prev ?: HfDownloadState(repoId, HfDownloadStatus.PAUSED)).copy(
                            status = HfDownloadStatus.PAUSED,
                            bytesPerSec = 0L,
                            etaSeconds = -1L,
                        )
                    )
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Selected download failed for $repoId: ${t.message}", t)
                val prev = _downloads.value[repoId]
                updateState(
                    (prev ?: HfDownloadState(repoId, HfDownloadStatus.FAILED)).copy(
                        status = HfDownloadStatus.FAILED,
                        bytesPerSec = 0L,
                        etaSeconds = -1L,
                        error = t.message ?: "Download failed",
                    )
                )
            } finally {
                jobs.remove(repoId)
            }
        }
        jobs[repoId] = job
    }

    fun startDownload(tree: HfRepoTree, destRoot: File) {
        if (jobs[tree.repoId]?.isActive == true) return
        cachedTrees[tree.repoId] = tree
        cachedRoots[tree.repoId] = destRoot
        cachedSingleMode[tree.repoId] = false
        pauseFlags[tree.repoId] = false
        cancelFlags[tree.repoId] = false

        val safeName = safeFolderName(tree.repoId)
        val finalDir = File(destRoot, safeName)
        val stagingDir = File(destRoot, "$safeName.downloading")
        destRoot.mkdirs()

        updateState(
            HfDownloadState(
                repoId = tree.repoId,
                status = HfDownloadStatus.QUEUED,
                totalFiles = tree.files.size,
                totalBytes = tree.totalBytes,
                destinationPath = finalDir.absolutePath,
            )
        )
        ensureServiceRunning()

        val job = scope.launch(Dispatchers.IO) {
            try {
                stagingDir.mkdirs()
                var baseCompletedBytes = 0L
                val totalBytes = tree.totalBytes.coerceAtLeast(
                    tree.files.sumOf { it.sizeBytes }.coerceAtLeast(0L)
                )
                val buffer = ByteArray(64 * 1024)
                var emaSpeed = 0.0
                var lastUiNs = 0L
                var lastSampleNs = System.nanoTime()
                var lastSampleBytes = 0L

                for ((idx, entry) in tree.files.withIndex()) {
                    checkFlags(tree.repoId)
                    val targetFile = File(stagingDir, entry.path)
                    targetFile.parentFile?.mkdirs()
                    val partFile = File(stagingDir, "${entry.path}.part")

                    // Skip already finished file in staging dir
                    if (targetFile.exists() && (entry.sizeBytes <= 0L || targetFile.length() == entry.sizeBytes)) {
                        baseCompletedBytes += targetFile.length()
                        continue
                    }

                    // If .part already has full size, finalize immediately
                    if (partFile.exists() && entry.sizeBytes > 0L && partFile.length() == entry.sizeBytes) {
                        if (targetFile.exists()) targetFile.delete()
                        if (!partFile.renameTo(targetFile)) {
                            partFile.copyTo(targetFile, overwrite = true)
                            partFile.delete()
                        }
                        baseCompletedBytes += targetFile.length()
                        continue
                    }

                    var existingBytes = if (partFile.exists()) partFile.length() else 0L
                    val url = client.buildResolveUrl(tree.repoId, entry.path)
                    val conn = client.openDownloadConnection(url, rangeStart = existingBytes)
                    try {
                        val code = conn.responseCode
                        val append = when (code) {
                            206 -> existingBytes > 0L
                            200 -> {
                                existingBytes = 0L
                                false
                            }
                            else -> throw IOException("HTTP $code for ${entry.path}")
                        }

                        var fileBytes = existingBytes
                        lastSampleNs = System.nanoTime()
                        lastSampleBytes = baseCompletedBytes + fileBytes

                        updateState(
                            HfDownloadState(
                                repoId = tree.repoId,
                                status = HfDownloadStatus.DOWNLOADING,
                                currentFile = entry.path,
                                fileIndex = idx + 1,
                                totalFiles = tree.files.size,
                                downloadedBytes = baseCompletedBytes + fileBytes,
                                totalBytes = totalBytes,
                                bytesPerSec = emaSpeed.toLong(),
                                etaSeconds = computeEta(totalBytes, baseCompletedBytes + fileBytes, emaSpeed),
                                destinationPath = finalDir.absolutePath,
                            )
                        )

                        conn.inputStream.use { input ->
                            FileOutputStream(partFile, append).use { output ->
                                while (isActive) {
                                    checkFlags(tree.repoId)
                                    val read = input.read(buffer)
                                    if (read <= 0) break
                                    output.write(buffer, 0, read)
                                    fileBytes += read

                                    val nowNs = System.nanoTime()
                                    if (nowNs - lastUiNs >= 250_000_000L) {
                                        val downloadedNow = baseCompletedBytes + fileBytes
                                        val dtSec = ((nowNs - lastSampleNs) / 1_000_000_000.0).coerceAtLeast(0.05)
                                        val instSpeed = ((downloadedNow - lastSampleBytes).coerceAtLeast(0L)) / dtSec
                                        emaSpeed = if (emaSpeed <= 0.0) instSpeed else (emaSpeed * 0.7 + instSpeed * 0.3)
                                        lastSampleNs = nowNs
                                        lastSampleBytes = downloadedNow
                                        lastUiNs = nowNs

                                        updateState(
                                            HfDownloadState(
                                                repoId = tree.repoId,
                                                status = HfDownloadStatus.DOWNLOADING,
                                                currentFile = entry.path,
                                                fileIndex = idx + 1,
                                                totalFiles = tree.files.size,
                                                downloadedBytes = downloadedNow,
                                                totalBytes = totalBytes,
                                                bytesPerSec = emaSpeed.toLong(),
                                                etaSeconds = computeEta(totalBytes, downloadedNow, emaSpeed),
                                                destinationPath = finalDir.absolutePath,
                                            )
                                        )
                                    }
                                }
                            }
                        }

                        checkFlags(tree.repoId)
                        if (targetFile.exists()) targetFile.delete()
                        if (!partFile.renameTo(targetFile)) {
                            partFile.copyTo(targetFile, overwrite = true)
                            partFile.delete()
                        }
                        baseCompletedBytes += targetFile.length()
                    } finally {
                        conn.disconnect()
                    }
                }

                checkFlags(tree.repoId)
                if (finalDir.exists()) finalDir.deleteRecursively()
                if (!stagingDir.renameTo(finalDir)) {
                    stagingDir.copyRecursively(finalDir, overwrite = true)
                    stagingDir.deleteRecursively()
                }
                updateState(
                    HfDownloadState(
                        repoId = tree.repoId,
                        status = HfDownloadStatus.COMPLETED,
                        fileIndex = tree.files.size,
                        totalFiles = tree.files.size,
                        downloadedBytes = totalBytes.coerceAtLeast(baseCompletedBytes),
                        totalBytes = totalBytes.coerceAtLeast(baseCompletedBytes),
                        destinationPath = finalDir.absolutePath,
                    )
                )
                Log.i(TAG, "Downloaded ${tree.repoId} -> ${finalDir.absolutePath}")
                onDownloadCompleted(finalDir)
            } catch (_: CancellationException) {
                if (cancelFlags[tree.repoId] == true) {
                    stagingDir.deleteRecursively()
                    updateState(
                        HfDownloadState(
                            repoId = tree.repoId,
                            status = HfDownloadStatus.CANCELLED,
                            destinationPath = finalDir.absolutePath,
                        )
                    )
                } else {
                    val prev = _downloads.value[tree.repoId]
                    updateState(
                        (prev ?: HfDownloadState(tree.repoId, HfDownloadStatus.PAUSED)).copy(
                            status = HfDownloadStatus.PAUSED,
                            bytesPerSec = 0L,
                            etaSeconds = -1L,
                        )
                    )
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Download failed for ${tree.repoId}: ${t.message}", t)
                val prev = _downloads.value[tree.repoId]
                updateState(
                    (prev ?: HfDownloadState(tree.repoId, HfDownloadStatus.FAILED)).copy(
                        status = HfDownloadStatus.FAILED,
                        bytesPerSec = 0L,
                        etaSeconds = -1L,
                        error = t.message ?: "Download failed",
                    )
                )
            } finally {
                jobs.remove(tree.repoId)
            }
        }
        jobs[tree.repoId] = job
    }

    fun resumeDownload(repoId: String) {
        val tree = cachedTrees[repoId] ?: return
        val root = cachedRoots[repoId] ?: return
        if (cachedSingleMode[repoId] == true) {
            startSelectedFilesDownload(repoId, tree.files, root, singleFileMode = true)
        } else {
            startDownload(tree, root)
        }
    }

    fun pauseDownload(repoId: String) {
        pauseFlags[repoId] = true
        jobs[repoId]?.cancel()
    }

    fun cancelDownload(repoId: String) {
        cancelFlags[repoId] = true
        jobs[repoId]?.cancel()
        val root = cachedRoots[repoId]
        if (root != null) {
            File(root, "${safeFolderName(repoId)}.downloading").deleteRecursively()
        }
        updateState(
            HfDownloadState(
                repoId = repoId,
                status = HfDownloadStatus.CANCELLED,
            )
        )
    }

    fun hasActiveDownloads(): Boolean =
        _downloads.value.values.any {
            it.status == HfDownloadStatus.QUEUED || it.status == HfDownloadStatus.DOWNLOADING
        }

    private fun checkFlags(repoId: String) {
        if (pauseFlags[repoId] == true || cancelFlags[repoId] == true) {
            throw CancellationException("Paused or cancelled")
        }
    }

    private fun updateState(state: HfDownloadState) {
        _downloads.update { it + (state.repoId to state) }
    }

    private fun computeEta(total: Long, done: Long, speed: Double): Long {
        if (total <= done || speed <= 1.0) return -1L
        return ((total - done) / speed).toLong()
    }

    private fun ensureServiceRunning() {
        runCatching {
            val intent = Intent(context, HfDownloadService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }.onFailure { t ->
            Log.w(TAG, "Unable to start foreground service: ${t.message}")
        }
    }

    companion object {
        private const val TAG = "v8core_hf"

        fun safeFolderName(repoId: String): String =
            repoId.substringAfterLast("/").replace(Regex("[^A-Za-z0-9._-]"), "_")
    }
}
