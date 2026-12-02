package com.jarvis.assistant.remote

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.jarvis.assistant.JarvisApplication
import com.jarvis.assistant.MainActivity
import com.jarvis.assistant.R

/**
 * Foreground service keeping the opt-in Local Wi-Fi Remote Dashboard visible
 * with a persistent security notification whenever remote access is enabled.
 */
class RemoteDashboardService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            (application as? JarvisApplication)?.container?.remoteServer?.stop()
            stopSelf()
            return START_NOT_STICKY
        }

        val port = intent?.getIntExtra(EXTRA_PORT, 8765) ?: 8765
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "JARVIS Remote Dashboard", NotificationManager.IMPORTANCE_LOW)
        )

        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, RemoteDashboardService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openIntent = PendingIntent.getActivity(
            this, 2, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val res = (application as? JarvisApplication)?.container?.remoteServer?.start(port)
        val urlText = res?.getOrNull() ?: "Local Wi-Fi :$port"

        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("JARVIS Remote Control ACTIVE")
            .setContentText("Authenticated LAN dashboard active at $urlText")
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, "Stop Remote", stopIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, notif)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        (application as? JarvisApplication)?.container?.remoteServer?.stop()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "jarvis_remote_dashboard"
        const val NOTIF_ID = 4104
        const val ACTION_STOP = "com.jarvis.assistant.ACTION_STOP_REMOTE"
        const val EXTRA_PORT = "extra_port"
    }
}
