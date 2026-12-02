package com.jarvis.assistant.system

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.jarvis.assistant.BuildConfig
import com.jarvis.assistant.automation.AccessibilityDiagnosticTelemetry
import com.jarvis.assistant.automation.JarvisAccessibilityService
import com.jarvis.core.domain.model.AccessibilityHealthStatus
import com.jarvis.core.domain.model.HardwareCapabilities
import java.text.SimpleDateFormat
import java.util.*

object HardwareInspector {
    fun inspect(context: Context): HardwareCapabilities {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)

        val totalRamMb = (memInfo.totalMem / (1024 * 1024)).coerceAtLeast(1024L)
        val availRamMb = (memInfo.availMem / (1024 * 1024)).coerceAtLeast(256L)

        val statFs = runCatching { StatFs(Environment.getDataDirectory().path) }.getOrNull()
        val freeStorageMb = if (statFs != null) {
            (statFs.availableBlocksLong * statFs.blockSizeLong) / (1024 * 1024)
        } else 2048L

        val batteryIntent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, 100) ?: 100
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100)?.coerceAtLeast(1) ?: 100
        val pct = ((level * 100f) / scale).toInt().coerceIn(0, 100)
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL

        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val thermalThrottled = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && pm != null) {
            pm.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
        } else false

        return HardwareCapabilities(
            totalRamMb = totalRamMb,
            availableRamMb = availRamMb,
            cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1),
            supportedAbis = Build.SUPPORTED_ABIS?.toList() ?: listOf("arm64-v8a"),
            sdkInt = Build.VERSION.SDK_INT,
            freeStorageMb = freeStorageMb,
            batteryPercent = pct,
            isCharging = charging,
            isThermalThrottled = thermalThrottled
        )
    }
}

data class AccessibilityHealthReport(
    val healthStatus: AccessibilityHealthStatus,
    val enabledInSecureSettings: Boolean,
    val listedInAccessibilityManager: Boolean,
    val serviceConnectedLive: Boolean,
    val telemetry: AccessibilityDiagnosticTelemetry,
    val androidVersionLabel: String,
    val deviceLabel: String,
    val diagnosisSummary: String,
    val recommendedSteps: List<String>
)

data class PermissionStatusSnapshot(
    val microphoneGranted: Boolean,
    val notificationsGranted: Boolean,
    val calendarGranted: Boolean,
    val overlayGranted: Boolean,
    val accessibilityEnabled: Boolean,
    val accessibilityConnectedLive: Boolean,
    val accessibilityHealth: AccessibilityHealthStatus,
    val notificationListenerEnabled: Boolean,
    val bluetoothConnectGranted: Boolean
)

object PermissionInspector {
    fun inspect(context: Context): PermissionStatusSnapshot {
        val mic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val notif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true
        val cal = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
        val bt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else true
        val overlay = Settings.canDrawOverlays(context)
        val a11yReport = evaluateAccessibilityHealth(context)
        val notifListener = NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

        return PermissionStatusSnapshot(
            microphoneGranted = mic,
            notificationsGranted = notif,
            calendarGranted = cal,
            overlayGranted = overlay,
            accessibilityEnabled = a11yReport.enabledInSecureSettings || a11yReport.listedInAccessibilityManager,
            accessibilityConnectedLive = a11yReport.serviceConnectedLive,
            accessibilityHealth = a11yReport.healthStatus,
            notificationListenerEnabled = notifListener,
            bluetoothConnectGranted = bt
        )
    }

    /** Checks Android Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES for our exact ComponentName */
    fun isAccessibilityEnabledInSecureSettings(context: Context): Boolean {
        return runCatching {
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            if (enabledServices.isBlank()) return false
            val expectedComponent = ComponentName(context, JarvisAccessibilityService::class.java)
            val flattenedFull = expectedComponent.flattenToString()
            val flattenedShort = expectedComponent.flattenToShortString()
            enabledServices.split(':').any { entry ->
                val trimmed = entry.trim()
                trimmed.equals(flattenedFull, ignoreCase = true) ||
                    trimmed.equals(flattenedShort, ignoreCase = true) ||
                    ComponentName.unflattenFromString(trimmed) == expectedComponent
            }
        }.getOrDefault(false)
    }

    fun isAccessibilityListedByManager(context: Context): Boolean {
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager ?: return false
        val enabled = runCatching {
            am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        }.getOrDefault(emptyList())
        return enabled.any {
            it.resolveInfo?.serviceInfo?.packageName == context.packageName &&
                it.resolveInfo?.serviceInfo?.name?.endsWith("JarvisAccessibilityService") == true
        }
    }

    fun isAccessibilityServiceEnabled(context: Context): Boolean =
        isAccessibilityEnabledInSecureSettings(context) ||
            isAccessibilityListedByManager(context) ||
            JarvisAccessibilityService.isConnected.value

