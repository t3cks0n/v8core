package com.v8core.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.system.Os
import android.system.OsConstants
import android.util.Log
import com.v8core.app.service.InferenceForegroundService
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

data class SdPreviewUpdate(
    val bitmap: Bitmap,
    val step: Int,
    val bytes: Long,
    val mode: SdPreviewMode
)

data class SdCliRunUpdate(
    val step: Int,
    val totalSteps: Int,
    val percent: Int,
    val secPerStep: Float,
    val etaSeconds: Int,
    val rssMb: Int,
    val latestLogLine: String,
    val samplingSec: Float = 0f,
    val vaeDecodeSec: Float = 0f
)

/**
 * Isolated out-of-process `libsd_cli.so` worker (`stable-diffusion.cpp`).
 * Zero idle RAM: spawns only during image generation, exits immediately on completion or cancel.
 */
class SdCliProcessClient(
    private val context: Context
) {
    @Volatile private var activeProcess: Process? = null
    @Volatile private var activePid: Int = -1
    @Volatile private var lastError: String? = null
    @Volatile private var lastSamplingSec: Float = 0f
    @Volatile private var lastVaeDecodeSec: Float = 0f
    private val lastPreviewCount = AtomicInteger(0)
    private val lastPreviewBytes = AtomicLong(0L)
    @Volatile private var lastEphemeralBitmap: Bitmap? = null
    @Volatile private var lastEphemeralBytes: Long = 0L
    @Volatile private var lastTempCleaned: Boolean = false
    private val previewLock = Any()
    private val cancelRequested = AtomicBoolean(false)

    fun lastSamplingSeconds(): Float = lastSamplingSec
    fun lastVaeDecodeSeconds(): Float = lastVaeDecodeSec
    fun lastPreviewCount(): Int = lastPreviewCount.get()
    fun lastPreviewBytes(): Long = lastPreviewBytes.get()
    fun lastEphemeralBitmap(): Bitmap? = lastEphemeralBitmap
    fun lastEphemeralBytes(): Long = lastEphemeralBytes
    fun lastTempCleaned(): Boolean = lastTempCleaned
    fun clearEphemeralBitmap() {
        lastEphemeralBitmap = null
        lastEphemeralBytes = 0L
    }

    val isRunning: Boolean
        get() = activeProcess?.isAlive == true

    fun currentPid(): Int = if (isRunning) activePid else -1

    fun lastError(): String? = lastError

    fun run(
        modelPath: String,
        request: DiffusionRunRequest,
        threads: Int,
        memoryMode: Int,
        pinBigCores: Boolean = true,
        onPreview: ((SdPreviewUpdate) -> Unit)? = null,
        onUpdate: (SdCliRunUpdate) -> Unit
    ): Boolean {
        cancel()
        cancelRequested.set(false)
        lastError = null
        lastSamplingSec = 0f
        lastVaeDecodeSec = 0f
        lastPreviewCount.set(0)
        lastPreviewBytes.set(0L)
        lastEphemeralBitmap = null
        lastEphemeralBytes = 0L
        lastTempCleaned = false

        val bin = File(context.applicationInfo.nativeLibraryDir, SD_LIB_NAME)
        if (!bin.exists()) {
            lastError = "Missing ${bin.absolutePath}"
            Log.e(TAG, lastError!!)
            return false
        }

        val outFile = File(request.outputPath)
        outFile.parentFile?.mkdirs()

        val previewFile = request.previewPath?.takeIf {
            it.isNotBlank() && request.previewMode != SdPreviewMode.OFF
        }?.let { path ->
            File(path).also { f ->
                f.parentFile?.mkdirs()
                if (f.exists()) runCatching { f.delete() }
            }
        }
        val effectivePreviewMode = if (request.previewMode == SdPreviewMode.TAE && request.taesdPath.isNullOrBlank()) {
            SdPreviewMode.PROJ
        } else {
            request.previewMode
        }

        val rawArgv = SdCliProgressParser.buildArgv(
            binaryPath = bin.absolutePath,
            modelPath = modelPath,
            request = request,
            threads = threads,
            memoryMode = memoryMode,
            supportsBatchedCfgOff = true
        )
        val wrappedArgv = CpuAffinityHelper.wrap(rawArgv, pinBigCores)
        val usedTaskset = wrappedArgv !== rawArgv && wrappedArgv.size > rawArgv.size
        Log.i(TAG, "Starting sd-cli: ${wrappedArgv.joinToString(" ")}")

        InferenceForegroundService.start(
            context = context,
            title = "v8core Diffusion",
            detail = "Starting ${request.steps}-step render...",
            incognito = request.incognito
        )

        val proc = try {
            ProcessBuilder(wrappedArgv)
                .redirectErrorStream(true)
                .start()
        } catch (t: Throwable) {
            InferenceForegroundService.stop(context)
            lastError = "Failed to start $SD_LIB_NAME: ${t.message}"
            Log.e(TAG, lastError!!, t)
            return false
        }

        activeProcess = proc
        activePid = extractPid(proc)
        val logRing = ArrayDeque<String>(40)
        var lastStep = 0
        var lastPct = 0
        var lastSps = 0f
        var lastEta = 0
        var samplingDoneNs = 0L
        var vaeStartNs = 0L
        var lastPreviewMtime = 0L
        var latestLine = "Spawning $SD_LIB_NAME (PID ${if (activePid > 0) activePid else "?"})"

        fun maybeReadPreview() = synchronized(previewLock) {
            val pf = previewFile ?: return@synchronized
            if (!pf.exists()) return@synchronized
            val len = pf.length()
            val mtime = pf.lastModified()
            if (len <= 100L || mtime == lastPreviewMtime) return@synchronized
            val decoded = decodePreviewSafe(pf) ?: return@synchronized
            lastPreviewMtime = mtime
            val count = lastPreviewCount.incrementAndGet()
            lastPreviewBytes.set(len)
            Log.i(TAG, "preview #$count step=$lastStep bytes=$len mode=${effectivePreviewMode.cliArg}")
            onPreview?.invoke(
                SdPreviewUpdate(
                    bitmap = decoded,
                    step = lastStep.coerceAtLeast(1),
                    bytes = len,
                    mode = effectivePreviewMode
                )
            )
        }

        val memPoller = Thread({
            while (proc.isAlive && !cancelRequested.get()) {
                val rss = ProcessMemory.readRssMb(activePid)
                maybeReadPreview()
                onUpdate(
                    SdCliRunUpdate(
                        step = lastStep,
                        totalSteps = request.steps,
                        percent = lastPct,
                        secPerStep = lastSps,
                        etaSeconds = lastEta,
                        rssMb = rss,
                        latestLogLine = latestLine
                    )
                )
                try {
                    Thread.sleep(500L)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }, "v8core-sd-mem").apply {
            isDaemon = true
            start()
        }

        try {
            InputStreamReader(proc.inputStream, Charsets.UTF_8).use { reader ->
                val sb = StringBuilder()
                val buf = CharArray(1024)
                while (!cancelRequested.get()) {
                    val n = reader.read(buf)
                    if (n <= 0) break
                    for (i in 0 until n) {
                        val c = buf[i]
                        if (c == '\r' || c == '\n') {
                            val line = sb.toString()
                            sb.setLength(0)
                            val clean = SdCliProgressParser.cleanLine(line)
                            if (clean.isNotEmpty()) {
                                latestLine = clean.take(120)
                                Log.i(SD_TAG, clean)
                                synchronized(logRing) {
                                    if (logRing.size >= 40) logRing.removeFirst()
                                    logRing.addLast(clean)
                                }
                                SAMPLE_DONE_REGEX.find(clean)?.groupValues?.getOrNull(1)?.toFloatOrNull()?.let { sec ->
                                    lastSamplingSec = sec
                                    samplingDoneNs = System.nanoTime()
                                }
                                if (samplingDoneNs > 0L && vaeStartNs == 0L &&
                                    (clean.contains("decode", ignoreCase = true) || clean.contains("taesd", ignoreCase = true) || clean.contains("loading 140/", ignoreCase = true))
                                ) {
                                    vaeStartNs = System.nanoTime()
                                }
                                SdCliProgressParser.parseLine(clean, request.steps)?.let { p ->
                                    // Ignore tensor-loading bars (e.g. 686/686, 140/140) when tracking sampling steps
                                    if (p.totalSteps <= request.steps + 2) {
                                        lastStep = p.step
                                        lastPct = p.percent
                                        if (p.secPerStep > 0f) lastSps = p.secPerStep
                                        lastEta = p.etaSeconds
                                        InferenceForegroundService.update(
                                            context = context,
                                            title = "v8core Diffusion",
                                            detail = "Step $lastStep/${request.steps} (${p.percent}%)",
                                            incognito = request.incognito
                                        )
                                        maybeReadPreview()
                                    }
                                    onUpdate(
                                        SdCliRunUpdate(
                                            step = lastStep,
                                            totalSteps = request.steps,
                                            percent = lastPct,
                                            secPerStep = lastSps,
                                            etaSeconds = lastEta,
                                            rssMb = ProcessMemory.readRssMb(activePid),
                                            latestLogLine = latestLine,
                                            samplingSec = lastSamplingSec,
                                            vaeDecodeSec = lastVaeDecodeSec
                                        )
                                    )
                                }
                            }
                        } else {
                            sb.append(c)
                        }
                    }
                }
            }
            val exitCode = proc.waitFor()
            if (samplingDoneNs > 0L) {
                val baseNs = if (vaeStartNs > 0L) vaeStartNs else samplingDoneNs
                lastVaeDecodeSec = ((System.nanoTime() - baseNs) / 1_000_000_000f).coerceAtLeast(0f)
            }
            val ok = !cancelRequested.get() && exitCode == 0 && outFile.exists() && outFile.length() > 0L
            if (!ok && !cancelRequested.get()) {
                val tail = synchronized(logRing) { logRing.takeLast(8).joinToString(" | ") }
                if (usedTaskset && tail.contains("taskset:", ignoreCase = true)) {
                    Log.w(TAG, "taskset failed on cpuset; retrying sd-cli without taskset")
                    memPoller.interrupt()
                    activeProcess = null
                    activePid = -1
                    return run(
                        modelPath = modelPath,
                        request = request,
                        threads = threads,
                        memoryMode = memoryMode,
                        pinBigCores = false,
                        onPreview = onPreview,
                        onUpdate = onUpdate
                    )
                }
                lastError = "sd-cli exit=$exitCode${if (tail.isNotBlank()) ": $tail" else ""}"
                Log.e(TAG, lastError!!)
            } else if (ok) {
                if (request.incognito) {
                    val rawBytes = runCatching { outFile.readBytes() }.getOrNull()
                    if (rawBytes != null && rawBytes.isNotEmpty()) {
                        lastEphemeralBytes = rawBytes.size.toLong()
                        lastEphemeralBitmap = runCatching {
                            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
                        }.getOrNull()
                    }
                    Log.i(TAG, "sd-cli incognito done: ${lastEphemeralBytes} B (RAM only) sampling=${lastSamplingSec}s vae=${lastVaeDecodeSec}s")
                } else {
                    Log.i(TAG, "sd-cli done: ${outFile.absolutePath} (${outFile.length()} B) sampling=${lastSamplingSec}s vae=${lastVaeDecodeSec}s")
                }
            }
            return ok
        } catch (t: Throwable) {
            if (!cancelRequested.get()) {
                lastError = t.message ?: "sd-cli error"
                Log.e(TAG, lastError!!, t)
            }
            return false
        } finally {
            memPoller.interrupt()
            maybeReadPreview()
            previewFile?.let { pf -> runCatching { if (pf.exists()) pf.delete() } }
            if (request.incognito) {
                // Wipe ephemeral PNG and directory contents immediately after RAM decode.
                runCatching { if (outFile.exists()) outFile.delete() }
                val ephDir = outFile.parentFile
                if (ephDir != null && ephDir.exists()) {
                    ephDir.listFiles()?.forEach { f ->
                        runCatching { if (f.isDirectory) f.deleteRecursively() else f.delete() }
                    }
                }
                lastTempCleaned = !outFile.exists() && (ephDir?.listFiles().isNullOrEmpty())
            }
            InferenceForegroundService.stop(context)
            activeProcess = null
            activePid = -1
        }
    }

    private fun decodePreviewSafe(file: File): Bitmap? {
        repeat(2) { attempt ->
            val bmp = runCatching {
                val bytes = file.readBytes()
                if (bytes.size <= 100) null else BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }.getOrNull()
            if (bmp != null) return bmp
            if (attempt == 0) {
                try {
                    Thread.sleep(120L)
                } catch (_: InterruptedException) {
                    return null
                }
            }
        }
        return null
    }

    fun cancel() {
        cancelRequested.set(true)
        val proc = activeProcess
        val cachedPid = activePid
        activeProcess = null
        activePid = -1
        if (proc != null) {
            runCatching { proc.destroy() }
            val exited = runCatching { proc.waitFor(300L, TimeUnit.MILLISECONDS) }.getOrDefault(false)
            if (!exited || proc.isAlive) {
                runCatching { proc.destroyForcibly() }
                if (cachedPid > 0) {
                    runCatching { Os.kill(cachedPid, OsConstants.SIGKILL) }
                }
            }
            Log.i(TAG, "sd-cli cancelled (pid=$cachedPid)")
        } else if (cachedPid > 0) {
            runCatching { Os.kill(cachedPid, OsConstants.SIGKILL) }
        }
    }

    private fun extractPid(proc: Process): Int = try {
        val f = proc.javaClass.getDeclaredField("pid")
        f.isAccessible = true
        f.getInt(proc)
    } catch (_: Throwable) {
        -1
    }

    companion object {
        private const val TAG = "v8core_sd_cli"
        private const val SD_TAG = "v8core_sd"
        private const val SD_LIB_NAME = "libsd_cli.so"
        private val SAMPLE_DONE_REGEX = Regex("""sample completed in\s+(\d+(?:\.\d+)?)\s*s""", RegexOption.IGNORE_CASE)
    }
}
