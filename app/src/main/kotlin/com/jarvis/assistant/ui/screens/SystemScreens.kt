package com.jarvis.assistant.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jarvis.assistant.system.PermissionInspector
import com.jarvis.assistant.ui.components.HudCard
import com.jarvis.assistant.ui.components.HudScreenScaffold
import com.jarvis.assistant.ui.theme.JarvisColors
import com.jarvis.assistant.ui.viewmodel.JarvisViewModel
import com.jarvis.core.domain.model.*
import java.text.SimpleDateFormat
import java.util.*

/** Screen 16: Remote Device Pairing & Authenticated LAN Dashboard Control */
@Composable
fun RemotePairingScreen(viewModel: JarvisViewModel, onBack: () -> Unit) {
    val remoteState by viewModel.remoteServerState.collectAsStateWithLifecycle()
    val devices by viewModel.pairedDevices.collectAsStateWithLifecycle()

    HudScreenScaffold(
        title = "REMOTE ACCESS (LAN/VPN)",
        subtitle = "Disabled by Default • Pairing + Expiring Tokens",
        isOfflineFeature = false,
        onBack = onBack,
        onEmergencyStop = viewModel::emergencyStop
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            HudCard(borderColor = if (remoteState.isRunning) JarvisColors.AmberWarn else JarvisColors.BorderCyan) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Local Wi-Fi Remote Dashboard", fontWeight = FontWeight.Bold, color = JarvisColors.NeonCyan)
                        Text("Control JARVIS from another phone or iPad on the same Wi-Fi or your private VPN (WireGuard/Tailscale). Never exposes unauthenticated public control.", fontSize = 12.sp, color = JarvisColors.TextSecondary)
                    }
                    Switch(checked = remoteState.isRunning, onCheckedChange = { viewModel.toggleRemoteDashboard(it) })
                }

                if (remoteState.isRunning) {
                    Spacer(Modifier.height(10.dp))
                    Text("Dashboard URL: ${remoteState.bindUrl}", fontFamily = FontFamily.Monospace, color = JarvisColors.EmeraldOk, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "One-Time 6-Digit Pairing Code: ${remoteState.activePairingCode.ifBlank { "(consumed — tap Regenerate)" }}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 16.sp,
                        color = JarvisColors.NeonCyan,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = viewModel::regeneratePairingCode) { Text("New Pairing Code") }
                        OutlinedButton(onClick = viewModel::revokeAllRemoteDevices) { Text("Revoke All", color = JarvisColors.CrimsonDanger) }
                    }
                }
            }

            HudCard {
                Text("PAIRED DEVICES & SESSION LOG (${devices.size})", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                if (devices.isEmpty()) {
                    Text("No paired remote devices yet.", fontSize = 12.sp, color = JarvisColors.TextSecondary)
                } else {
                    devices.forEach { dev ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${dev.deviceName} ${if (dev.isRevoked) "[REVOKED]" else "[ACTIVE]"}", fontWeight = FontWeight.Bold, color = if (dev.isRevoked) JarvisColors.CrimsonDanger else JarvisColors.EmeraldOk)
                                Text("Last IP: ${dev.lastIp.ifBlank { "n/a" }} • Token expires in 24h", fontSize = 11.sp, color = JarvisColors.TextSecondary)
                            }
                            if (!dev.isRevoked) {
                                TextButton(onClick = { viewModel.revokeRemoteDevice(dev.id) }) { Text("Revoke", color = JarvisColors.CrimsonDanger) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Screen 17: Privacy & Permissions Center */
@Composable
fun PrivacyPermissionsCenterScreen(
    viewModel: JarvisViewModel,
    onRequestRuntimePermissions: () -> Unit,
    onOpenAccessibilityDiagnostics: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val perms by viewModel.permissions.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { viewModel.refreshSystemStatus() }

    HudScreenScaffold(
        title = "PRIVACY & PERMISSIONS",
        subtitle = "Zero Surveillance • Explicit User Grants Only",
        isOfflineFeature = true,
        onBack = onBack,
        onEmergencyStop = viewModel::emergencyStop
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            HudCard {
                Text("PRIVACY CONTROLS", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                SettingToggleRow("Local-Only Processing Mode", "Never transmits prompts to cloud APIs.", settings.localOnlyMode) { v ->
                    viewModel.updateSettings { viewModel.container.preferences.setLocalOnlyMode(v) }
                }
                SettingToggleRow("Private Conversation Mode", "Chat messages are kept in volatile RAM only.", settings.privateConversationMode) { v ->
                    viewModel.updateSettings { viewModel.container.preferences.setPrivateMode(v) }
                }
                SettingToggleRow("Biometric Application Lock", "Require fingerprint/face unlock when opening JARVIS.", settings.biometricLockEnabled) { v ->
                    viewModel.updateSettings { viewModel.container.preferences.setBiometricLock(v) }
                }
            }

            HudCard {
                Text("ANDROID PERMISSION DASHBOARD", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                PermissionRow("Microphone (Voice & Wake Word)", perms.microphoneGranted, onRequestRuntimePermissions)
                PermissionRow("Notifications (Foreground & Reminders)", perms.notificationsGranted, onRequestRuntimePermissions)
                PermissionRow("Calendar (Opt-in Daily Briefing)", perms.calendarGranted, onRequestRuntimePermissions)
                PermissionRow("Floating Overlay (Bubble & Watch Indicator)", perms.overlayGranted) { PermissionInspector.openOverlaySettings(context) }
                PermissionRow(
                    "Accessibility (${perms.accessibilityHealth.displayName})",
                    perms.accessibilityConnectedLive
                ) { PermissionInspector.openAccessibilitySettings(context) }
                PermissionRow("Notification Access (Opt-in Reader)", perms.notificationListenerEnabled) { PermissionInspector.openNotificationListenerSettings(context) }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onOpenAccessibilityDiagnostics) { Text("Accessibility Diagnostics", fontSize = 12.sp) }
                    OutlinedButton(onClick = viewModel::refreshSystemStatus) { Text("Refresh", fontSize = 12.sp) }
                }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(onClick = { PermissionInspector.openAppDetailsSettings(context) }) { Text("Open App Info (Restricted Settings)", fontSize = 12.sp) }
            }

            HudCard(borderColor = JarvisColors.CrimsonDanger) {
                Text("SECURE DATA ERASURE", color = JarvisColors.CrimsonDanger, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = viewModel::wipeAllMemories) { Text("Wipe Memories", color = JarvisColors.CrimsonDanger) }
                    OutlinedButton(onClick = {
                        viewModel.container.crypto.clearAllSecrets()
                        viewModel.showNotice("All Keystore API keys erased.")
                    }) { Text("Erase API Keys", color = JarvisColors.CrimsonDanger) }
                }
            }
        }
    }
}

/** Screen 21: Accessibility Diagnostic Center */
@Composable
fun AccessibilityDiagnosticScreen(
    viewModel: JarvisViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val report by viewModel.accessibilityHealth.collectAsStateWithLifecycle()
    val telemetry = report.telemetry
    val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US) }
    fun fmtTs(ms: Long?): String = if (ms == null) "Never" else fmt.format(Date(ms))
    var exportedPreview by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) { viewModel.refreshSystemStatus() }

    val healthColor = when (report.healthStatus) {
        AccessibilityHealthStatus.CONNECTED_HEALTHY -> JarvisColors.EmeraldOk
        AccessibilityHealthStatus.CONNECTED_WITH_ERRORS -> JarvisColors.SoftCyan
        AccessibilityHealthStatus.ENABLED_BUT_DISCONNECTED -> JarvisColors.AmberWarn
        AccessibilityHealthStatus.NOT_ENABLED -> JarvisColors.CrimsonDanger
    }

    HudScreenScaffold(
        title = "ACCESSIBILITY DIAGNOSTICS",
        subtitle = "Sanitized Service Health & Binding Monitor",
        isOfflineFeature = true,
        onBack = onBack,
        onEmergencyStop = viewModel::emergencyStop
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            HudCard(borderColor = healthColor) {
                Text("SERVICE HEALTH: ${report.healthStatus.displayName.uppercase()}", color = healthColor, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                Text(report.diagnosisSummary, fontSize = 13.sp)
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        onClick = { PermissionInspector.openAccessibilitySettings(context) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text("Accessibility Settings", fontSize = 11.sp, maxLines = 1) }
                    OutlinedButton(
                        onClick = viewModel::refreshSystemStatus,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) { Text("Refresh", fontSize = 11.sp, maxLines = 1) }
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = { PermissionInspector.openAppDetailsSettings(context) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text("App Info (Restricted)", fontSize = 11.sp, maxLines = 1) }
                    OutlinedButton(
                        onClick = {
                            val logText = viewModel.buildSanitizedAccessibilityExport()
                            exportedPreview = logText
                            val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(android.content.Intent.EXTRA_SUBJECT, "JARVIS Accessibility Sanitized Diagnostics")
                                putExtra(android.content.Intent.EXTRA_TEXT, logText)
                                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            runCatching { context.startActivity(android.content.Intent.createChooser(shareIntent, "Export Sanitized Diagnostic Logs")) }
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text("Export Logs", fontSize = 11.sp, maxLines = 1) }
                }
            }

            HudCard {
                Text("LIVE BINDING & PERMISSION MATRIX", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                DiagnosticRow("Permission in Settings.Secure", if (report.enabledInSecureSettings) "ENABLED" else "NOT ENABLED", report.enabledInSecureSettings)
                DiagnosticRow("Listed in AccessibilityManager", if (report.listedInAccessibilityManager) "YES" else "NO", report.listedInAccessibilityManager)
                DiagnosticRow("Actual Live Service Connection", if (report.serviceConnectedLive) "CONNECTED" else "DISCONNECTED", report.serviceConnectedLive)
                DiagnosticRow("Last Successful Connection", fmtTs(telemetry.lastConnectedAtMs), telemetry.lastConnectedAtMs != null)
                DiagnosticRow("Last Disconnection", fmtTs(telemetry.lastDisconnectedAtMs), telemetry.lastDisconnectedAtMs == null)
                DiagnosticRow("Reconnect Count", telemetry.reconnectCount.toString(), true)
            }

            HudCard {
                Text("EVENT & ERROR TELEMETRY (SANITIZED)", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                DiagnosticRow("Last Received Event", "${telemetry.lastEventTypeName} @ ${fmtTs(telemetry.lastEventAtMs)}", telemetry.lastEventAtMs != null)
                DiagnosticRow("Last Event Package", telemetry.lastEventPackage, true)
                DiagnosticRow("Total Events Processed", telemetry.totalEventsProcessed.toString(), true)
                DiagnosticRow("Last Exception / Error", telemetry.lastError ?: "None", telemetry.lastError == null)
                DiagnosticRow("Android Version", report.androidVersionLabel, true)
                DiagnosticRow("Device Manufacturer & Model", report.deviceLabel, true)
            }

            HudCard {
                Text("TROUBLESHOOTING STEPS", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                report.recommendedSteps.forEach { step ->
                    Text("• $step", fontSize = 12.sp, modifier = Modifier.padding(vertical = 2.dp))
                }
                Spacer(Modifier.height(4.dp))
                Text("Privacy Guarantee: Exported diagnostic logs never contain API keys, passwords, OTPs, or screen text.", fontSize = 11.sp, color = JarvisColors.EmeraldOk)
            }
        }
    }

    exportedPreview?.let { text ->
        AlertDialog(
            onDismissRequest = { exportedPreview = null },
            title = { Text("Sanitized Diagnostic Export") },
            text = {
                Text(text, fontFamily = FontFamily.Monospace, fontSize = 11.sp, modifier = Modifier.verticalScroll(rememberScrollState()))
            },
            confirmButton = { Button(onClick = { exportedPreview = null }) { Text("Close") } }
        )
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String, ok: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 12.sp, color = JarvisColors.TextSecondary, modifier = Modifier.weight(1f))
        Text(
            value,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            color = if (ok) JarvisColors.SoftCyan else JarvisColors.AmberWarn
        )
    }
}

@Composable
private fun PermissionRow(label: String, granted: Boolean, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 13.sp)
            Text(if (granted) "GRANTED" else "NOT GRANTED", fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = if (granted) JarvisColors.EmeraldOk else JarvisColors.AmberWarn)
        }
        TextButton(onClick = onAction) { Text(if (granted) "Manage" else "Grant") }
    }
}