    fun evaluateAccessibilityHealth(context: Context): AccessibilityHealthReport {
        val secureEnabled = isAccessibilityEnabledInSecureSettings(context)
        val managerListed = isAccessibilityListedByManager(context)
        val telemetry = JarvisAccessibilityService.diagnostics.value
        val connectedLive = JarvisAccessibilityService.isConnected.value && JarvisAccessibilityService.current() != null

        val health = when {
            connectedLive && telemetry.errorCount == 0 -> AccessibilityHealthStatus.CONNECTED_HEALTHY
            connectedLive -> AccessibilityHealthStatus.CONNECTED_WITH_ERRORS
            secureEnabled || managerListed -> AccessibilityHealthStatus.ENABLED_BUT_DISCONNECTED
            else -> AccessibilityHealthStatus.NOT_ENABLED
        }

        val manufacturer = Build.MANUFACTURER.orEmpty()
        val model = Build.MODEL.orEmpty()
        val androidLabel = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        val deviceLabel = "$manufacturer $model".trim()

        val summary = when (health) {
            AccessibilityHealthStatus.CONNECTED_HEALTHY ->
                "Service is enabled and actively bound to Android system_server. Screen Vision & Watch Mode are ready."
            AccessibilityHealthStatus.CONNECTED_WITH_ERRORS ->
                "Service is connected and active, with ${telemetry.errorCount} isolated recoverable event warning(s)."
            AccessibilityHealthStatus.ENABLED_BUT_DISCONNECTED ->
                "Permission is toggled ON in Android Settings, but the service is not currently bound. Toggle JARVIS Assistant Automation OFF and back ON, and disable battery restriction for JARVIS."
            AccessibilityHealthStatus.NOT_ENABLED ->
                "Accessibility permission is not enabled yet. On Android 13–16 sideloaded APKs, first enable 'Allow restricted settings' in App Info, then enable JARVIS Assistant Automation."
        }

        val steps = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && health == AccessibilityHealthStatus.NOT_ENABLED) {
                add("1. Open App Info -> tap the 3-dot menu (top right) -> Allow restricted settings.")
            }
            if (health == AccessibilityHealthStatus.ENABLED_BUT_DISCONNECTED) {
                add("1. Open Accessibility Settings -> Downloaded Apps -> JARVIS Assistant Automation -> toggle OFF, wait 2 seconds, toggle ON.")
                add("2. Set Battery usage for JARVIS to 'Unrestricted' so OEM power managers do not kill the bound service.")
            } else if (health == AccessibilityHealthStatus.NOT_ENABLED) {
                add("2. Open Accessibility Settings -> Downloaded / Installed Apps -> enable 'JARVIS Assistant Automation'.")
            }
            val m = manufacturer.lowercase()
            when {
                m.contains("xiaomi") || m.contains("redmi") || m.contains("poco") ->
                    add("OEM Tip (Xiaomi/MIUI/HyperOS): Enable 'Autostart' and set Battery Saver to 'No restrictions' for JARVIS.")
                m.contains("samsung") ->
                    add("OEM Tip (Samsung One UI): Add JARVIS to 'Never sleeping apps' under Battery -> Background usage limits.")
                m.contains("oneplus") || m.contains("oppo") || m.contains("realme") ->
                    add("OEM Tip (OxygenOS/ColorOS): Enable 'Allow background activity' and 'Allow auto launch' for JARVIS.")
                m.contains("vivo") || m.contains("iqoo") ->
                    add("OEM Tip (FuntouchOS): Enable 'High background power consumption' for JARVIS.")
            }
            if (health == AccessibilityHealthStatus.CONNECTED_HEALTHY) {
                add("No action needed — service is healthy.")
            }
        }

        return AccessibilityHealthReport(
            healthStatus = health,
            enabledInSecureSettings = secureEnabled,
            listedInAccessibilityManager = managerListed,
            serviceConnectedLive = connectedLive,
            telemetry = telemetry,
            androidVersionLabel = androidLabel,
            deviceLabel = deviceLabel,
            diagnosisSummary = summary,
            recommendedSteps = steps
        )
    }

    /**
     * Produces a completely sanitized diagnostic report safe to share for debugging.
     * Contains ZERO API keys, ZERO passwords, ZERO OTPs, and ZERO screen content.
     */
    fun buildSanitizedDiagnosticExport(context: Context): String {
        val report = evaluateAccessibilityHealth(context)
        val t = report.telemetry
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US)
        fun ts(ms: Long?): String = if (ms == null) "Never" else fmt.format(Date(ms))
        return buildString {
            appendLine("=== JARVIS Accessibility Sanitized Diagnostic Report ===")
            appendLine("App Version: ${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})")
            appendLine("Package: ${context.packageName}")
            appendLine("Android: ${report.androidVersionLabel}")
            appendLine("Device: ${report.deviceLabel}")
            appendLine("Health Status: ${report.healthStatus.name} (${report.healthStatus.displayName})")
            appendLine("Enabled in Settings.Secure: ${report.enabledInSecureSettings}")
            appendLine("Listed in AccessibilityManager: ${report.listedInAccessibilityManager}")
            appendLine("Live Service Connected: ${report.serviceConnectedLive}")
            appendLine("Reconnect Count: ${t.reconnectCount}")
            appendLine("Last Successful Connection: ${ts(t.lastConnectedAtMs)}")
            appendLine("Last Disconnection: ${ts(t.lastDisconnectedAtMs)}")
            appendLine("Last Event Timestamp: ${ts(t.lastEventAtMs)}")
            appendLine("Last Event Type: ${t.lastEventTypeName}")
            appendLine("Last Event Package (Protected Redacted): ${t.lastEventPackage}")
            appendLine("Total Events Processed: ${t.totalEventsProcessed}")
            appendLine("Interrupt Count: ${t.interruptCount}")
            appendLine("Error Count: ${t.errorCount}")
            appendLine("Last Sanitized Error: ${t.lastError ?: "None"} (${ts(t.lastErrorAtMs)})")
            appendLine("Privacy Guarantee: No API keys, passwords, OTPs, or screen text are included in this report.")
        }
    }

    fun openOverlaySettings(context: Context) {
        val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    fun openAccessibilitySettings(context: Context) {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    fun openNotificationListenerSettings(context: Context) {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    fun openAppDetailsSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
