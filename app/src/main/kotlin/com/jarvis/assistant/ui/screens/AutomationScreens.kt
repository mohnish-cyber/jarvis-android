package com.jarvis.assistant.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jarvis.assistant.ui.components.HudCard
import com.jarvis.assistant.ui.components.HudScreenScaffold
import com.jarvis.assistant.ui.navigation.JarvisRoutes
import com.jarvis.assistant.ui.theme.JarvisColors
import com.jarvis.assistant.ui.viewmodel.JarvisViewModel
import com.jarvis.assistant.workflow.WatchSessionStatus
import com.jarvis.core.domain.model.*

/** Screen 6: Device Control Dashboard */
@Composable
fun DeviceControlDashboardScreen(
    viewModel: JarvisViewModel,
    onPickDocumentForSummary: () -> Unit,
    onBack: () -> Unit
) {
    val hw by viewModel.hardware.collectAsStateWithLifecycle()
    val apps by viewModel.installedApps.collectAsStateWithLifecycle()
    val notifications by viewModel.activeNotifications.collectAsStateWithLifecycle()
    val docSummary by viewModel.documentSummary.collectAsStateWithLifecycle()
    var appFilter by remember { mutableStateOf("") }
    var volumePct by remember { mutableFloatStateOf(viewModel.container.deviceController.getMediaVolumePercent().toFloat()) }
    var torchOn by remember { mutableStateOf(viewModel.container.deviceController.isFlashlightOn()) }
    var mapDest by remember { mutableStateOf("") }
    var urlInput by remember { mutableStateOf("") }

    HudScreenScaffold(
        title = "DEVICE CONTROL",
        subtitle = "Official Android APIs & Intents • No Root Required",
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
                Text("DEVICE TELEMETRY", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                Text(viewModel.container.deviceController.readDeviceStatusSummary("all"), fontSize = 12.sp)
            }

            HudCard {
                Text("HARDWARE & MEDIA CONTROLS", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(8.dp))
                Text("Media Volume: ${volumePct.toInt()}%", fontSize = 12.sp)
                Slider(
                    value = volumePct,
                    onValueChange = { volumePct = it },
                    onValueChangeFinished = {
                        viewModel.runDeviceQuickAction { viewModel.container.deviceController.adjustMediaVolume(volumePct.toInt().toString()) }
                    },
                    valueRange = 0f..100f
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { viewModel.runDeviceQuickAction { viewModel.container.deviceController.controlMediaPlayback("previous") } }, modifier = Modifier.weight(1f)) { Text("Prev", fontSize = 11.sp) }
                    OutlinedButton(onClick = { viewModel.runDeviceQuickAction { viewModel.container.deviceController.controlMediaPlayback("toggle") } }, modifier = Modifier.weight(1f)) { Text("Play/Pause", fontSize = 11.sp) }
                    OutlinedButton(onClick = { viewModel.runDeviceQuickAction { viewModel.container.deviceController.controlMediaPlayback("next") } }, modifier = Modifier.weight(1f)) { Text("Next", fontSize = 11.sp) }
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val next = !torchOn
                            torchOn = next
                            viewModel.runDeviceQuickAction { viewModel.container.deviceController.setFlashlight(next) }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (torchOn) "Flashlight: ON" else "Flashlight: OFF")
                    }
                    OutlinedButton(
                        onClick = { viewModel.runDeviceQuickAction { viewModel.container.deviceController.setTimer(300, "JARVIS 5-Min Timer") } },
                        modifier = Modifier.weight(1f)
                    ) { Text("5-Min Timer") }
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { viewModel.runDeviceQuickAction { viewModel.container.deviceController.openSettings("wifi") } }, modifier = Modifier.weight(1f)) { Text("Wi-Fi", fontSize = 11.sp) }
                    OutlinedButton(onClick = { viewModel.runDeviceQuickAction { viewModel.container.deviceController.openSettings("bluetooth") } }, modifier = Modifier.weight(1f)) { Text("BT", fontSize = 11.sp) }
                    OutlinedButton(onClick = { viewModel.runDeviceQuickAction { viewModel.container.deviceController.openSettings("display") } }, modifier = Modifier.weight(1f)) { Text("Display", fontSize = 11.sp) }
                    OutlinedButton(onClick = { viewModel.runDeviceQuickAction { viewModel.container.deviceController.openSettings("main") } }, modifier = Modifier.weight(1f)) { Text("Settings", fontSize = 11.sp) }
                }
            }

            HudCard {
                Text("NAVIGATION, WEB & AUTHORIZED DOCUMENTS (SAF)", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = mapDest, onValueChange = { mapDest = it }, placeholder = { Text("Maps destination") }, modifier = Modifier.weight(1f), singleLine = true)
                    Button(onClick = { if (mapDest.isNotBlank()) viewModel.runDeviceQuickAction { viewModel.container.deviceController.openMaps(mapDest) } }) { Text("Maps") }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = urlInput, onValueChange = { urlInput = it }, placeholder = { Text("https://example.com") }, modifier = Modifier.weight(1f), singleLine = true)
                    Button(onClick = { if (urlInput.isNotBlank()) viewModel.runDeviceQuickAction { viewModel.container.deviceController.openWebsite(urlInput) } }) { Text("Open") }
                }
                Spacer(Modifier.height(8.dp))
                Button(onClick = onPickDocumentForSummary, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Description, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Pick & Summarize Authorized Document (SAF)")
                }
                if (docSummary.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(docSummary, fontSize = 12.sp, color = JarvisColors.SoftCyan)
                }
            }

            HudCard {
                Text("LAUNCH INSTALLED APPS (${apps.size})", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(value = appFilter, onValueChange = { appFilter = it }, placeholder = { Text("Filter apps...") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                Spacer(Modifier.height(6.dp))
                apps.filter { appFilter.isBlank() || it.label.contains(appFilter, true) }.take(12).forEach { app ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.runDeviceQuickAction { viewModel.container.deviceController.openApp(app.packageName) } }
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(app.label, fontWeight = FontWeight.Medium)
                        Text("Launch ↗", color = JarvisColors.NeonCyan, fontSize = 12.sp)
                    }
                }
            }

            if (notifications.isNotEmpty()) {
                HudCard {
                    Text("ACTIVE NOTIFICATIONS (OPT-IN, OTPs REDACTED)", style = MaterialTheme.typography.labelMedium)
                    notifications.take(6).forEach { n ->
                        Spacer(Modifier.height(4.dp))
                        Text("• ${n.title}: ${n.text}", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

/** Screen 7: Screen Vision & Understanding */
@Composable
fun ScreenUnderstandingScreen(
    viewModel: JarvisViewModel,
    onRequestScreenCapture: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenAccessibilityDiagnostics: () -> Unit,
    onBack: () -> Unit
) {
    val health by viewModel.accessibilityHealth.collectAsStateWithLifecycle()
    val snap by viewModel.latestScreenSnapshot.collectAsStateWithLifecycle()
    val report by viewModel.screenReport.collectAsStateWithLifecycle()
    var question by remember { mutableStateOf("What is on my screen?") }

    LaunchedEffect(Unit) { viewModel.refreshSystemStatus() }

    val statusColor = when (health.healthStatus) {
        AccessibilityHealthStatus.CONNECTED_HEALTHY -> JarvisColors.EmeraldOk
        AccessibilityHealthStatus.CONNECTED_WITH_ERRORS -> JarvisColors.SoftCyan
        AccessibilityHealthStatus.ENABLED_BUT_DISCONNECTED -> JarvisColors.AmberWarn
        AccessibilityHealthStatus.NOT_ENABLED -> JarvisColors.CrimsonDanger
    }

    HudScreenScaffold(
        title = "SCREEN VISION & OCR",
        subtitle = "Accessibility Tree + On-Device ML Kit OCR",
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
            HudCard(borderColor = statusColor) {
                Text(
                    "Accessibility: ${health.healthStatus.displayName.uppercase()}",
                    color = statusColor,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(4.dp))
                Text(health.diagnosisSummary, fontSize = 12.sp, color = JarvisColors.TextSecondary)
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (health.healthStatus != AccessibilityHealthStatus.CONNECTED_HEALTHY) {
                        Button(
                            onClick = onOpenAccessibilitySettings,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Settings", fontSize = 12.sp, maxLines = 1, softWrap = false)
                        }
                    }
                    OutlinedButton(
                        onClick = onOpenAccessibilityDiagnostics,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Diagnostics", fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = onRequestScreenCapture,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Screen OCR", fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                }
            }

            HudCard {
                OutlinedTextField(
                    value = question,
                    onValueChange = { question = it },
                    label = { Text("Screen Question") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Button(
                        onClick = { viewModel.analyzeScreenNow(question) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Analyze", fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = { viewModel.analyzeScreenNow("Summarize this page") },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Summarize", fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = { viewModel.analyzeScreenNow("Find the download button") },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Find UI", fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                }
            }

            report?.let { rep ->
                HudCard(borderColor = if (rep.sanitizedSummaryPrompt.injectionDetected) JarvisColors.CrimsonDanger else JarvisColors.NeonCyan) {
                    Text("ANALYSIS REPORT", style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(rep.humanReadableSummary, fontSize = 13.sp)
                    if (rep.ocrText.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text("ON-DEVICE OCR OUTPUT:", fontSize = 11.sp, color = JarvisColors.SoftCyan, fontFamily = FontFamily.Monospace)
                        Text(rep.ocrText.take(1200), fontSize = 12.sp)
                    }
                }
            }

            if (snap.isProtectedWindow || snap.elements.isNotEmpty()) {
                HudCard {
                    Text(
                        "CAPTURED UI ELEMENTS (${snap.elements.size})${if (snap.activePackage.isNotBlank()) " • ${snap.activePackage}" else ""}",
                        style = MaterialTheme.typography.labelMedium
                    )
                    Spacer(Modifier.height(4.dp))
                    if (snap.isProtectedWindow) {
                        Text("Protected window detected (${snap.activePackage}) — inspection withheld for privacy.", color = JarvisColors.AmberWarn, fontSize = 12.sp)
                    } else {
                        snap.elements.take(15).forEach { el ->
                            Text("• ${el.bestLabel} (${el.viewId.substringAfterLast('/')}) [${if (el.clickable) "clickable" else "label"}]", fontSize = 12.sp)
                        }
                    }
                }
            } else {
                Text(
                    "Tip: Protected/banking screens and password fields are always excluded automatically. Tap 'Analyze' or switch to another app while Accessibility is connected to inspect live UI elements.",
                    fontSize = 11.sp,
                    color = JarvisColors.TextSecondary,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }
    }
}

/** Screen 8: Watch Mode Recording Screen (Learn-by-Watching Stages A & B) */
@Composable
fun WatchModeScreen(
    viewModel: JarvisViewModel,
    onNavigate: (String) -> Unit,
    onBack: () -> Unit
) {
    val watch by viewModel.watchState.collectAsStateWithLifecycle()
    val a11y by viewModel.accessibilityConnected.collectAsStateWithLifecycle()
    var narrationText by remember { mutableStateOf("") }
    var wfName by remember { mutableStateOf("Morning Routine") }
    var wfTrigger by remember { mutableStateOf("morning routine") }
    var wfDesc by remember { mutableStateOf("") }
    var manualApp by remember { mutableStateOf("com.android.settings") }
    var manualLabel by remember { mutableStateOf("Wi-Fi") }

    val borderColor = when (watch.status) {
        WatchSessionStatus.RECORDING -> JarvisColors.CrimsonDanger
        WatchSessionStatus.PAUSED -> JarvisColors.AmberWarn
        WatchSessionStatus.READY_TO_SAVE -> JarvisColors.EmeraldOk
        WatchSessionStatus.IDLE -> JarvisColors.BorderCyan
    }

    HudScreenScaffold(
        title = "WATCH MODE (LEARN)",
        subtitle = "Visible Recording • Passwords & OTPs Excluded",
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
            HudCard(borderColor = borderColor) {
                Text("STATUS: ${watch.status.name}", color = borderColor, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(watch.statusMessage, fontSize = 13.sp)
                Text("Captured events: ${watch.events.size} • Auto-redacted sensitive events: ${watch.redactedCount}", fontSize = 12.sp, color = JarvisColors.TextSecondary)
                if (!a11y) {
                    Text("Tip: Enable JARVIS Accessibility Service to automatically capture taps across other apps, or add steps manually below.", fontSize = 11.sp, color = JarvisColors.AmberWarn)
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (watch.status) {
                        WatchSessionStatus.IDLE, WatchSessionStatus.READY_TO_SAVE -> {
                            Button(
                                onClick = viewModel::startWatchMode,
                                colors = ButtonDefaults.buttonColors(containerColor = JarvisColors.CrimsonDanger, contentColor = MaterialTheme.colorScheme.onError)
                            ) { Text("Start Watching") }
                        }
                        WatchSessionStatus.RECORDING -> {
                            OutlinedButton(onClick = viewModel::pauseWatchMode) { Text("Pause") }
                            Button(onClick = { viewModel.stopAndCompileWatch(wfName) }) { Text("Stop & Compile") }
                        }
                        WatchSessionStatus.PAUSED -> {
                            Button(onClick = viewModel::resumeWatchMode) { Text("Resume") }
                            OutlinedButton(onClick = { viewModel.stopAndCompileWatch(wfName) }) { Text("Stop & Compile") }
                        }
                    }
                }
            }

            if (watch.status == WatchSessionStatus.RECORDING) {
                HudCard {
                    Text("ADD VOICE / TEXT NARRATION OR DEMO ACTION", style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(value = narrationText, onValueChange = { narrationText = it }, placeholder = { Text("Explain what this step does...") }, modifier = Modifier.weight(1f), singleLine = true)
                        Button(onClick = {
                            if (narrationText.isNotBlank()) {
                                viewModel.addWatchNarration(narrationText)
                                narrationText = ""
                            }
                        }) { Text("Attach") }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(value = manualApp, onValueChange = { manualApp = it }, label = { Text("App Package") }, modifier = Modifier.weight(1f), singleLine = true)
                        OutlinedTextField(value = manualLabel, onValueChange = { manualLabel = it }, label = { Text("Element Label") }, modifier = Modifier.weight(1f), singleLine = true)
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { viewModel.addDemoStepManually(DemonstrationEventType.APP_SWITCH, manualApp, "") }) { Text("+ Open App", fontSize = 11.sp) }
                        OutlinedButton(onClick = { viewModel.addDemoStepManually(DemonstrationEventType.CLICK, manualApp, manualLabel) }) { Text("+ Tap Element", fontSize = 11.sp) }
                        OutlinedButton(onClick = { viewModel.addDemoStepManually(DemonstrationEventType.SCROLL_DOWN, manualApp, "") }) { Text("+ Scroll", fontSize = 11.sp) }
                    }
                }
            }

            // Stage B/C Save Compiled Workflow Card
            watch.lastCompilation?.let { compiled ->
                HudCard(borderColor = JarvisColors.EmeraldOk) {
                    Text("COMPILED WORKFLOW READY (${compiled.workflow.steps.size} STEPS)", color = JarvisColors.EmeraldOk, fontWeight = FontWeight.Bold)
                    if (compiled.clarificationsNeeded.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        compiled.clarificationsNeeded.forEach { c ->
                            Text("⚠ $c", color = JarvisColors.AmberWarn, fontSize = 12.sp)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = wfName, onValueChange = { wfName = it }, label = { Text("Workflow Name") }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(value = wfTrigger, onValueChange = { wfTrigger = it }, label = { Text("Voice Trigger Phrase") }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(value = wfDesc, onValueChange = { wfDesc = it }, label = { Text("Description (optional)") }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = {
                            viewModel.saveCompiledWorkflow(wfName, wfTrigger, wfDesc)
                            onNavigate(JarvisRoutes.WORKFLOW_LIBRARY)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = JarvisColors.EmeraldOk, contentColor = JarvisColors.DeepBlack)
                    ) { Text("Save Versioned Workflow", fontWeight = FontWeight.Bold) }
                }
            }

            if (watch.events.isNotEmpty()) {
                HudCard {
                    Text("CAPTURED TIMELINE (${watch.events.size})", style = MaterialTheme.typography.labelMedium)
                    watch.events.takeLast(15).forEach { ev ->
                        Text("• ${ev.eventType.name}: ${ev.textLabel.ifBlank { ev.packageName }.ifBlank { ev.narration }}", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

/** Screen 9: Workflow Library */
@Composable
fun WorkflowLibraryScreen(
    viewModel: JarvisViewModel,
    onEditWorkflow: (String) -> Unit,
    onOpenMonitor: () -> Unit,
    onOpenWatchMode: () -> Unit,
    onBack: () -> Unit
) {
    val workflows by viewModel.workflows.collectAsStateWithLifecycle()
    val pendingConfirm by viewModel.pendingWorkflowConfirm.collectAsStateWithLifecycle()
    var repeatTargetWf by remember { mutableStateOf<WorkflowDefinition?>(null) }
    var repeatCountText by remember { mutableStateOf("5") }
    var stopConditionText by remember { mutableStateOf("") }

    HudScreenScaffold(
        title = "WORKFLOW LIBRARY",
        subtitle = "Versioned JSON Workflows • Loop & Schedule Ready",
        isOfflineFeature = true,
        onBack = onBack,
        onEmergencyStop = viewModel::emergencyStop,
        actions = {
            IconButton(onClick = onOpenWatchMode) {
                Icon(Icons.Default.AddCircle, contentDescription = "Record New", tint = JarvisColors.NeonCyan)
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            pendingConfirm?.let { conf ->
                HudCard(borderColor = JarvisColors.AmberWarn) {
                    Text("PRE-FLIGHT EXECUTION CONFIRMATION", color = JarvisColors.AmberWarn, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                    Text("Workflow: ${conf.workflow.name} (${conf.workflow.steps.size} steps)")
                    Text("Mode: ${conf.loopConfig.mode} • Target runs: ${conf.loopConfig.targetIterations} (cap ${conf.loopConfig.maxIterationsLimit}) • Est: ~${conf.estimatedTotalSeconds}s", fontSize = 12.sp)
                    if (conf.sensitiveStepsSummary.isNotEmpty()) {
                        Text("Sensitive steps: ${conf.sensitiveStepsSummary.joinToString("; ")}", color = JarvisColors.CrimsonDanger, fontSize = 12.sp)
                    }
                    if (conf.missingPermissions.isNotEmpty()) {
                        Text("Missing permissions: ${conf.missingPermissions.joinToString()}", color = JarvisColors.AmberWarn, fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                viewModel.confirmWorkflowExecution(conf.workflow, conf.loopConfig)
                                onOpenMonitor()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = JarvisColors.EmeraldOk, contentColor = JarvisColors.DeepBlack)
                        ) { Text("Confirm & Run", fontWeight = FontWeight.Bold) }
                        OutlinedButton(onClick = viewModel::dismissWorkflowConfirmation) { Text("Cancel") }
                    }
                }
            }

            if (workflows.isEmpty()) {
                HudCard {
                    Text("No saved workflows yet.", fontWeight = FontWeight.Bold)
                    Text("Use Watch Mode ('Jarvis, watch me') to teach JARVIS any task, or load the Calculator 7 + 5 Verification Workflow to test Accessibility automation end-to-end.", fontSize = 12.sp, color = JarvisColors.TextSecondary)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onOpenWatchMode) { Text("Watch Mode") }
                        OutlinedButton(onClick = viewModel::createSampleCalculatorWorkflow) { Text("Load Calculator Test") }
                    }
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(workflows, key = { it.id }) { wf ->
                        HudCard {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column(Modifier.weight(1f)) {
                                    Text("${wf.name} (rev ${wf.revision})", fontWeight = FontWeight.Bold, color = JarvisColors.NeonCyan)
                                    Text("${wf.steps.size} steps • Risk: ${wf.highestRisk} • Trigger: \"${wf.triggerPhrase}\"", fontSize = 12.sp, color = JarvisColors.TextSecondary)
                                    wf.scheduleCronOrDailyTime?.let {
                                        Text("Scheduled daily at $it", fontSize = 11.sp, color = JarvisColors.EmeraldOk)
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(onClick = { viewModel.prepareWorkflowExecution(wf) }) { Text("Run", fontSize = 12.sp) }
                                OutlinedButton(onClick = { repeatTargetWf = wf }) { Text("Loop", fontSize = 12.sp) }
                                OutlinedButton(onClick = { viewModel.scheduleWorkflowDaily(wf, "08:00") }) { Text("Daily", fontSize = 12.sp) }
                                OutlinedButton(onClick = { onEditWorkflow(wf.id) }) { Text("Edit", fontSize = 12.sp) }
                                IconButton(onClick = { viewModel.deleteWorkflow(wf.id) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete", tint = JarvisColors.CrimsonDanger)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    repeatTargetWf?.let { wf ->
        AlertDialog(
            onDismissRequest = { repeatTargetWf = null },
            title = { Text("Repeat & Loop Mode: ${wf.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = repeatCountText, onValueChange = { repeatCountText = it }, label = { Text("Iterations (1..25 safety cap)") })
                    OutlinedTextField(value = stopConditionText, onValueChange = { stopConditionText = it }, label = { Text("Optional Stop Condition Text (e.g. folder is empty)") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    val count = repeatCountText.toIntOrNull()?.coerceIn(1, 25) ?: 1
                    val cfg = LoopConfig(
                        mode = if (stopConditionText.isNotBlank()) LoopModeType.UNTIL_CONDITION else LoopModeType.FIXED_COUNT,
                        targetIterations = count,
                        stopConditionText = stopConditionText.trim()
                    )
                    viewModel.prepareWorkflowExecution(wf, cfg)
                    repeatTargetWf = null
                }) { Text("Review & Confirm") }
            },
            dismissButton = { TextButton(onClick = { repeatTargetWf = null }) { Text("Cancel") } }
        )
    }
}

/** Screen 10: Visual Workflow Editor + Revision Rollback */
@Composable
fun WorkflowEditorScreen(
    workflowId: String,
    viewModel: JarvisViewModel,
    onBack: () -> Unit
) {
    val workflows by viewModel.workflows.collectAsStateWithLifecycle()
    val revisions by remember(workflowId) { viewModel.observeRevisions(workflowId) }.collectAsStateWithLifecycle(emptyList())
    val original = workflows.firstOrNull { it.id == workflowId }

    var editable by remember(original) { mutableStateOf(original) }

    HudScreenScaffold(
        title = "WORKFLOW EDITOR",
        subtitle = editable?.let { "${it.name} • rev ${it.revision}" } ?: "Not Found",
        isOfflineFeature = true,
        onBack = onBack,
        onEmergencyStop = viewModel::emergencyStop
    ) { padding ->
        val wf = editable
        if (wf == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("Workflow not found.")
            }
            return@HudScreenScaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            HudCard {
                OutlinedTextField(value = wf.name, onValueChange = { editable = wf.copy(name = it) }, label = { Text("Name") }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(value = wf.triggerPhrase, onValueChange = { editable = wf.copy(triggerPhrase = it) }, label = { Text("Voice Trigger") }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { viewModel.saveEditedWorkflow(wf) }) { Text("Save Revision") }
                    OutlinedButton(onClick = {
                        val nextIdx = wf.steps.size
                        val newStep = WorkflowStep(stepIndex = nextIdx, actionType = WorkflowActionType.WAIT, timeoutMs = 1500L, expectedResult = "Pause 1.5s")
                        editable = wf.copy(steps = wf.steps + newStep)
                    }) { Text("+ Add Step") }
                }
            }

            wf.steps.forEachIndexed { idx, step ->
                HudCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Step ${idx + 1}: ${step.actionType.name} (${step.riskLevel})", fontWeight = FontWeight.Bold, color = JarvisColors.NeonCyan)
                        IconButton(onClick = {
                            val removed = wf.steps.filterIndexed { i, _ -> i != idx }.mapIndexed { i, s -> s.copy(stepIndex = i) }
                            editable = wf.copy(steps = removed)
                        }) {
                            Icon(Icons.Default.Delete, contentDescription = "Remove Step", tint = JarvisColors.CrimsonDanger)
                        }
                    }
                    OutlinedTextField(
                        value = step.targetPackage,
                        onValueChange = { v -> editable = wf.copy(steps = wf.steps.toMutableList().apply { this[idx] = step.copy(targetPackage = v) }) },
                        label = { Text("Target App Package") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Spacer(Modifier.height(4.dp))
                    OutlinedTextField(
                        value = step.semanticSelector.text,
                        onValueChange = { v ->
                            editable = wf.copy(steps = wf.steps.toMutableList().apply {
                                this[idx] = step.copy(semanticSelector = step.semanticSelector.copy(text = v), ocrSelector = v)
                            })
                        },
                        label = { Text("Semantic / OCR Element Selector") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Spacer(Modifier.height(4.dp))
                    Text("Timeout: ${step.timeoutMs}ms • Retries: ${step.retryLimit} • Recovery: ${step.failureRecovery.name}", fontSize = 11.sp, color = JarvisColors.TextSecondary)
                }
            }

            if (revisions.isNotEmpty()) {
                HudCard {
                    Text("VERSION HISTORY & ROLLBACK (${revisions.size})", style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(6.dp))
                    revisions.take(8).forEach { rev ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Rev ${rev.revision}", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                Text(rev.changeSummary, fontSize = 11.sp, color = JarvisColors.TextSecondary)
                            }
                            TextButton(onClick = { viewModel.rollbackWorkflow(workflowId, rev.revision) }) { Text("Rollback") }
                        }
                    }
                }
            }
        }
    }
}

/** Screen 11: Live Execution Monitor + Live Learning from Corrections (Stage F) */
@Composable
fun LiveExecutionMonitorScreen(viewModel: JarvisViewModel, onBack: () -> Unit) {
    val progress by viewModel.executionProgress.collectAsStateWithLifecycle()
    var correctionValue by remember { mutableStateOf("") }

    HudScreenScaffold(
        title = "EXECUTION MONITOR",
        subtitle = "Verified Automation • Live Correction Learning",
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
            HudCard(
                borderColor = when (progress.status) {
                    ExecutionStatus.RUNNING -> JarvisColors.NeonCyan
                    ExecutionStatus.COMPLETED -> JarvisColors.EmeraldOk
                    ExecutionStatus.FAILED, ExecutionStatus.CANCELLED -> JarvisColors.CrimsonDanger
                    else -> JarvisColors.AmberWarn
                }
            ) {
                Text("WORKFLOW: ${progress.workflowName.ifBlank { "Idle" }}", fontWeight = FontWeight.Bold, color = JarvisColors.NeonCyan)
                Text("Status: ${progress.status.name} • Iteration ${progress.currentIteration}/${progress.totalIterations} • Step ${progress.currentStepIndex + 1}/${progress.totalSteps.coerceAtLeast(1)}", fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                val frac = if (progress.totalSteps > 0) ((progress.currentStepIndex + 1).toFloat() / progress.totalSteps).coerceIn(0f, 1f) else 0f
                LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth(), color = JarvisColors.NeonCyan)
                Spacer(Modifier.height(6.dp))
                if (progress.currentStepDescription.isNotBlank()) Text(progress.currentStepDescription, fontSize = 13.sp)
                if (progress.verificationNote.isNotBlank()) Text(progress.verificationNote, fontSize = 12.sp, color = JarvisColors.SoftCyan)
                progress.errorMessage?.let { Text("Error: $it", fontSize = 12.sp, color = JarvisColors.CrimsonDanger) }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (progress.status == ExecutionStatus.RUNNING) {
                        OutlinedButton(onClick = viewModel::pauseWorkflowExecution) { Text("Pause") }
                    } else if (progress.status == ExecutionStatus.PAUSED || progress.status == ExecutionStatus.AWAITING_USER_CLARIFICATION) {
                        Button(onClick = viewModel::resumeWorkflowExecution) { Text("Resume") }
                    }
                    Button(
                        onClick = viewModel::emergencyStop,
                        colors = ButtonDefaults.buttonColors(containerColor = JarvisColors.CrimsonDanger)
                    ) { Text("Cancel Task") }
                }
            }

            // Stage F: Live Correction Controls
            HudCard {
                Text("LEARN FROM CORRECTIONS (SAVES NEW REVISION)", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = correctionValue,
                    onValueChange = { correctionValue = it },
                    placeholder = { Text("New button label or package name...") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { viewModel.applyLiveCorrection("SKIP_STEP", "") }) { Text("Skip Step", fontSize = 11.sp) }
                    OutlinedButton(onClick = { if (correctionValue.isNotBlank()) viewModel.applyLiveCorrection("REPLACE_SELECTOR", correctionValue) }) { Text("Click Other", fontSize = 11.sp) }
                    OutlinedButton(onClick = { if (correctionValue.isNotBlank()) viewModel.applyLiveCorrection("CHANGE_APP", correctionValue) }) { Text("Use App", fontSize = 11.sp) }
                }
            }

            HudCard {
                Text("EXECUTION TRACE LOG", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                if (progress.logs.isEmpty()) {
                    Text("No active execution trace yet.", fontSize = 12.sp, color = JarvisColors.TextSecondary)
                } else {
                    progress.logs.reversed().forEach { line ->
                        Text("› $line", fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
    }
}
