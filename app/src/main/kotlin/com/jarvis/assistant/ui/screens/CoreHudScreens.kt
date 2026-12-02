package com.jarvis.assistant.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jarvis.assistant.ui.components.*
import com.jarvis.assistant.ui.navigation.JarvisRoutes
import com.jarvis.assistant.ui.theme.JarvisColors
import com.jarvis.assistant.ui.viewmodel.JarvisViewModel
import com.jarvis.core.domain.model.*
import kotlinx.coroutines.delay

/** Screen 1: Animated Splash Screen */
@Composable
fun SplashScreen(
    viewModel: JarvisViewModel,
    onContinue: (onboardingDone: Boolean) -> Unit
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val hw by viewModel.hardware.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.refreshSystemStatus()
        delay(1300L)
        onContinue(settings.onboardingCompleted)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(listOf(JarvisColors.DeepBlack, JarvisColors.DeepNavy, JarvisColors.DeepBlack))
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
            ArcReactorCore(state = AssistantState.THINKING, lowPerformanceMode = settings.lowPerformanceMode, size = 210.dp)
            Spacer(Modifier.height(24.dp))
            Text("J.A.R.V.I.S", style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(6.dp))
            Text(
                "AUTONOMOUS PERSONAL AI ASSISTANT // ANDROID",
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = JarvisColors.TextSecondary
            )
            Spacer(Modifier.height(16.dp))
            Text(
                "RAM ${hw.totalRamMb} MB • ${hw.cpuCores} CORES • API ${hw.sdkInt} • ${hw.recommendedProfile.displayName.uppercase()}",
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                color = JarvisColors.SoftCyan
            )
        }
    }
}

