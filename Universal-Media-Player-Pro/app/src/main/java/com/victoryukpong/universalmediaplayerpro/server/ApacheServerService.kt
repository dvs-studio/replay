package com.victoryukpong.universalmediaplayerpro.server

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder

/**
 * Lifecycle placeholder for the user-started Apache foreground service.
 * Start only after a real packaged httpd runtime is linked and the explicit user toggle
 * has been enabled. Do not start it automatically at boot.
 */
class ApacheServerService : Service() {
    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Local Apache Server", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Universal Media Player Pro")
            .setContentText("Local Apache server is not available until its native runtime is installed.")
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setOngoing(true)
            .build()
        // Fail closed: do not start foreground service while there is no real server.
        stopSelf()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.victoryukpong.umppro.STOP_APACHE"
        private const val CHANNEL_ID = "ump_pro_apache"
    }
}
