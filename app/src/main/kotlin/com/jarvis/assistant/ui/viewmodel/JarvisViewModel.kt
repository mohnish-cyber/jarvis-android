package com.jarvis.assistant.ui.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jarvis.assistant.JarvisApplication
import com.jarvis.assistant.ai.LocalInferenceStatus
import com.jarvis.assistant.ai.ModelDownloadProgress
import com.jarvis.assistant.automation.JarvisAccessibilityService
import com.jarvis.assistant.device.InstalledAppInfo
import com.jarvis.assistant.device.JarvisNotificationListenerService
import com.jarvis.assistant.remote.RemoteDashboardService
import com.jarvis.assistant.remote.RemoteServerState
import com.jarvis.assistant.screen.ScreenAnalysisReport
import com.jarvis.assistant.screen.ScreenCaptureService
import com.jarvis.assistant.service.FloatingOverlayService
import com.jarvis.assistant.service.JarvisVoiceForegroundService
import com.jarvis.assistant.system.HardwareInspector
import com.jarvis.assistant.system.PermissionInspector
import com.jarvis.assistant.system.PermissionStatusSnapshot
import com.jarvis.assistant.voice.VoiceUiState
import com.jarvis.assistant.workflow.PendingWorkflowConfirmation
import com.jarvis.assistant.workflow.WatchModeState
import com.jarvis.assistant.workflow.WorkflowScheduleWorker
import com.jarvis.core.data.preferences.AppSettings
import com.jarvis.core.domain.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

class JarvisViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as JarvisApplication
    val container = app.container

    val settings: StateFlow<AppSettings> = container.preferences.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val assistantState: StateFlow<AssistantState> = container.orchestrator.assistantState
    val streamingText: StateFlow<String> = container.orchestrator.streamingText
    val pendingPlan: StateFlow<ExecutionPlan?> = container.orchestrator.pendingPlan
    val shortTermContext: StateFlow<List<String>> = container.orchestrator.shortTermContext
    val lastRoute: StateFlow<RouteDecision?> = container.orchestrator.lastRouteDecision

    val messages: StateFlow<List<ConversationMessage>> = combine(
        container.orchestrator.persistedMessages,
        container.orchestrator.privateSessionMessages,
        settings
    ) { persisted, priv, s ->
        if (s.privateConversationMode) priv else persisted
    }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val voiceState: StateFlow<VoiceUiState> = container.voicePipeline.state
    val isSpeaking: StateFlow<Boolean> = container.ttsEngine.isSpeaking
    val localLlmStatus: StateFlow<LocalInferenceStatus> = container.localLlmProvider.status
    val modelDownloads: StateFlow<Map<String, ModelDownloadProgress>> = container.modelCatalog.downloads

    val memories: StateFlow<List<MemoryItem>> = container.memoryRepo.observeAll()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val knowledgeEntities: StateFlow<List<KnowledgeEntity>> = container.memoryRepo.observeEntities()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val knowledgeRelations: StateFlow<List<KnowledgeRelation>> = container.memoryRepo.observeRelations()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val workflows: StateFlow<List<WorkflowDefinition>> = container.workflowRepo.observeAll()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val watchState: StateFlow<WatchModeState> = container.watchRecorder.state
    val executionProgress: StateFlow<ExecutionProgress> = container.workflowExecutor.progress
    val pendingWorkflowConfirm: StateFlow<PendingWorkflowConfirmation?> = container.workflowExecutor.pendingConfirmation

    val providerConfigs: StateFlow<List<AiProviderConfig>> = container.providerConfigRepo.observeAll()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val tasks: StateFlow<List<ProductivityTask>> = container.productivityRepo.observeTasks()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val goals: StateFlow<List<GoalItem>> = container.productivityRepo.observeGoals()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val diaryEntries: StateFlow<List<DiaryEntry>> = container.productivityRepo.observeDiary()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val remoteServerState: StateFlow<RemoteServerState> = container.remoteServer.state
    val pairedDevices: StateFlow<List<PairedRemoteDevice>> = container.remoteAccessRepo.observeDevices()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val activityLogs: StateFlow<List<ActivityLogEntry>> = container.logRepo.observeRecent(250)
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val accessibilityConnected: StateFlow<Boolean> = JarvisAccessibilityService.isConnected
    val accessibilityTelemetry = JarvisAccessibilityService.diagnostics
    val latestScreenSnapshot: StateFlow<ScreenSnapshot> = JarvisAccessibilityService.latestSnapshot
    val activeNotifications = JarvisNotificationListenerService.notifications

    private val _hardware = MutableStateFlow(HardwareInspector.inspect(application))
    val hardware: StateFlow<HardwareCapabilities> = _hardware.asStateFlow()

    private val _permissions = MutableStateFlow(PermissionInspector.inspect(application))
    val permissions: StateFlow<PermissionStatusSnapshot> = _permissions.asStateFlow()

    private val _accessibilityHealth = MutableStateFlow(PermissionInspector.evaluateAccessibilityHealth(application))
    val accessibilityHealth: StateFlow<com.jarvis.assistant.system.AccessibilityHealthReport> = _accessibilityHealth.asStateFlow()

    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppInfo>> = _installedApps.asStateFlow()

    private val _screenReport = MutableStateFlow<ScreenAnalysisReport?>(null)
    val screenReport: StateFlow<ScreenAnalysisReport?> = _screenReport.asStateFlow()

    private val _dailyBriefing = MutableStateFlow<DailyBriefing?>(null)
    val dailyBriefing: StateFlow<DailyBriefing?> = _dailyBriefing.asStateFlow()

    private val _toastBanner = MutableStateFlow<String?>(null)
    val toastBanner: StateFlow<String?> = _toastBanner.asStateFlow()

    private val _documentSummary = MutableStateFlow("")
    val documentSummary: StateFlow<String> = _documentSummary.asStateFlow()

    init {
        refreshSystemStatus()
        // Keep health report live whenever AccessibilityService connects, disconnects, or receives events
        viewModelScope.launch {
            JarvisAccessibilityService.diagnostics.collect {
                _accessibilityHealth.value = PermissionInspector.evaluateAccessibilityHealth(app)
                _permissions.value = PermissionInspector.inspect(app)
            }
        }
    }

    fun refreshSystemStatus() {
        viewModelScope.launch(Dispatchers.IO) {
            _hardware.value = HardwareInspector.inspect(app)
            _permissions.value = PermissionInspector.inspect(app)
            _accessibilityHealth.value = PermissionInspector.evaluateAccessibilityHealth(app)
            if (_installedApps.value.isEmpty()) {
                _installedApps.value = container.deviceController.listLaunchableApps()
            }
        }
    }

    fun buildSanitizedAccessibilityExport(): String = PermissionInspector.buildSanitizedDiagnosticExport(app)

    fun discoverProviderModels(type: ProviderType) {
        viewModelScope.launch {
            val res = container.aiBrain.discoverModels(type)
            showNotice(
                res.fold(
                    onSuccess = { models ->
                        if (models.isEmpty()) "Connected to ${type.displayName}, but no chat models were returned."
                        else "Discovered ${models.size} active model(s) for ${type.displayName}."
                    },
                    onFailure = { err -> err.localizedMessage ?: "Model discovery failed." }
                )
            )
        }
    }

    fun createSampleCalculatorWorkflow() {
        viewModelScope.launch {
            val calcPkg = _installedApps.value.firstOrNull {
                it.label.contains("calculator", ignoreCase = true) || it.packageName.contains("calculator", ignoreCase = true)
            }?.packageName ?: "com.google.android.calculator"
            val wf = WorkflowDefinition(
                id = "wf_calc_verify",
                schemaVersion = 1,
                revision = 1,
                name = "Calculator 7 + 5 Verification",
                description = "End-to-end Accessibility verification workflow: opens Calculator and computes 7 + 5 = 12.",
                triggerPhrase = "calculator verification",
                involvedPackages = listOf(calcPkg),
                requiredPermissions = listOf("ACCESSIBILITY"),
                initialConditions = listOf("Device unlocked", "JARVIS Accessibility Service connected"),
                steps = listOf(
                    WorkflowStep(0, WorkflowActionType.OPEN_APP, targetPackage = calcPkg, expectedResult = "Calculator opened"),
                    WorkflowStep(1, WorkflowActionType.WAIT, timeoutMs = 1200L, expectedResult = "Calculator UI ready"),
                    WorkflowStep(2, WorkflowActionType.TAP_ELEMENT, targetPackage = calcPkg, semanticSelector = SemanticSelector(text = "7"), ocrSelector = "7", expectedResult = "Tapped 7"),
                    WorkflowStep(3, WorkflowActionType.TAP_ELEMENT, targetPackage = calcPkg, semanticSelector = SemanticSelector(text = "+", contentDescription = "plus"), ocrSelector = "+", expectedResult = "Tapped plus"),
                    WorkflowStep(4, WorkflowActionType.TAP_ELEMENT, targetPackage = calcPkg, semanticSelector = SemanticSelector(text = "5"), ocrSelector = "5", expectedResult = "Tapped 5"),
                    WorkflowStep(5, WorkflowActionType.TAP_ELEMENT, targetPackage = calcPkg, semanticSelector = SemanticSelector(text = "=", contentDescription = "equals"), ocrSelector = "=", expectedResult = "Result 12 displayed")
                ),
                successConditions = listOf("Calculator displays 12"),
                estimatedDurationSec = 8,
                highestRisk = RiskLevel.LOW
            )
            container.workflowRepo.save(wf, "Created Calculator end-to-end verification workflow")
            showNotice("Added '${wf.name}' (${wf.steps.size} steps) to Workflow Library.")
        }
    }

    fun showNotice(msg: String) {
        _toastBanner.value = msg
    }

    fun clearNotice() {
        _toastBanner.value = null
    }

    // ---- Conversation & Voice ----
    fun sendTextCommand(text: String, speakReply: Boolean = false) {
        viewModelScope.launch {
            container.orchestrator.handleUserInput(text, speakResponse = speakReply)
        }
    }

    fun startPushToTalk() = container.orchestrator.triggerPushToTalk()
    fun stopVoiceAndSpeech() = container.orchestrator.stopVoiceAndSpeech()
    fun interruptSpeech() = container.ttsEngine.interrupt()
    fun emergencyStop() {
        container.orchestrator.emergencyStop()
        showNotice("Emergency Stop activated — all tasks halted.")
    }

    fun approvePlan() {
        viewModelScope.launch { container.orchestrator.approvePendingPlan() }
    }

    fun denyPlan() = container.orchestrator.denyPendingPlan()

    fun clearChatHistory() {
        viewModelScope.launch {
            container.conversationRepo.clearSession(container.orchestrator.sessionId.value)
            showNotice("Conversation cleared.")
        }
    }

    // ---- Interface Modes & Foreground Services ----
    fun setInterfaceMode(mode: InterfaceMode) {
        viewModelScope.launch {
            container.preferences.setInterfaceMode(mode)
            when (mode) {
                InterfaceMode.FLOATING_BUBBLE -> {
                    if (_permissions.value.overlayGranted) {
                        startForegroundCompat(Intent(app, FloatingOverlayService::class.java))
                        showNotice("Floating Assistant Bubble launched.")
                    } else {
                        showNotice("Grant 'Display over other apps' permission in Privacy Center first.")
                    }
                }
                InterfaceMode.MINIMAL_VOICE -> {
                    if (_permissions.value.microphoneGranted) {
                        startForegroundCompat(Intent(app, JarvisVoiceForegroundService::class.java))
                        showNotice("Minimal Background Voice Assistant active.")
                    } else {
                        showNotice("Grant Microphone permission first.")
                    }
                }
                InterfaceMode.FULL_HUD -> {
                    app.stopService(Intent(app, FloatingOverlayService::class.java))
                    app.stopService(Intent(app, JarvisVoiceForegroundService::class.java))
                }
            }
        }
    }

    fun toggleBackgroundVoiceService(enable: Boolean) {
        if (enable) {
            if (!_permissions.value.microphoneGranted) {
                showNotice("Microphone permission required for background voice listening.")
                return
            }
            startForegroundCompat(Intent(app, JarvisVoiceForegroundService::class.java))
            showNotice("Background wake-word service started.")
        } else {
            app.stopService(Intent(app, JarvisVoiceForegroundService::class.java))
            showNotice("Background voice service stopped.")
        }
    }

    // ---- Device Control & Screen Vision ----
    fun runDeviceQuickAction(action: suspend () -> Result<String>) {
        viewModelScope.launch {
            val res = action()
            showNotice(res.getOrElse { it.localizedMessage ?: "Action failed" })
        }
    }

    fun summarizeDocumentUri(uri: Uri) {
        viewModelScope.launch {
            val res = container.deviceController.readAndSummarizeAuthorizedDocument(uri)
            _documentSummary.value = res.getOrElse { "Error reading document: ${it.localizedMessage}" }
        }
    }

    fun analyzeScreenNow(question: String = "What is on my screen?") {
        viewModelScope.launch {
            val lang = settings.value.language
            val includeDev = lang == SupportedLanguage.HINDI || lang == SupportedLanguage.MARATHI
            val report = container.screenVision.analyzeCurrentScreen(
                optionalScreenshot = ScreenCaptureService.lastCapturedBitmap.value,
                userQuestion = question,
                includeDevanagariOcr = includeDev
            )
            _screenReport.value = report
        }
    }

    // ---- Learn by Watching & Workflows ----
    fun startWatchMode() {
        viewModelScope.launch {
            container.watchRecorder.startWatching()
            if (_permissions.value.overlayGranted) {
                startForegroundCompat(Intent(app, FloatingOverlayService::class.java))
            }
        }
    }

    fun pauseWatchMode() = container.watchRecorder.pauseWatching()
    fun resumeWatchMode() = container.watchRecorder.resumeWatching()
    fun addWatchNarration(text: String) = container.watchRecorder.addVoiceNarration(text)

    fun addDemoStepManually(action: DemonstrationEventType, targetApp: String, label: String, input: String = "") {
        container.watchRecorder.recordManualEvent(
            DemonstrationEvent(
                sessionId = watchState.value.sessionId,
                timestampMs = System.currentTimeMillis(),
                eventType = action,
                packageName = targetApp,
                textLabel = label,
                inputText = input
            )
        )
    }

    fun stopAndCompileWatch(name: String) {
        viewModelScope.launch { container.watchRecorder.stopAndCompile(name) }
    }

    fun saveCompiledWorkflow(name: String, trigger: String, desc: String) {
        viewModelScope.launch {
            val saved = container.watchRecorder.saveCompiledWorkflow(name, trigger, desc)
            if (saved != null) showNotice("Saved workflow '${saved.name}'.")
        }
    }

    fun prepareWorkflowExecution(workflow: WorkflowDefinition, loopConfig: LoopConfig = LoopConfig()) {
        container.workflowExecutor.prepareExecution(workflow, loopConfig, _permissions.value.accessibilityEnabled)
    }

    fun confirmWorkflowExecution(workflow: WorkflowDefinition, loopConfig: LoopConfig) {
        container.workflowExecutor.confirmAndExecute(workflow, loopConfig)
    }

    fun dismissWorkflowConfirmation() = container.workflowExecutor.dismissConfirmation()
    fun pauseWorkflowExecution() = container.workflowExecutor.pause()
    fun resumeWorkflowExecution() = container.workflowExecutor.resume()

    fun applyLiveCorrection(type: String, value: String) {
        viewModelScope.launch {
            val updated = container.workflowExecutor.applyLiveCorrection(type, value)
            if (updated != null) showNotice("Correction saved as revision ${updated.revision}.")
        }
    }

    fun saveEditedWorkflow(workflow: WorkflowDefinition, summary: String = "Edited in visual workflow editor") {
        viewModelScope.launch {
            val bumped = workflow.copy(revision = workflow.revision + 1, updatedAtMs = System.currentTimeMillis())
            container.workflowRepo.save(bumped, summary)
            showNotice("Saved '${bumped.name}' (rev ${bumped.revision}).")
        }
    }

    fun scheduleWorkflowDaily(workflow: WorkflowDefinition, timeLabel: String) {
        viewModelScope.launch {
            val updated = workflow.copy(scheduleCronOrDailyTime = timeLabel)
            container.workflowRepo.save(updated, "Scheduled daily at $timeLabel")
            WorkflowScheduleWorker.scheduleDailyWorkflow(app, updated.id, updated.name, settings.value.batteryAwareScheduling)
            showNotice("Scheduled '${updated.name}' daily ($timeLabel) via battery-aware WorkManager.")
        }
    }

    fun rollbackWorkflow(workflowId: String, targetRevision: Int) {
        viewModelScope.launch {
            val restored = container.workflowRepo.rollbackToRevision(workflowId, targetRevision)
            if (restored != null) showNotice("Rolled back '${restored.name}' to revision $targetRevision.")
        }
    }

    fun deleteWorkflow(id: String) {
        viewModelScope.launch {
            container.workflowRepo.delete(id)
            showNotice("Workflow deleted.")
        }
    }

    fun observeRevisions(workflowId: String): Flow<List<WorkflowRevision>> = container.workflowRepo.observeRevisions(workflowId)

    // ---- Memory ----
    fun addOrUpdateMemory(item: MemoryItem, encrypt: Boolean = false) {
        viewModelScope.launch {
            val res = container.memoryRepo.saveMemory(item, encrypt)
            showNotice(if (res.isSuccess) "Memory saved." else res.exceptionOrNull()?.message ?: "Blocked sensitive data.")
        }
    }

    fun deleteMemory(id: Long) {
        viewModelScope.launch { container.memoryRepo.deleteMemory(id) }
    }

    suspend fun exportMemoriesJson(): String = container.memoryRepo.exportJson()

    fun wipeAllMemories() {
        viewModelScope.launch {
            container.memoryRepo.wipeAll()
            showNotice("All memories & knowledge graph permanently wiped.")
        }
    }

    // ---- Models & AI Providers ----
    fun downloadModel(spec: LocalModelSpec) {
        viewModelScope.launch {
            val res = container.modelCatalog.downloadModel(spec)
            if (res.isSuccess) {
                val file = res.getOrThrow()
                if (spec.isSpeechModel) {
                    container.preferences.setActiveVoskModelPath(file.absolutePath)
                    showNotice("Offline Vosk STT model installed: ${spec.name}")
                } else {
                    container.preferences.setActiveLocalModelPath(file.absolutePath)
                    showNotice("Downloaded ${spec.name}. Tap Load to activate.")
                }
            } else {
                showNotice(res.exceptionOrNull()?.localizedMessage ?: "Download failed.")
            }
        }
    }

    fun loadLocalModel(file: File) {
        viewModelScope.launch {
            val res = container.localLlmProvider.loadModel(file)
            if (res.isSuccess) {
                container.preferences.setActiveLocalModelPath(file.absolutePath)
                showNotice(res.getOrThrow())
            } else {
                showNotice(res.exceptionOrNull()?.localizedMessage ?: "Failed to load local model.")
            }
        }
    }

    fun unloadLocalModel() {
        container.localLlmProvider.unloadModel()
        showNotice("Unloaded local LLM from RAM.")
    }

    fun importLocalModelUri(uri: Uri, name: String) {
        viewModelScope.launch {
            val res = container.modelCatalog.importModelFromUri(uri, name)
            if (res.isSuccess) {
                showNotice("Imported model: ${res.getOrThrow().name}")
            } else {
                showNotice("Import failed: ${res.exceptionOrNull()?.localizedMessage}")
            }
        }
    }

    fun deleteModel(spec: LocalModelSpec) {
        container.modelCatalog.deleteModel(spec)
        showNotice("Deleted ${spec.name}.")
    }

    fun saveProviderConfig(config: AiProviderConfig, newApiKey: String?) {
        viewModelScope.launch {
            container.providerConfigRepo.saveConfig(config, newApiKey)
            showNotice("Saved ${config.providerType.displayName} configuration.")
        }
    }

    fun testProviderConnection(type: ProviderType) {
        viewModelScope.launch {
            val res = container.aiBrain.testProvider(type)
            showNotice(res.getOrElse { "Connection test failed: ${it.localizedMessage}" })
        }
    }

    // ---- Productivity ----
    fun refreshDailyBriefing() {
        viewModelScope.launch {
            _dailyBriefing.value = container.proactiveEngine.generateDailyBriefing()
        }
    }

    fun addTask(title: String, category: String = "General") {
        if (title.isBlank()) return
        viewModelScope.launch {
            container.productivityRepo.upsertTask(ProductivityTask(title = title.trim(), category = category))
            refreshDailyBriefing()
        }
    }

    fun toggleTaskDone(task: ProductivityTask) {
        viewModelScope.launch {
            container.productivityRepo.upsertTask(task.copy(isCompleted = !task.isCompleted))
            refreshDailyBriefing()
        }
    }

    fun deleteTask(id: Long) {
        viewModelScope.launch { container.productivityRepo.deleteTask(id) }
    }

    fun addGoal(title: String, target: String) {
        if (title.isBlank()) return
        viewModelScope.launch {
            container.productivityRepo.upsertGoal(GoalItem(title = title.trim(), targetDescription = target.trim()))
            refreshDailyBriefing()
        }
    }

    fun updateGoalProgress(goal: GoalItem, percent: Int) {
        viewModelScope.launch {
            container.productivityRepo.upsertGoal(goal.copy(progressPercent = percent.coerceIn(0, 100)))
        }
    }

    fun saveTodayDiary(summary: String, mood: String) {
        if (summary.isBlank()) return
        val key = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        viewModelScope.launch {
            container.productivityRepo.upsertDiary(DiaryEntry(dateKey = key, summary = summary.trim(), mood = mood))
            showNotice("Daily diary saved for $key.")
        }
    }

    // ---- Remote Access ----
    fun toggleRemoteDashboard(enable: Boolean) {
        viewModelScope.launch {
            container.preferences.setRemoteServerEnabled(enable)
            val port = settings.value.remoteServerPort
            if (enable) {
                val intent = Intent(app, RemoteDashboardService::class.java).putExtra(RemoteDashboardService.EXTRA_PORT, port)
                startForegroundCompat(intent)
                showNotice("Remote LAN Dashboard started on port $port (pairing required).")
            } else {
                app.stopService(Intent(app, RemoteDashboardService::class.java))
                container.remoteServer.stop()
                showNotice("Remote Dashboard stopped.")
            }
        }
    }

    fun regeneratePairingCode() {
        val code = container.remoteServer.generatePairingCode()
        showNotice("New 6-digit pairing code generated: $code (valid 5 min).")
    }

    fun revokeRemoteDevice(id: String) {
        viewModelScope.launch {
            container.remoteAccessRepo.revokeDevice(id)
            showNotice("Revoked remote device access.")
        }
    }

    fun revokeAllRemoteDevices() {
        viewModelScope.launch {
            container.remoteServer.revokeAllSessions()
            showNotice("All remote sessions revoked.")
        }
    }

    // ---- Logs & Preferences ----
    fun clearLogs() {
        viewModelScope.launch { container.logRepo.clearAll() }
    }

    fun updateSettings(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    private fun startForegroundCompat(intent: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            app.startForegroundService(intent)
        } else {
            app.startService(intent)
        }
    }
}