/** Screen 2: First-Time Setup Wizard */
@Composable
fun SetupWizardScreen(
    viewModel: JarvisViewModel,
    onRequestRuntimePermissions: () -> Unit,
    onFinish: () -> Unit
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val hw by viewModel.hardware.collectAsStateWithLifecycle()
    val perms by viewModel.permissions.collectAsStateWithLifecycle()
    var step by remember { mutableIntStateOf(0) }
    var wakeWordInput by remember(settings.wakeWord) { mutableStateOf(settings.wakeWord) }

    HudScreenScaffold(
        title = "JARVIS INITIALIZATION",
        subtitle = "Step ${step + 1} of 4 • Zero-cost, Privacy-first Setup",
        isOfflineFeature = true,
        onEmergencyStop = viewModel::emergencyStop
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            LinearProgressIndicator(
                progress = { (step + 1) / 4f },
                modifier = Modifier.fillMaxWidth(),
                color = JarvisColors.NeonCyan,
                trackColor = JarvisColors.HudSurface
            )

            when (step) {
                0 -> {
                    HudCard {
                        Text("1. Hardware & Performance Profile", style = MaterialTheme.typography.headlineMedium, color = JarvisColors.NeonCyan)
                        Spacer(Modifier.height(8.dp))
                        Text("Detected ${hw.totalRamMb} MB total RAM (${hw.availableRamMb} MB free), ${hw.cpuCores} CPU cores, ${hw.freeStorageMb} MB free storage.")
                        Text("Recommended for this device: ${hw.recommendedProfile.displayName}", color = JarvisColors.EmeraldOk, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(10.dp))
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
                }
                1 -> {
                    HudCard {
                        Text("2. Voice, Wake Word & Multilingual Setup", style = MaterialTheme.typography.headlineMedium, color = JarvisColors.NeonCyan)
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = wakeWordInput,
                            onValueChange = {
                                wakeWordInput = it
                                viewModel.updateSettings { viewModel.container.preferences.setWakeWord(it) }
                            },
                            label = { Text("Wake Word") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(10.dp))
                        Text("Language (EN / Hindi / Marathi / Hinglish):", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        SupportedLanguage.entries.forEach { lang ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.updateSettings { viewModel.container.preferences.setLanguage(lang) } }
                                    .padding(vertical = 4.dp)
                            ) {
                                RadioButton(selected = settings.language == lang, onClick = {
                                    viewModel.updateSettings { viewModel.container.preferences.setLanguage(lang) }
                                })
                                Text(lang.displayName)
                            }
                        }
                    }
                }
                2 -> {
                    HudCard {
                        Text("3. Privacy & Offline-First AI Mode", style = MaterialTheme.typography.headlineMedium, color = JarvisColors.NeonCyan)
                        Spacer(Modifier.height(8.dp))
                        Text("JARVIS works free & offline out of the box for device commands, voice TTS, memories, reminders, OCR, and Learn-by-Watching workflows. Cloud AI is strictly opt-in.")
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Local-Only Mode (Recommended for Max Privacy)", fontWeight = FontWeight.SemiBold)
                                Text("Never sends prompts to cloud APIs unless disabled.", fontSize = 12.sp, color = JarvisColors.TextSecondary)
                            }
                            Switch(checked = settings.localOnlyMode, onCheckedChange = { enabled ->
                                viewModel.updateSettings { viewModel.container.preferences.setLocalOnlyMode(enabled) }
                            })
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Opt-in Proactive Daily Briefings", fontWeight = FontWeight.SemiBold)
                                Text("Generates morning summaries & reminders locally.", fontSize = 12.sp, color = JarvisColors.TextSecondary)
                            }
                            Switch(checked = settings.proactiveAssistantOptIn, onCheckedChange = { enabled ->
                                viewModel.updateSettings { viewModel.container.preferences.setProactiveOptIn(enabled) }
                            })
                        }
                    }
                }
                else -> {
                    HudCard {
                        Text("4. Permissions Overview", style = MaterialTheme.typography.headlineMedium, color = JarvisColors.NeonCyan)
                        Spacer(Modifier.height(8.dp))
                        Text("Grant only the permissions you want. Every permission can be toggled anytime in Privacy & Permissions Center.")
                        Spacer(Modifier.height(8.dp))
                        Text("• Microphone: ${if (perms.microphoneGranted) "GRANTED" else "Not granted"}", color = if (perms.microphoneGranted) JarvisColors.EmeraldOk else JarvisColors.AmberWarn)
                        Text("• Notifications: ${if (perms.notificationsGranted) "GRANTED" else "Not granted"}", color = if (perms.notificationsGranted) JarvisColors.EmeraldOk else JarvisColors.AmberWarn)
                        Text("• Calendar (optional): ${if (perms.calendarGranted) "GRANTED" else "Not granted"}", color = if (perms.calendarGranted) JarvisColors.EmeraldOk else JarvisColors.TextSecondary)
                        Text("• Accessibility (for automation & Watch Mode): ${if (perms.accessibilityEnabled) "ENABLED" else "Optional — enable in Privacy Center"}")
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = onRequestRuntimePermissions) {
                            Text("Grant Core Runtime Permissions")
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                if (step > 0) {
                    OutlinedButton(onClick = { step-- }) { Text("Back") }
                } else {
                    Spacer(Modifier.width(1.dp))
                }
                Button(
                    onClick = {
                        if (step < 3) {
                            step++
                        } else {
                            viewModel.updateSettings { viewModel.container.preferences.setOnboardingCompleted(true) }
                            onFinish()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = JarvisColors.NeonCyan, contentColor = JarvisColors.DeepBlack)
                ) {
                    Text(if (step < 3) "Next" else "Launch JARVIS HUD", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

private data class HudDockItem(val label: String, val route: String, val icon: ImageVector, val offline: Boolean)

/** Screen 3: Main Futuristic JARVIS HUD */
@Composable
fun MainHudScreen(
    viewModel: JarvisViewModel,
    onNavigate: (String) -> Unit
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val assistantState by viewModel.assistantState.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val hw by viewModel.hardware.collectAsStateWithLifecycle()
    val pendingPlan by viewModel.pendingPlan.collectAsStateWithLifecycle()
    val execProgress by viewModel.executionProgress.collectAsStateWithLifecycle()
    val remoteState by viewModel.remoteServerState.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val notice by viewModel.toastBanner.collectAsStateWithLifecycle()

    var quickCommand by remember { mutableStateOf("") }

    val dockItems = remember {
        listOf(
            HudDockItem("Voice", JarvisRoutes.VOICE_CHAT, Icons.Default.Mic, true),
            HudDockItem("Chat", JarvisRoutes.TEXT_CHAT, Icons.AutoMirrored.Filled.Chat, true),
            HudDockItem("Device", JarvisRoutes.DEVICE_CONTROL, Icons.Default.PhoneAndroid, true),
            HudDockItem("Vision", JarvisRoutes.SCREEN_UNDERSTANDING, Icons.Default.Visibility, true),
            HudDockItem("Watch Me", JarvisRoutes.WATCH_MODE, Icons.Default.FiberManualRecord, true),
            HudDockItem("Workflows", JarvisRoutes.WORKFLOW_LIBRARY, Icons.Default.AccountTree, true),
            HudDockItem("Monitor", JarvisRoutes.EXECUTION_MONITOR, Icons.Default.PlayCircle, true),
            HudDockItem("Memory", JarvisRoutes.MEMORY_DASHBOARD, Icons.Default.Psychology, true),
            HudDockItem("Models", JarvisRoutes.MODEL_MANAGER, Icons.Default.Download, true),
            HudDockItem("AI APIs", JarvisRoutes.API_PROVIDERS, Icons.Default.Hub, false),
            HudDockItem("Briefing", JarvisRoutes.PRODUCTIVITY, Icons.AutoMirrored.Filled.EventNote, true),
            HudDockItem("Remote", JarvisRoutes.REMOTE_PAIRING, Icons.Default.Devices, false),
            HudDockItem("Privacy", JarvisRoutes.PRIVACY_PERMISSIONS, Icons.Default.Security, true),
            HudDockItem("Perf", JarvisRoutes.PERFORMANCE_SETTINGS, Icons.Default.Speed, true),
            HudDockItem("Logs", JarvisRoutes.ACTIVITY_LOGS, Icons.Default.Terminal, true),
            HudDockItem("Settings", JarvisRoutes.GENERAL_SETTINGS, Icons.Default.Settings, true)
        )
    }

    HudScreenScaffold(
        title = "J.A.R.V.I.S HUD",
        subtitle = "${settings.performanceProfile.displayName} • ${if (settings.localOnlyMode) "LOCAL-ONLY" else "HYBRID"}",
        isOfflineFeature = settings.localOnlyMode,
        onEmergencyStop = viewModel::emergencyStop
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (remoteState.isRunning) {
                HudCard(borderColor = JarvisColors.AmberWarn) {
                    Text(
                        "REMOTE CONTROL ACTIVE • ${remoteState.bindUrl} (${remoteState.activeSessionsCount} session(s))",
                        color = JarvisColors.AmberWarn,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (!notice.isNullOrBlank()) {
                HudCard(borderColor = JarvisColors.NeonCyan) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(notice.orEmpty(), modifier = Modifier.weight(1f), fontSize = 12.sp)
                        TextButton(onClick = viewModel::clearNotice) { Text("OK") }
                    }
                }
            }

            // Interface Mode Switcher (Full HUD / Floating Bubble / Minimal Background Voice)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                InterfaceMode.entries.forEach { mode ->
                    val selected = settings.interfaceMode == mode
                    FilterChip(
                        selected = selected,
                        onClick = { viewModel.setInterfaceMode(mode) },
                        label = {
                            Text(
                                when (mode) {
                                    InterfaceMode.FULL_HUD -> "Full HUD"
                                    InterfaceMode.FLOATING_BUBBLE -> "Floating Bubble"
                                    InterfaceMode.MINIMAL_VOICE -> "Minimal Voice"
                                },
                                fontSize = 11.sp
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // System Telemetry Bar (Battery, RAM, Core State)
            HudCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TelemetryStat("BATTERY", "${hw.batteryPercent}%", if (hw.batteryPercent > 20) JarvisColors.EmeraldOk else JarvisColors.CrimsonDanger)
                    TelemetryStat("FREE RAM", "${hw.availableRamMb} MB", JarvisColors.NeonCyan)
                    TelemetryStat("STORAGE", "${hw.freeStorageMb / 1024} GB", JarvisColors.ElectricBlue)
                    TelemetryStat("WAKE WORD", settings.wakeWord, JarvisColors.SoftCyan)
                }
            }

            // Central Arc Reactor AI Core + Real-time Waveform
            HudCard {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    ArcReactorCore(
                        state = assistantState,
                        lowPerformanceMode = settings.lowPerformanceMode,
                        size = 180.dp,
                        onClick = {
                            if (voiceState.isListening) viewModel.stopVoiceAndSpeech()
                            else viewModel.startPushToTalk()
                        }
                    )
                    Spacer(Modifier.height(8.dp))
                    AudioWaveformCanvas(
                        samples = voiceState.waveformSamples,
                        active = voiceState.isListening || assistantState == AssistantState.SPEAKING
                    )
                    val lastMsg = messages.lastOrNull()
                    val transcriptText = voiceState.partialTranscript.ifBlank {
                        lastMsg?.content ?: "Tap the Arc Core to speak or enter a command below."
                    }
                    Text(
                        text = transcriptText,
                        fontSize = 13.sp,
                        color = JarvisColors.TextPrimary,
                        maxLines = 6,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onNavigate(JarvisRoutes.TEXT_CHAT) }
                            .padding(vertical = 4.dp)
                    )
                    if (lastMsg != null && lastMsg.content.length > 180) {
                        Text(
                            text = "Tap to read full response in Chat →",
                            fontSize = 11.sp,
                            color = JarvisColors.NeonCyan,
                            modifier = Modifier.clickable { onNavigate(JarvisRoutes.TEXT_CHAT) }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { if (voiceState.isListening) viewModel.stopVoiceAndSpeech() else viewModel.startPushToTalk() },
                            colors = ButtonDefaults.buttonColors(containerColor = JarvisColors.NeonCyan, contentColor = JarvisColors.DeepBlack),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Icon(if (voiceState.isListening) Icons.Default.MicOff else Icons.Default.Mic, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (voiceState.isListening) "Stop Mic" else "Push to Talk", fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { onNavigate(JarvisRoutes.WATCH_MODE) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Default.FiberManualRecord, null, tint = JarvisColors.CrimsonDanger, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Watch Me", maxLines = 1)
                        }
                    }
                }
            }

            // Pending Safety Confirmation Card if any
            pendingPlan?.let { plan ->
                PendingActionConfirmationCard(
                    plan = plan,
                    onApprove = viewModel::approvePlan,
                    onDeny = viewModel::denyPlan
                )
            }

            // Active Task Execution Progress Strip
            if (execProgress.status == ExecutionStatus.RUNNING || execProgress.status == ExecutionStatus.PAUSED) {
                HudCard(borderColor = JarvisColors.AmberWarn) {
                    Text("ACTIVE TASK: ${execProgress.workflowName} (${execProgress.status})", color = JarvisColors.AmberWarn, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Text("Iter ${execProgress.currentIteration}/${execProgress.totalIterations} • Step ${execProgress.currentStepIndex + 1}/${execProgress.totalSteps}: ${execProgress.currentStepDescription}", fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    TextButton(onClick = { onNavigate(JarvisRoutes.EXECUTION_MONITOR) }) { Text("Open Live Monitor") }
                }
            }

            // Quick Command Bar
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = quickCommand,
                    onValueChange = { quickCommand = it },
                    placeholder = { Text("Command JARVIS (e.g. battery, remember..., watch me)") },
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                IconButton(
                    onClick = {
                        if (quickCommand.isNotBlank()) {
                            viewModel.sendTextCommand(quickCommand, speakReply = false)
                            quickCommand = ""
                        }
                    },
                    colors = IconButtonDefaults.iconButtonColors(containerColor = JarvisColors.ElectricBlue, contentColor = JarvisColors.DeepBlack)
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
                }
            }

            // Module Navigation Grid (Intrinsic rows — zero dead vertical space)
            Text("COMMAND MODULES", style = MaterialTheme.typography.labelMedium)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                dockItems.chunked(4).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowItems.forEach { item ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = JarvisColors.HudSurface,
                                border = BorderStroke(1.dp, JarvisColors.BorderCyan),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(68.dp)
                                    .clickable { onNavigate(item.route) }
                            ) {
                                Column(
                                    modifier = Modifier.padding(6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Icon(item.icon, contentDescription = item.label, tint = JarvisColors.NeonCyan, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.height(4.dp))
                                    Text(item.label, fontSize = 10.sp, maxLines = 1, color = JarvisColors.TextPrimary)
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun TelemetryStat(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, fontSize = 9.sp, fontFamily = FontFamily.Monospace, color = JarvisColors.TextSecondary)
        Text(value, fontSize = 13.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = color)
    }
}

/** Screen 4: Dedicated Voice Conversation Screen */
@Composable
fun VoiceConversationScreen(viewModel: JarvisViewModel, onBack: () -> Unit) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val assistantState by viewModel.assistantState.collectAsStateWithLifecycle()
    val isSpeaking by viewModel.isSpeaking.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()

    HudScreenScaffold(
        title = "VOICE CONVERSATION",
        subtitle = voiceState.activeEngineLabel,
        isOfflineFeature = voiceState.isOfflineEngine,
        onBack = onBack,
        onEmergencyStop = viewModel::emergencyStop
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            HudCard {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    ArcReactorCore(
                        state = assistantState,
                        lowPerformanceMode = settings.lowPerformanceMode,
                        size = 165.dp,
                        onClick = {
                            if (voiceState.isListening) viewModel.stopVoiceAndSpeech()
                            else viewModel.startPushToTalk()
                        }
                    )
                    Spacer(Modifier.height(8.dp))
                    AudioWaveformCanvas(samples = voiceState.waveformSamples, active = voiceState.isListening || isSpeaking)
                    if (voiceState.bluetoothMicActive) {
                        Text("Bluetooth Headset Mic Active", color = JarvisColors.EmeraldOk, fontSize = 11.sp)
                    }
                    if (!voiceState.errorMessage.isNullOrBlank()) {
                        Text(voiceState.errorMessage.orEmpty(), color = JarvisColors.AmberWarn, fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { if (voiceState.isListening) viewModel.stopVoiceAndSpeech() else viewModel.startPushToTalk() }) {
                            Text(if (voiceState.isListening) "Stop Listening" else "Talk Now")
                        }
                        if (isSpeaking) {
                            Button(
                                onClick = viewModel::interruptSpeech,
                                colors = ButtonDefaults.buttonColors(containerColor = JarvisColors.AmberWarn, contentColor = JarvisColors.DeepBlack)
                            ) {
                                Text("Interrupt Speech")
                            }
                        }
                    }
                }
            }

            // Language & Continuous Listening Controls
            HudCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Continuous Auto-Continue", fontSize = 13.sp)
                    Switch(checked = settings.continuousListening, onCheckedChange = { v ->
                        viewModel.updateSettings { viewModel.container.preferences.setContinuousListening(v) }
                    })
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    SupportedLanguage.entries.forEach { lang ->
                        FilterChip(
                            selected = settings.language == lang,
                            onClick = { viewModel.updateSettings { viewModel.container.preferences.setLanguage(lang) } },
                            label = { Text(lang.code.uppercase(), fontSize = 10.sp) }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text("Mic Sensitivity: ${(settings.micSensitivity * 100).toInt()}% • Voice Speed: ${String.format("%.1f", settings.ttsSpeechRate)}x", fontSize = 11.sp, color = JarvisColors.TextSecondary)
                Slider(
                    value = settings.micSensitivity,
                    onValueChange = { v -> viewModel.updateSettings { viewModel.container.preferences.setMicSensitivity(v) } },
                    valueRange = 0.1f..1.0f
                )
            }

            // Recent Voice Transcript History
            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(messages.takeLast(16).reversed()) { msg ->
                    HudCard(borderColor = if (msg.role == "user") JarvisColors.ElectricBlue else JarvisColors.NeonCyan) {
                        Text("${msg.role.uppercase()} • ${msg.detectedLanguage.displayName}", fontSize = 10.sp, color = JarvisColors.SoftCyan, fontFamily = FontFamily.Monospace)
                        Spacer(Modifier.height(3.dp))
                        Text(msg.content, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

/** Screen 5: Text Conversation Screen */
@Composable
fun TextConversationScreen(viewModel: JarvisViewModel, onBack: () -> Unit) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val streamingText by viewModel.streamingText.collectAsStateWithLifecycle()
    val pendingPlan by viewModel.pendingPlan.collectAsStateWithLifecycle()
    val lastRoute by viewModel.lastRoute.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current
    var input by remember { mutableStateOf("") }

    HudScreenScaffold(
        title = "CONVERSATION CONSOLE",
        subtitle = if (settings.privateConversationMode) "PRIVATE MODE (Not saved to DB)" else "Persistent Room History",
        isOfflineFeature = settings.localOnlyMode,
        onBack = onBack,
        onEmergencyStop = viewModel::emergencyStop,
        actions = {
            IconButton(onClick = viewModel::clearChatHistory) {
                Icon(Icons.Default.DeleteSweep, contentDescription = "Clear", tint = JarvisColors.TextSecondary)
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    lastRoute?.let { "Last Route: ${it.target.name} (${it.agentRole.name})" } ?: "Intelligent Router Ready",
                    fontSize = 11.sp,
                    color = JarvisColors.SoftCyan,
                    fontFamily = FontFamily.Monospace
                )
                FilterChip(
                    selected = settings.privateConversationMode,
                    onClick = { viewModel.updateSettings { viewModel.container.preferences.setPrivateMode(!settings.privateConversationMode) } },
                    label = { Text(if (settings.privateConversationMode) "Private ON" else "Private OFF", fontSize = 11.sp) }
                )
            }
            Spacer(Modifier.height(6.dp))

            pendingPlan?.let { plan ->
                PendingActionConfirmationCard(plan = plan, onApprove = viewModel::approvePlan, onDeny = viewModel::denyPlan)
                Spacer(Modifier.height(8.dp))
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(messages) { msg ->
                    val isUser = msg.role == "user"
                    HudCard(borderColor = if (isUser) JarvisColors.ElectricBlue else JarvisColors.NeonCyan) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                if (isUser) "YOU" else "JARVIS • ${msg.providerName}",
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = if (isUser) JarvisColors.ElectricBlue else JarvisColors.NeonCyan
                            )
                            if (!isUser) OfflineOnlineBadge(isOffline = msg.isOffline)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(msg.content, style = MaterialTheme.typography.bodyMedium)
                        if (msg.citations.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Text("Verified Sources:", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = JarvisColors.EmeraldOk)
                            msg.citations.forEach { cite ->
                                Text(
                                    "↗ ${cite.title}",
                                    fontSize = 11.sp,
                                    color = JarvisColors.SoftCyan,
                                    modifier = Modifier
                                        .clickable { runCatching { uriHandler.openUri(cite.url) } }
                                        .padding(vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
                if (streamingText.isNotBlank()) {
                    item {
                        HudCard(borderColor = JarvisColors.PurpleThink) {
                            Text("JARVIS (STREAMING...)", fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = JarvisColors.PurpleThink)
                            Spacer(Modifier.height(4.dp))
                            Text(streamingText)
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("Ask JARVIS or issue a command...") },
                    modifier = Modifier.weight(1f),
                    maxLines = 3
                )
                IconButton(
                    onClick = {
                        if (input.isNotBlank()) {
                            viewModel.sendTextCommand(input, speakReply = false)
                            input = ""
                        }
                    },
                    colors = IconButtonDefaults.iconButtonColors(containerColor = JarvisColors.NeonCyan, contentColor = JarvisColors.DeepBlack)
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
                }
            }
        }
    }
}
