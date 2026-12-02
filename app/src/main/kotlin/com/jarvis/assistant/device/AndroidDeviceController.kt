package com.jarvis.assistant.device

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.Settings
import android.view.KeyEvent
import androidx.documentfile.provider.DocumentFile
import com.jarvis.assistant.system.HardwareInspector
import com.jarvis.core.domain.security.SensitiveContentDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader

data class InstalledAppInfo(
    val label: String,
    val packageName: String
)

/**
 * Permission-compliant Android device control suite using official Android APIs,
 * Intents, AudioManager, CameraManager, and Storage Access Framework (SAF).
 * Never requires root or bypasses Android security boundaries.
 */
class AndroidDeviceController(private val context: Context) {
    private val appContext = context.applicationContext
    private var flashlightOn = false

    fun listLaunchableApps(): List<InstalledAppInfo> {
        val pm = appContext.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return runCatching {
            pm.queryIntentActivities(intent, 0)
                .map { ri ->
                    InstalledAppInfo(
                        label = ri.loadLabel(pm)?.toString().orEmpty(),
                        packageName = ri.activityInfo.packageName
                    )
                }
                .distinctBy { it.packageName }
                .sortedBy { it.label.lowercase() }
        }.getOrDefault(emptyList())
    }

    fun openApp(query: String): Result<String> {
        val pm = appContext.packageManager
        val q = query.trim().lowercase()
        // Direct package match
        pm.getLaunchIntentForPackage(query.trim())?.let { launchIntent ->
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(launchIntent)
            return Result.success("Opened application $query")
        }
        val apps = listLaunchableApps()
        val match = apps.firstOrNull { it.label.lowercase() == q }
            ?: apps.firstOrNull { it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q) }
            ?: return Result.failure(IllegalArgumentException("Could not find installed app matching '$query'."))

