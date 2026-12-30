package com.v8core.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Keeps v8core in the foreground cpuset while Diffusion or Benchmarks execute,
 * preventing Android from moving native worker threads to restricted background cpusets.
 * Holds a safety-capped PARTIAL_WAKE_LOCK and strictly redacts details when Incognito is active.
 */
class InferenceForegroundService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
        acquireWakeLock()
        runningFlag.set(true)
        _isRunningFlow.value = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelfClean()
            return START_NOT_STICKY
        }

        val incognito = intent?.getBooleanExtra(EXTRA_INCOGNITO, false) ?: false
        val rawTitle = intent?.getStringExtra(EXTRA_TITLE).orEmpty()
        val rawDetail = intent?.getStringExtra(EXTRA_DETAIL).orEmpty()
        val (title, detail) = formatNotification(rawTitle, rawDetail, incognito)

        val notif = buildNotification(this, title, detail)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIF_ID, notif)
            }
        }.onFailure { err ->
            Log.w(TAG, "startForeground failed: ${err.message}")
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        runningFlag.set(false)
        _isRunningFlow.value = false
        releaseWakeLock()
        super.onDestroy()
    }

    private fun stopSelfClean() {
        runningFlag.set(false)
        _isRunningFlow.value = false
        runCatching {
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    private fun acquireWakeLock() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
                setReferenceCounted(false)
                acquire(MAX_WAKE_LOCK_MS)
            }
        }.onFailure { err ->
            Log.w(TAG, "WakeLock acquire failed: ${err.message}")
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            wakeLock?.let { wl ->
                if (wl.isHeld) wl.release()
            }
        }
        wakeLock = null
    }

    companion object {
        const val CHANNEL_ID = "v8core_inference"
        const val NOTIF_ID = 19448
        const val REDACTED_TITLE = "v8core"
        const val REDACTED_DETAIL = "Local task active"
        private const val TAG = "v8core_fgs"
        private const val WAKE_LOCK_TAG = "v8core:inference"
        private const val MAX_WAKE_LOCK_MS = 30L * 60L * 1000L
        private const val ACTION_START_UPDATE = "com.v8core.app.action.FGS_START_UPDATE"
        private const val ACTION_STOP = "com.v8core.app.action.FGS_STOP"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_DETAIL = "extra_detail"
        private const val EXTRA_INCOGNITO = "extra_incognito"

        val isRunning = AtomicBoolean(false)
        private val runningFlag = isRunning
        private val _isRunningFlow = MutableStateFlow(false)
        val isRunningFlow: StateFlow<Boolean> = _isRunningFlow.asStateFlow()

        /**
         * Pure formatter tested directly in JVM unit tests.
         * Guarantees zero model/prompt/step leakage on lockscreen when incognito == true.
         */
        fun formatNotification(
            title: String,
            detail: String,
            incognito: Boolean
        ): Pair<String, String> = if (incognito) {
            REDACTED_TITLE to REDACTED_DETAIL
        } else {
            title.ifBlank { REDACTED_TITLE } to detail.ifBlank { REDACTED_DETAIL }
        }

        fun start(context: Context, title: String, detail: String, incognito: Boolean) {
            val intent = Intent(context, InferenceForegroundService::class.java).apply {
                action = ACTION_START_UPDATE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_DETAIL, detail)
                putExtra(EXTRA_INCOGNITO, incognito)
            }
            runCatching {
                context.startForegroundService(intent)
                runningFlag.set(true)
                _isRunningFlow.value = true
            }.onFailure { err ->
                Log.w(TAG, "FGS start ignored: ${err.message}")
            }
        }

        fun update(context: Context, title: String, detail: String, incognito: Boolean) {
            if (!runningFlag.get()) return
            runCatching {
                val (safeTitle, safeDetail) = formatNotification(title, detail, incognito)
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                nm.notify(NOTIF_ID, buildNotification(context, safeTitle, safeDetail))
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, InferenceForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching {
                context.stopService(intent)
            }
            runningFlag.set(false)
            _isRunningFlow.value = false
        }

        private fun ensureChannel(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Local Inference",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }

        private fun buildNotification(context: Context, title: String, detail: String): Notification {
            ensureChannel(context)
            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(title)
                .setContentText(detail)
                .setOngoing(true)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .build()
        }
    }
}
