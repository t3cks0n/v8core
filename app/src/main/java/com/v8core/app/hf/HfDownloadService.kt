package com.v8core.app.hf

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.v8core.app.V8CoreApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

class HfDownloadService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var monitorJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val initial = buildNotification("Preparing model download...", 0, true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, initial, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, initial)
        }

        if (monitorJob?.isActive != true) {
            val app = application as V8CoreApplication
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            monitorJob = serviceScope.launch {
                while (isActive) {
                    val active = app.hfDownloadManager.downloads.value.values.firstOrNull {
                        it.status == HfDownloadStatus.DOWNLOADING || it.status == HfDownloadStatus.QUEUED
                    }
                    if (active == null) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                        break
                    }
                    val pct = if (active.totalBytes > 0L) {
                        ((active.downloadedBytes * 100L) / active.totalBytes).toInt().coerceIn(0, 100)
                    } else {
                        0
                    }
                    val speedMb = active.bytesPerSec / (1024.0 * 1024.0)
                    val title = active.repoId.substringAfterLast("/")
                    val text = String.format(
                        Locale.US,
                        "%d/%d · %d%% · %.1f MB/s",
                        active.fileIndex,
                        active.totalFiles,
                        pct,
                        speedMb
                    )
                    nm.notify(NOTIF_ID, buildNotification("$title — $text", pct, active.totalBytes <= 0L))
                    delay(1_000L)
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        monitorJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        "Model Downloads",
                        NotificationManager.IMPORTANCE_LOW
                    )
                )
            }
        }
    }

    private fun buildNotification(text: String, progress: Int, indeterminate: Boolean): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("v8core Hub")
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, progress, indeterminate)
            .build()

    private companion object {
        const val CHANNEL_ID = "v8core_downloads"
        const val NOTIF_ID = 8042
    }
}
