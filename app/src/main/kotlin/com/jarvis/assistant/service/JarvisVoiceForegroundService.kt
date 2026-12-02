package com.jarvis.assistant.service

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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Compliant Android foreground service for background wake-word & continuous voice listening
 * with a persistent visible notification and instant Stop control.
 */
class JarvisVoiceForegroundService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val container = (application as? JarvisApplication)?.container ?: run {
            stopSelf()
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_STOP) {
            container.voicePipeline.stopListening()
            stopSelf()
            return START_NOT_STICKY
        }

        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "JARVIS Voice Listening", NotificationManager.IMPORTANCE_LOW)
        )

        val stopPi = PendingIntent.getService(
            this, 10, Intent(this, JarvisVoiceForegroundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openPi = PendingIntent.getActivity(
            this, 11, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("JARVIS Voice Core Active")
            .setContentText("Listening for wake word — tap Stop to disable microphone.")
            .setOngoing(true)
            .setContentIntent(openPi)
            .addAction(0, "Stop Listening", stopPi)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIF_ID, notif)
        }

        serviceScope.launch {
            val settings = container.preferences.settingsFlow.first()
            container.voicePipeline.startListening(
                engineType = settings.sttEngine,
                language = settings.language,
                wakeWord = settings.wakeWord,
                requireWakeWord = true,
                micSensitivity = settings.micSensitivity,
                voskModelPath = settings.activeVoskModelPath
            ) { command ->
                serviceScope.launch {
                    container.orchestrator.handleUserInput(command, speakResponse = true)
                }
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        (application as? JarvisApplication)?.container?.voicePipeline?.stopListening()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "jarvis_voice_listening"
        const val NOTIF_ID = 4101
        const val ACTION_STOP = "com.jarvis.assistant.ACTION_STOP_VOICE"
    }
}
