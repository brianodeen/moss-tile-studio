package com.mosstile.studio.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat

/**
 * Keeps the CPU awake and prevents Android from throttling or killing
 * on-device MOSS-Image generation and multi-tile upscaling when the screen locks.
 */
class GenerationForegroundService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_UPDATE -> {
                val title = intent.getStringExtra(EXTRA_TITLE) ?: "MOSS-Image Studio"
                val text = intent.getStringExtra(EXTRA_TEXT) ?: "Generating on device..."
                val pct = intent.getIntExtra(EXTRA_PROGRESS, -1)
                acquireWakeLock()
                startForeground(NOTIFICATION_ID, buildNotification(title, text, pct))
            }
            else -> {
                acquireWakeLock()
                startForeground(NOTIFICATION_ID, buildNotification("MOSS-Image Studio", "Preparing engine...", -1))
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseWakeLock()
        super.onDestroy()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MossTileStudio::InferenceLock").apply {
            setReferenceCounted(false)
            acquire(60 * 60 * 1000L) // 60 min safety ceiling
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(
                CHANNEL_ID,
                "MOSS Image Generation",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows progress for on-device MOSS-Image generation and tiled upscaling"
            }
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(title: String, text: String, progress: Int): Notification {
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_gallery)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        if (progress in 0..100) {
            builder.setProgress(100, progress, false)
        } else {
            builder.setProgress(100, 0, true)
        }
        return builder.build()
    }

    companion object {
        private const val CHANNEL_ID = "moss_generation_channel"
        private const val NOTIFICATION_ID = 4091
        private const val ACTION_UPDATE = "com.mosstile.studio.action.UPDATE"
        private const val ACTION_STOP = "com.mosstile.studio.action.STOP"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_TEXT = "text"
        private const val EXTRA_PROGRESS = "progress"

        fun updateProgress(context: Context, title: String, text: String, progressPct: Int) {
            val intent = Intent(context, GenerationForegroundService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_TEXT, text)
                putExtra(EXTRA_PROGRESS, progressPct)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, GenerationForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }
    }
}