        val intent = pm.getLaunchIntentForPackage(match.packageName)
            ?: return Result.failure(IllegalStateException("App '${match.label}' has no launchable activity."))
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        appContext.startActivity(intent)
        return Result.success("Launched ${match.label} (${match.packageName})")
    }

    fun openWebsite(url: String): Result<String> = runCatching {
        val normalized = if (url.startsWith("http://", true) || url.startsWith("https://", true)) url else "https://$url"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(normalized)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        appContext.startActivity(intent)
        "Opened $normalized in browser"
    }

    fun adjustMediaVolume(value: String): Result<String> = runCatching {
        val am = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val current = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        when (val v = value.trim().lowercase()) {
            "up" -> {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                "Increased media volume"
            }
            "down" -> {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                "Decreased media volume"
            }
            "mute" -> {
                am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, AudioManager.FLAG_SHOW_UI)
                "Muted media volume"
            }
            else -> {
                val pct = v.toIntOrNull()?.coerceIn(0, 100)
                    ?: error("Unrecognized volume value '$value' (current ${(current * 100) / max}%)")
                val target = ((pct / 100f) * max).toInt().coerceIn(0, max)
                am.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI)
                "Set media volume to $pct%"
            }
        }
    }

    fun getMediaVolumePercent(): Int {
        val am = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return 50
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        return ((cur * 100f) / max).toInt().coerceIn(0, 100)
    }

    fun controlMediaPlayback(command: String): Result<String> = runCatching {
        val am = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val keyCode = when (command.lowercase()) {
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "pause", "stop" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous", "prev" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        "Sent media playback command: $command"
    }

    fun setFlashlight(enable: Boolean): Result<String> = runCatching {
        val cm = appContext.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val flashCamId = cm.cameraIdList.firstOrNull { id ->
            cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: error("No camera flash hardware available on this device.")
        cm.setTorchMode(flashCamId, enable)
        flashlightOn = enable
        if (enable) "Flashlight turned ON" else "Flashlight turned OFF"
    }

    fun isFlashlightOn(): Boolean = flashlightOn

    fun openSettings(section: String): Result<String> = runCatching {
        val action = when (section.lowercase()) {
            "wifi", "wi-fi" -> Settings.ACTION_WIFI_SETTINGS
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "display" -> Settings.ACTION_DISPLAY_SETTINGS
            "accessibility" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            "battery" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            "sound", "volume" -> Settings.ACTION_SOUND_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        appContext.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        "Opened Android ${section.ifBlank { "main" }} settings"
    }

    fun setAlarm(hour: Int, minute: Int, label: String): Result<String> = runCatching {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23))
            putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
            putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "JARVIS Alarm" })
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        appContext.startActivity(intent)
        "Prepared alarm for %02d:%02d (%s)".format(hour, minute, label)
    }

    fun setTimer(seconds: Int, label: String): Result<String> = runCatching {
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds.coerceAtLeast(1))
            putExtra(AlarmClock.EXTRA_MESSAGE, label.ifBlank { "JARVIS Timer" })
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        appContext.startActivity(intent)
        "Prepared timer for $seconds seconds ($label)"
    }

    fun draftSmsMessage(recipient: String, body: String): Result<String> = runCatching {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(recipient)}")).apply {
            putExtra("sms_body", body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        appContext.startActivity(intent)
        "Opened SMS draft to $recipient for your review and send"
    }

    fun prepareEmail(to: String, subject: String, body: String): Result<String> = runCatching {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${Uri.encode(to)}")).apply {
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        appContext.startActivity(intent)
        "Opened email draft to $to for your review and send"
    }

    fun openMaps(destination: String): Result<String> = runCatching {
        val uri = Uri.parse("geo:0,0?q=${Uri.encode(destination)}")
        val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        appContext.startActivity(intent)
        "Opened Maps for $destination"
    }

    fun readDeviceStatusSummary(metric: String = "all"): String {
        val hw = HardwareInspector.inspect(appContext)
        return when (metric.lowercase()) {
            "battery" -> "Battery is at ${hw.batteryPercent}% (${if (hw.isCharging) "charging" else "on battery"})."
            "storage" -> "Available internal storage: ${hw.freeStorageMb} MB (${String.format("%.1f", hw.freeStorageMb / 1024f)} GB)."
            else -> buildString {
                appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${hw.sdkInt})")
                appendLine("Battery: ${hw.batteryPercent}% (${if (hw.isCharging) "Charging" else "Discharging"})")
                appendLine("Memory: ${hw.availableRamMb} MB free / ${hw.totalRamMb} MB total RAM")
                appendLine("Storage: ${hw.freeStorageMb} MB available")
                append("CPU: ${hw.cpuCores} cores (${hw.supportedAbis.firstOrNull() ?: "unknown"})")
            }
        }
    }

    suspend fun readAndSummarizeAuthorizedDocument(uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val doc = DocumentFile.fromSingleUri(appContext, uri)
            val name = doc?.name ?: uri.lastPathSegment ?: "Document"
            val text = appContext.contentResolver.openInputStream(uri)?.use { stream ->
                BufferedReader(InputStreamReader(stream)).use { br ->
                    buildString {
                        var line: String?
                        var chars = 0
                        while (br.readLine().also { line = it } != null && chars < 12_000) {
                            appendLine(line)
                            chars += line!!.length
                        }
                    }
                }
            } ?: error("Cannot read authorized file stream")

            val redacted = SensitiveContentDetector.redactSensitiveText(text)
            val lines = redacted.lines().filter { it.isNotBlank() }
            val preview = lines.take(8).joinToString("\n")
            "Document '$name' (${redacted.length} chars, ${lines.size} lines):\n$preview"
        }
    }

    fun deleteAuthorizedDocument(uri: Uri): Result<String> = runCatching {
        val doc = DocumentFile.fromSingleUri(appContext, uri)
            ?: error("Unable to resolve authorized SAF file")
        val name = doc.name ?: uri.toString()
        if (doc.delete()) "Deleted authorized file '$name'" else error("Android denied deletion for '$name'")
    }
}
