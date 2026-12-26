package com.example.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R

class DownloadForegroundService : Service() {
    private var powerLockManager: DownloadPowerLockManager? = null

    override fun onCreate() {
        super.onCreate()
        powerLockManager = DownloadPowerLockManager(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                powerLockManager?.release()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val activeCount = intent?.getIntExtra(EXTRA_ACTIVE_COUNT, 1) ?: 1
                val speedBps = intent?.getLongExtra(EXTRA_SPEED_BPS, 0L) ?: 0L
                val progress = intent?.getIntExtra(EXTRA_PROGRESS, -1) ?: -1
                val title = intent?.getStringExtra(EXTRA_TITLE) ?: "Downloading"
                val holdPowerLock = intent?.getBooleanExtra(EXTRA_STABILITY_LOCK, true) ?: true

                if (holdPowerLock && activeCount > 0) {
                    powerLockManager?.acquire()
                } else {
                    powerLockManager?.release()
                }

                val notification = buildNotification(title, activeCount, speedBps, progress)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        powerLockManager?.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(
        title: String,
        activeCount: Int,
        speedBps: Long,
        progress: Int
    ): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val speedText = FormatUtils.formatSpeed(speedBps)
        val header = if (activeCount > 1) "$activeCount active • $speedText" else "$title • $speedText"

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_aerodl_clean)
            .setContentTitle(header)
            .setContentText(if (progress in 0..100) "$progress% complete" else "Multi-thread transfer running")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(contentPendingIntent)

        if (progress in 0..100) {
            builder.setProgress(100, progress, false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "AeroDL Downloads",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Live progress for active multi-threaded downloads"
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val CHANNEL_ID = "aerodl_downloads"
        private const val NOTIFICATION_ID = 4102
        private const val ACTION_UPDATE = "com.example.aerodl.UPDATE"
        private const val ACTION_STOP = "com.example.aerodl.STOP"
        private const val EXTRA_ACTIVE_COUNT = "active_count"
        private const val EXTRA_SPEED_BPS = "speed_bps"
        private const val EXTRA_PROGRESS = "progress"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_STABILITY_LOCK = "stability_lock"

        fun update(
            context: Context,
            title: String,
            activeCount: Int,
            speedBps: Long,
            progress: Int,
            holdPowerLock: Boolean = true
        ) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_UPDATE
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_ACTIVE_COUNT, activeCount)
                putExtra(EXTRA_SPEED_BPS, speedBps)
                putExtra(EXTRA_PROGRESS, progress)
                putExtra(EXTRA_STABILITY_LOCK, holdPowerLock)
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
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }
    }
}