/** Screen 18: Performance Settings (Lite / Balanced / Advanced + Low-End Device Optimization) */
@Composable
fun PerformanceSettingsScreen(viewModel: JarvisViewModel, onBack: () -> Unit) {
    val hw by viewModel.hardware.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    HudScreenScaffold(
        title = "PERFORMANCE & RAM",
        subtitle = "Optimized for 3–4 GB RAM Android Devices",
        isOfflineFeature = true,
        onBack = onBack,
        onEmergencyStop = viewModel::emergencyStop
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            HudCard {
                Text("DETECTED HARDWARE", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                Text("RAM: ${hw.availableRamMb} MB free / ${hw.totalRamMb} MB total", fontSize = 13.sp)
                Text("CPU: ${hw.cpuCores} cores • ABIs: ${hw.supportedAbis.joinToString()}", fontSize = 12.sp)
                Text("Android API: ${hw.sdkInt} • Free Storage: ${hw.freeStorageMb} MB • Thermal Throttled: ${hw.isThermalThrottled}", fontSize = 12.sp)
                Text("Auto-Recommended Profile: ${hw.recommendedProfile.displayName}", color = JarvisColors.EmeraldOk, fontWeight = FontWeight.Bold)
            }

            HudCard {
                Text("SELECT PERFORMANCE PROFILE", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                PerformanceProfile.entries.forEach { profile ->
                    val selected = settings.performanceProfile == profile
                    OutlinedCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .clickable { viewModel.updateSettings { viewModel.container.preferences.setPerformanceProfile(profile) } },
                        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) JarvisColors.NeonCyan else JarvisColors.BorderCyan),
                        colors = CardDefaults.outlinedCardColors(containerColor = JarvisColors.DeepNavy)
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(profile.displayName, fontWeight = FontWeight.Bold, color = if (selected) JarvisColors.NeonCyan else JarvisColors.TextPrimary)
                            Text(profile.description, fontSize = 12.sp, color = JarvisColors.TextSecondary)
                        }
                    }
                }
            }

            HudCard {
                SettingToggleRow("Low-Performance Animation Mode", "Disables rotating Arc Core glows to save battery & GPU.", settings.lowPerformanceMode) { v ->
                    viewModel.updateSettings { viewModel.container.preferences.setLowPerformanceMode(v) }
                }
                SettingToggleRow("Auto-Unload Idle Local Models", "Frees RAM automatically under memory pressure.", settings.autoUnloadIdleModels) { v ->
                    viewModel.updateSettings { viewModel.container.preferences.setAutoUnloadModels(v) }
                }
                SettingToggleRow("Battery-Aware WorkManager Scheduling", "Defers scheduled routines when battery is critically low.", settings.batteryAwareScheduling) { v ->
                    viewModel.updateSettings { viewModel.container.preferences.setBatteryAwareScheduling(v) }
                }
            }
        }
    }
}

