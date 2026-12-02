package com.jarvis.assistant.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.jarvis.assistant.JarvisApplication
import com.jarvis.assistant.MainActivity
import com.jarvis.assistant.R
import com.jarvis.assistant.workflow.WatchSessionStatus
import kotlinx.coroutines.*

/**
 * Compact Floating Assistant Bubble & Expandable Overlay (Interface Mode 2).
 * Also serves as a persistent visible indicator during Watch Mode demonstration recording
 * with quick Pause/Stop/Emergency Stop controls.
 */
class FloatingOverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var rootView: View? = null
    private var expanded = false
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || !Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "JARVIS Floating HUD", NotificationManager.IMPORTANCE_LOW)
        )
        val notif = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("JARVIS Floating Assistant Active")
            .setContentText("Tap the cyan orb to expand quick controls or stop tasks.")
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }

        if (rootView == null) {
            attachFloatingBubble()
        }
        return START_STICKY
    }

    private fun attachFloatingBubble() {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        windowManager = wm

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 260
        }

        val container = (application as? JarvisApplication)?.container
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14, 14, 14, 14)
        }

        val orbBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#E60A1224"))
            setStroke(4, Color.parseColor("#00F0FF"))
        }

        val orbButton = TextView(this).apply {
            text = "J"
            textSize = 20f
            setTextColor(Color.parseColor("#00F0FF"))
            gravity = Gravity.CENTER
            background = orbBg
            layoutParams = LinearLayout.LayoutParams(128, 128)
        }

        val panelBg = GradientDrawable().apply {
            cornerRadius = 24f
            setColor(Color.parseColor("#F0050810"))
            setStroke(3, Color.parseColor("#00A8FF"))
        }

        val statusLabel = TextView(this).apply {
            text = "JARVIS ONLINE"
            textSize = 12f
            setTextColor(Color.parseColor("#00F0FF"))
            setPadding(8, 6, 8, 8)
        }

        val expandedPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = panelBg
            setPadding(20, 16, 20, 16)
            visibility = View.GONE
            addView(statusLabel)

            addView(Button(this@FloatingOverlayService).apply {
                text = "Open Full HUD"
                setOnClickListener {
                    startActivity(Intent(this@FloatingOverlayService, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            })
            addView(Button(this@FloatingOverlayService).apply {
                text = "Push-to-Talk"
                setOnClickListener {
                    container?.orchestrator?.triggerPushToTalk()
                }
            })
            addView(Button(this@FloatingOverlayService).apply {
                text = "EMERGENCY STOP"
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.parseColor("#D32F2F"))
                setOnClickListener {
                    container?.orchestrator?.emergencyStop()
                }
            })
            addView(Button(this@FloatingOverlayService).apply {
                text = "Hide Bubble"
                setOnClickListener { stopSelf() }
            })
        }

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        orbButton.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = ev.rawX
                    touchY = ev.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - touchX).toInt()
                    val dy = (ev.rawY - touchY).toInt()
                    if (kotlin.math.abs(dx) > 10 || kotlin.math.abs(dy) > 10) moved = true
                    params.x = initialX + dx
                    params.y = initialY + dy
                    wm.updateViewLayout(wrapper, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        expanded = !expanded
                        expandedPanel.visibility = if (expanded) View.VISIBLE else View.GONE
                    }
                    true
                }
                else -> false
            }
        }

        wrapper.addView(orbButton)
        wrapper.addView(expandedPanel)
        rootView = wrapper
        wm.addView(wrapper, params)

        // React to Watch Mode recording so user always sees a visible indicator
        container?.let { c ->
            serviceScope.launch {
                c.watchRecorder.state.collect { ws ->
                    when (ws.status) {
                        WatchSessionStatus.RECORDING -> {
                            orbButton.text = "REC"
                            orbBg.setStroke(5, Color.parseColor("#FF3355"))
                            statusLabel.text = "WATCH MODE RECORDING (${ws.events.size})"
                        }
                        WatchSessionStatus.PAUSED -> {
                            orbButton.text = "II"
                            orbBg.setStroke(5, Color.parseColor("#FFB300"))
                            statusLabel.text = "WATCH MODE PAUSED"
                        }
                        else -> {
                            orbButton.text = "J"
                            orbBg.setStroke(4, Color.parseColor("#00F0FF"))
                            statusLabel.text = "JARVIS // ${c.orchestrator.assistantState.value.name}"
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        rootView?.let { runCatching { windowManager?.removeView(it) } }
        rootView = null
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "jarvis_floating_overlay"
        const val NOTIF_ID = 4102
        const val ACTION_STOP = "com.jarvis.assistant.ACTION_STOP_OVERLAY"
    }
}