/** Screen 19: Activity, Audit & Error Logs */
@Composable
fun ActivityLogsScreen(viewModel: JarvisViewModel, onBack: () -> Unit) {
    val logs by viewModel.activityLogs.collectAsStateWithLifecycle()
    var filterSeverity by remember { mutableStateOf<LogSeverity?>(null) }
    val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    val filtered = remember(logs, filterSeverity) {
        logs.filter { filterSeverity == null || it.severity == filterSeverity }
    }

    HudScreenScaffold(
        title = "ACTIVITY & AUDIT LOGS",
        subtitle = "${logs.size} Recorded Events",
        isOfflineFeature = true,
        onBack = onBack,
        onEmergencyStop = viewModel::emergencyStop,
        actions = {
            IconButton(onClick = viewModel::clearLogs) {
                Icon(Icons.Default.DeleteSweep, contentDescription = "Clear Logs", tint = JarvisColors.TextSecondary)
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(12.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = filterSeverity == null, onClick = { filterSeverity = null }, label = { Text("All", fontSize = 11.sp) })
                FilterChip(selected = filterSeverity == LogSeverity.SECURITY, onClick = { filterSeverity = LogSeverity.SECURITY }, label = { Text("Security", fontSize = 11.sp) })
                FilterChip(selected = filterSeverity == LogSeverity.WARN, onClick = { filterSeverity = LogSeverity.WARN }, label = { Text("Warn", fontSize = 11.sp) })
                FilterChip(selected = filterSeverity == LogSeverity.ERROR, onClick = { filterSeverity = LogSeverity.ERROR }, label = { Text("Error", fontSize = 11.sp) })
            }
            Spacer(Modifier.height(8.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(filtered, key = { it.id }) { entry ->
                    val color = when (entry.severity) {
                        LogSeverity.SECURITY -> JarvisColors.CrimsonDanger
                        LogSeverity.ERROR -> JarvisColors.CrimsonDanger
                        LogSeverity.WARN -> JarvisColors.AmberWarn
                        else -> JarvisColors.SoftCyan
                    }
                    HudCard(borderColor = color.copy(alpha = 0.5f)) {
                        Text(
                            "${fmt.format(Date(entry.timestampMs))} • [${entry.category.name}/${entry.severity.name}] ${entry.title}",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = color
                        )
                        Text(entry.detail, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

/** Screen 20: General Settings, Voice/STT Engine, Personality & Open-Source Licenses */
@Composable
fun GeneralSettingsScreen(viewModel: JarvisViewModel, onBack: () -> Unit) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var wakeWord by remember(settings.wakeWord) { mutableStateOf(settings.wakeWord) }
    var searchUrl by remember(settings.searchProviderEndpoint) { mutableStateOf(settings.searchProviderEndpoint) }

    HudScreenScaffold(
        title = "GENERAL SETTINGS",
        subtitle = "Personality, Voice Engines, Search & Licenses",
        isOfflineFeature = true,
        onBack = onBack,
        onEmergencyStop = viewModel::emergencyStop
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            HudCard {
                Text("ASSISTANT PERSONALITY", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                AssistantPersonality.entries.forEach { p ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable {
                            viewModel.updateSettings { viewModel.container.preferences.setPersonality(p) }
                        }
                    ) {
                        RadioButton(selected = settings.personality == p, onClick = {
                            viewModel.updateSettings { viewModel.container.preferences.setPersonality(p) }
                        })
                        Text(p.displayName)
                    }
                }
            }

            HudCard {
                Text("VOICE, WAKE WORD & STT ENGINE", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = wakeWord,
                    onValueChange = {
                        wakeWord = it
                        viewModel.updateSettings { viewModel.container.preferences.setWakeWord(it) }
                    },
                    label = { Text("Wake Word") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                SttEngineType.entries.forEach { stt ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable {
                            viewModel.updateSettings { viewModel.container.preferences.setSttEngine(stt) }
                        }
                    ) {
                        RadioButton(selected = settings.sttEngine == stt, onClick = {
                            viewModel.updateSettings { viewModel.container.preferences.setSttEngine(stt) }
                        })
                        Column {
                            Text(stt.displayName, fontSize = 13.sp)
                            Text(if (stt.requiresInternet) "May require internet connection" else "100% offline local engine", fontSize = 11.sp, color = if (stt.requiresInternet) JarvisColors.AmberWarn else JarvisColors.EmeraldOk)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { viewModel.toggleBackgroundVoiceService(true) }) { Text("Start BG Wake Word") }
                    OutlinedButton(onClick = { viewModel.toggleBackgroundVoiceService(false) }) { Text("Stop BG Service") }
                }
                Spacer(Modifier.height(8.dp))
                Text("TTS Speed: ${String.format("%.2f", settings.ttsSpeechRate)}x", fontSize = 12.sp)
                Slider(value = settings.ttsSpeechRate, onValueChange = { v -> viewModel.updateSettings { viewModel.container.preferences.setTtsRate(v) } }, valueRange = 0.6f..1.8f)
                Text("TTS Pitch: ${String.format("%.2f", settings.ttsPitch)}x", fontSize = 12.sp)
                Slider(value = settings.ttsPitch, onValueChange = { v -> viewModel.updateSettings { viewModel.container.preferences.setTtsPitch(v) } }, valueRange = 0.6f..1.6f)
            }

            HudCard {
                Text("INTERNET RESEARCH PROVIDER", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = searchUrl,
                    onValueChange = {
                        searchUrl = it
                        viewModel.updateSettings { viewModel.container.preferences.setSearchEndpoint(it) }
                    },
                    label = { Text("Search Endpoint (Default: DuckDuckGo Instant Answer)") },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            HudCard {
                Text("OPEN-SOURCE LICENSES & VERSION", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                Text("JARVIS Android v1.0.0 — Free, Ad-Free, Local-First Personal AI Assistant", fontWeight = FontWeight.Bold)
                Text(
                    "Core Open-Source Components:\n" +
                        "• Kotlin, Coroutines, Serialization — Apache-2.0\n" +
                        "• AndroidX Jetpack Compose, Material 3, Room, WorkManager, Security — Apache-2.0\n" +
                        "• OkHttp — Apache-2.0\n" +
                        "• Vosk Android Offline STT — Apache-2.0\n" +
                        "• MediaPipe Tasks GenAI — Apache-2.0\n" +
                        "• Google ML Kit On-Device Text Recognition — Google ML Kit Terms",
                    fontSize = 11.sp,
                    color = JarvisColors.TextSecondary
                )
            }
        }
    }
}

@Composable
private fun SettingToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(subtitle, fontSize = 11.sp, color = JarvisColors.TextSecondary)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
