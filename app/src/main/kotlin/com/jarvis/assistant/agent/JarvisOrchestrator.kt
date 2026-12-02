package com.jarvis.assistant.agent

import android.content.Context
import android.net.Uri
import com.jarvis.assistant.ai.AiBrainCoordinator
import com.jarvis.assistant.ai.AiChatRequest
import com.jarvis.assistant.ai.AiStreamEvent
import com.jarvis.assistant.automation.JarvisAccessibilityService
import com.jarvis.assistant.device.AndroidDeviceController
import com.jarvis.assistant.device.JarvisNotificationListenerService
import com.jarvis.assistant.proactive.ProactiveAssistantEngine
import com.jarvis.assistant.research.InternetResearchEngine
import com.jarvis.assistant.screen.ScreenCaptureService
import com.jarvis.assistant.screen.ScreenVisionAnalyzer
import com.jarvis.assistant.system.PermissionInspector
import com.jarvis.assistant.voice.JarvisTtsEngine
import com.jarvis.assistant.voice.VoicePipelineManager
import com.jarvis.assistant.workflow.WatchModeRecorder
import com.jarvis.assistant.workflow.WorkflowExecutor
import com.jarvis.assistant.workflow.WorkflowScheduleWorker
import com.jarvis.core.data.preferences.AppPreferencesStore
import com.jarvis.core.data.preferences.AppSettings
import com.jarvis.core.data.repository.*
import com.jarvis.core.domain.language.LanguageDetector
import com.jarvis.core.domain.model.*
import com.jarvis.core.domain.router.IntelligentTaskRouter
import com.jarvis.core.domain.router.RoutingPolicy
import com.jarvis.core.domain.security.ToolSchemaRegistry
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.util.UUID

/**
 * Autonomous Multi-Agent Orchestrator implementing the 8-stage pipeline:
 * Understand request -> Create plan -> Validate permissions -> Assess risk ->
 * Obtain confirmation -> Execute action -> Verify result -> Save approved learning.
 */
class JarvisOrchestrator(
    private val context: Context,
    private val preferences: AppPreferencesStore,
    private val conversationRepo: ConversationRepository,
    private val memoryRepo: MemoryRepository,
    private val workflowRepo: WorkflowRepository,
    private val productivityRepo: ProductivityRepository,
    private val logRepo: ActivityLogRepository,
    private val aiBrain: AiBrainCoordinator,
    private val voicePipeline: VoicePipelineManager,
    private val ttsEngine: JarvisTtsEngine,
    private val deviceController: AndroidDeviceController,
    private val screenVision: ScreenVisionAnalyzer,
    private val watchRecorder: WatchModeRecorder,
    private val workflowExecutor: WorkflowExecutor,
    private val researchEngine: InternetResearchEngine,
    private val proactiveEngine: ProactiveAssistantEngine
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var activeTaskJob: Job? = null

    private val _sessionId = MutableStateFlow("default_session")
    val sessionId: StateFlow<String> = _sessionId.asStateFlow()

    private val _assistantState = MutableStateFlow(AssistantState.IDLE)
    val assistantState: StateFlow<AssistantState> = _assistantState.asStateFlow()

    private val _streamingText = MutableStateFlow("")
    val streamingText: StateFlow<String> = _streamingText.asStateFlow()

    private val _pendingPlan = MutableStateFlow<ExecutionPlan?>(null)
    val pendingPlan: StateFlow<ExecutionPlan?> = _pendingPlan.asStateFlow()

    private val _shortTermContext = MutableStateFlow<List<String>>(emptyList())
    val shortTermContext: StateFlow<List<String>> = _shortTermContext.asStateFlow()

    private val _privateSessionMessages = MutableStateFlow<List<ConversationMessage>>(emptyList())
    val privateSessionMessages: StateFlow<List<ConversationMessage>> = _privateSessionMessages.asStateFlow()

    private val _lastRouteDecision = MutableStateFlow<RouteDecision?>(null)
    val lastRouteDecision: StateFlow<RouteDecision?> = _lastRouteDecision.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val persistedMessages: Flow<List<ConversationMessage>> = _sessionId.flatMapLatest { sid ->
        conversationRepo.observeSession(sid)
    }

    fun triggerPushToTalk() {
        scope.launch {
            val settings = preferences.settingsFlow.first()
            _assistantState.value = AssistantState.LISTENING
            voicePipeline.startListening(
                engineType = settings.sttEngine,
                language = settings.language,
                wakeWord = settings.wakeWord,
                requireWakeWord = false,
                micSensitivity = settings.micSensitivity,
                voskModelPath = settings.activeVoskModelPath
            ) { recognized ->
                scope.launch {
                    handleUserInput(recognized, speakResponse = true)
                }
            }
        }
    }

    fun stopVoiceAndSpeech() {
        voicePipeline.stopListening()
        ttsEngine.interrupt()
        if (_assistantState.value == AssistantState.LISTENING || _assistantState.value == AssistantState.SPEAKING) {
            _assistantState.value = AssistantState.IDLE
        }
    }

    /** Global Emergency Stop button handler — halts everything safely and immediately */
    fun emergencyStop() {
        activeTaskJob?.cancel()
        activeTaskJob = null
        voicePipeline.stopListening()
        ttsEngine.interrupt()
        workflowExecutor.cancelExecution()
        watchRecorder.cancelRecording()
        _pendingPlan.value = null
        _streamingText.value = ""
        _assistantState.value = AssistantState.IDLE
        scope.launch {
            logRepo.log(LogCategory.SECURITY, LogSeverity.SECURITY, "EMERGENCY STOP ACTIVATED", "All active AI, voice, watch, and automation tasks halted immediately.")
        }
    }

    suspend fun handleUserInput(rawInput: String, speakResponse: Boolean = false): String {
        val text = rawInput.trim()
        if (text.isEmpty()) return ""

        val settings = preferences.settingsFlow.first()
        val detectedLang = LanguageDetector.detect(text, settings.language)

        // Update short-term working memory
        _shortTermContext.value = (_shortTermContext.value + "User: $text").takeLast(10)

        val userMsg = ConversationMessage(
            sessionId = _sessionId.value,
            role = "user",
            content = text,
            detectedLanguage = detectedLang,
            isPrivate = settings.privateConversationMode
        )
        recordMessage(userMsg, settings)

        _assistantState.value = AssistantState.THINKING
        _streamingText.value = ""

        val policy = RoutingPolicy(
            localOnlyMode = settings.localOnlyMode,
            hasLocalLlmReady = aiBrain.isLocalModelLoaded(),
            hasOnlineProviderReady = aiBrain.hasReadyOnlineProvider(),
            allowCloudFallback = settings.allowCloudFallback,
            preferOnlineForComplexReasoning = settings.preferOnlineForComplex
        )
        val decision = IntelligentTaskRouter.route(text, policy)
        _lastRouteDecision.value = decision
        logRepo.log(LogCategory.AI, LogSeverity.INFO, "Routed to ${decision.target}", "${decision.agentRole}: ${decision.reason}")

        val reply = when (decision.target) {
            RouteTarget.WORKFLOW_ENGINE -> handleWorkflowRoute(decision, settings)
            RouteTarget.SCREEN_VISION -> handleScreenVisionRoute(decision, settings)
            RouteTarget.MEMORY_ENGINE -> handleMemoryRoute(decision, settings)
            RouteTarget.DETERMINISTIC_TOOL -> handleDeterministicToolRoute(decision, settings)
            RouteTarget.WEB_RESEARCH -> handleResearchRoute(decision, settings)
            RouteTarget.LOCAL_LLM, RouteTarget.ONLINE_LLM -> handleLlmRoute(text, decision, detectedLang, settings)
        }

        if (reply.isNotBlank() && speakResponse) {
            _assistantState.value = AssistantState.SPEAKING
            ttsEngine.speak(
                text = reply,
                language = detectedLang,
                speechRate = settings.ttsSpeechRate,
                pitch = settings.ttsPitch
            ) {
                if (_assistantState.value == AssistantState.SPEAKING) {
                    _assistantState.value = AssistantState.IDLE
                }
                // Optional automatic conversation continuation
                if (settings.continuousListening) {
                    triggerPushToTalk()
                }
            }
        } else if (_assistantState.value != AssistantState.RECORDING) {
            _assistantState.value = AssistantState.IDLE
        }

        return reply
    }

    suspend fun approvePendingPlan(): String {
        val plan = _pendingPlan.value ?: return "No pending action plan."
        _pendingPlan.value = null
        val settings = preferences.settingsFlow.first()
        _assistantState.value = AssistantState.EXECUTING

        val outputs = mutableListOf<String>()
        for (call in plan.steps) {
            val result = executeValidatedTool(call, settings)
            outputs.add(result.output)
        }
        val combined = outputs.joinToString("\n")
        recordMessage(
            ConversationMessage(
                sessionId = _sessionId.value,
                role = "assistant",
                content = combined,
                providerName = "JARVIS Approved Action",
                isOffline = true,
                isPrivate = settings.privateConversationMode
            ),
            settings
        )
        _assistantState.value = AssistantState.IDLE
        return combined
    }

    fun denyPendingPlan() {
        val plan = _pendingPlan.value ?: return
        _pendingPlan.value = null
        scope.launch {
            val settings = preferences.settingsFlow.first()
            logRepo.log(LogCategory.SECURITY, LogSeverity.INFO, "User denied action plan", plan.summary)
            recordMessage(
                ConversationMessage(
                    sessionId = _sessionId.value,
                    role = "assistant",
                    content = "Understood. Cancelled planned action: ${plan.summary}.",
                    providerName = "Safety Manager",
                    isOffline = true,
                    isPrivate = settings.privateConversationMode
                ),
                settings
            )
            _assistantState.value = AssistantState.IDLE
        }
    }

    private suspend fun handleWorkflowRoute(decision: RouteDecision, settings: AppSettings): String {
        return when (decision.matchedToolName) {
            "start_watch_mode" -> {
                watchRecorder.startWatching()
                _assistantState.value = AssistantState.RECORDING
                respondLocal("Watch Mode active. Visible recording started — perform your steps and say 'Jarvis, stop watching' when finished. Passwords and banking screens are automatically excluded.", "Workflow Recorder", settings)
            }
            "stop_watch_mode" -> {
                val res = watchRecorder.stopAndCompile()
                _assistantState.value = AssistantState.IDLE
                val clar = if (res.clarificationsNeeded.isNotEmpty()) "\nClarifications needed:\n• " + res.clarificationsNeeded.joinToString("\n• ") else ""
                respondLocal("Stopped watching and compiled '${res.workflow.name}' with ${res.workflow.steps.size} steps (${res.redactedEventCount} sensitive events excluded). Open Watch Mode to name & save it.$clar", "Workflow Compiler", settings)
            }
            "run_workflow" -> {
                val query = decision.extractedArgs["workflow_query"].orEmpty()
                val iters = decision.extractedArgs["iterations"]?.toIntOrNull()?.coerceIn(1, 25) ?: 1
                val wf = workflowRepo.findByQuery(query)
                if (wf == null) {
                    respondLocal("No saved workflow matched '$query'. Record one using Watch Mode first.", "Workflow Engine", settings)
                } else {
                    val a11yEnabled = PermissionInspector.isAccessibilityServiceEnabled(context)
                    val loopCfg = LoopConfig(
                        mode = if (iters > 1) LoopModeType.FIXED_COUNT else LoopModeType.SINGLE_RUN,
                        targetIterations = iters
                    )
                    workflowExecutor.prepareExecution(wf, loopCfg, a11yEnabled)
                    respondLocal(
                        "Prepared workflow '${wf.name}' (${wf.steps.size} steps, $iters run(s), risk: ${wf.highestRisk}). Please confirm in the Workflow Monitor or confirmation prompt before execution begins.",
                        "Workflow Safety Gate",
                        settings
                    )
                }
            }
            else -> respondLocal("Workflow command noted.", "Workflow Engine", settings)
        }
    }

    private suspend fun handleScreenVisionRoute(decision: RouteDecision, settings: AppSettings): String {
        val question = decision.extractedArgs["question"].orEmpty()
        val includeDev = settings.language == SupportedLanguage.HINDI || settings.language == SupportedLanguage.MARATHI
        val report = screenVision.analyzeCurrentScreen(
            optionalScreenshot = ScreenCaptureService.lastCapturedBitmap.value,
            userQuestion = question,
            includeDevanagariOcr = includeDev
        )
        return respondLocal(report.humanReadableSummary, "Screen Vision (Offline)", settings)
    }

    private suspend fun handleMemoryRoute(decision: RouteDecision, settings: AppSettings): String {
        return when (decision.matchedToolName) {
            "save_memory" -> {
                val rawContent = decision.extractedArgs["content"].orEmpty()
                val extracted = com.jarvis.core.domain.memory.MemoryExtractor.extract(rawContent)
                val title = decision.extractedArgs["title"].orEmpty().ifBlank { extracted.title }
                val category = decision.extractedArgs["category"]?.let {
                    runCatching { MemoryCategory.valueOf(it) }.getOrNull()
                } ?: extracted.category
                val res = memoryRepo.saveMemory(
                    extracted.copy(title = title, content = extracted.content, category = category)
                )
                val msg = if (res.isSuccess) {
                    "Remembered under ${category.displayName} ($title): \"${extracted.content}\""
                } else {
                    res.exceptionOrNull()?.message ?: "Could not save memory."
                }
                respondLocal(msg, "Memory Engine (Local Room)", settings)
            }
            "recall_memory" -> {
                val query = decision.extractedArgs["query"].orEmpty()
                val cleanQ = if (query.contains("remember about me", true)) "" else query
                val matches = memoryRepo.search(MemorySearchQuery(text = cleanQ, limit = 8))
                val msg = if (matches.isEmpty()) {
                    "I do not have any matching memories stored yet. Tell me 'Jarvis, remember ...' to save information."
                } else {
                    "Here is what I remember:\n" + matches.joinToString("\n") { "• [${it.category.displayName}] ${it.content}" }
                }
                respondLocal(msg, "Memory Engine (Local Room)", settings)
            }
            "forget_memory" -> {
                val call = AgentToolCall(
                    id = UUID.randomUUID().toString().take(8),
                    toolName = "forget_memory",
                    arguments = mapOf("query" to decision.extractedArgs["query"].orEmpty()),
                    riskLevel = RiskLevel.HIGH,
                    requiresConfirmation = true
                )
                return proposeOrExecuteTool(call, settings)
            }
            else -> respondLocal("Memory request processed.", "Memory Engine", settings)
        }
    }

    private suspend fun handleDeterministicToolRoute(decision: RouteDecision, settings: AppSettings): String {
        val toolName = decision.matchedToolName ?: return respondLocal("Unrecognized local tool.", "Device Tools", settings)
        if (toolName == "daily_briefing") {
            val b = proactiveEngine.generateDailyBriefing()
            val formatted = buildString {
                appendLine(b.greeting)
                appendLine("• ${b.batterySummary}")
                appendLine("• ${b.notes}")
                if (b.pendingTasks.isNotEmpty()) {
                    appendLine("Top tasks: " + b.pendingTasks.take(4).joinToString("; ") { it.title })
                }
                if (b.upcomingEvents.isNotEmpty()) {
                    appendLine("Upcoming events: " + b.upcomingEvents.take(3).joinToString("; ") { it.title })
                }
            }
            return respondLocal(formatted.trim(), "Proactive Briefing (Local)", settings)
        }
        val call = AgentToolCall(
            id = UUID.randomUUID().toString().take(8),
            toolName = toolName,
            arguments = decision.extractedArgs
        )
        return proposeOrExecuteTool(call, settings)
    }

    private suspend fun handleResearchRoute(decision: RouteDecision, settings: AppSettings): String {
        val query = decision.extractedArgs["query"].orEmpty()
        val result = researchEngine.research(query, settings.searchProviderEndpoint)
        return if (result.isSuccess) {
            val r = result.getOrThrow()
            val text = "${r.summary}\n\n[${r.verifiedFactNote}]"
            val msg = ConversationMessage(
                sessionId = _sessionId.value,
                role = "assistant",
                content = text,
                providerName = "Internet Research (Online)",
                isOffline = false,
                citations = r.citations,
                isPrivate = settings.privateConversationMode
            )
            recordMessage(msg, settings)
            text
        } else {
            respondLocal("Internet research failed: ${result.exceptionOrNull()?.localizedMessage}", "Internet Research", settings)
        }
    }

    private suspend fun handleLlmRoute(
        userPrompt: String,
        decision: RouteDecision,
        detectedLang: SupportedLanguage,
        settings: AppSettings
    ): String {
        val relevantMemories = memoryRepo.search(MemorySearchQuery(text = userPrompt, limit = 5))
        val memoryBlock = if (relevantMemories.isNotEmpty()) {
            "\nRelevant user memories:\n" + relevantMemories.joinToString("\n") { "- [${it.category.displayName}] ${it.content}" }
        } else ""

        val systemPrompt = buildString {
            appendLine(settings.personality.systemDirective)
            appendLine("Detected user language: ${detectedLang.displayName}. Reply naturally in the user's language.")
            appendLine("Never claim to have performed device actions unless an approved tool result confirms it.")
            append(memoryBlock)
        }

        val recentHistory = if (settings.privateConversationMode) {
            _privateSessionMessages.value.takeLast(settings.performanceProfile.maxContextMessages)
        } else {
            conversationRepo.getRecent(settings.performanceProfile.maxContextMessages)
        }

        val request = AiChatRequest(
            systemPrompt = systemPrompt,
            messages = recentHistory,
            userPrompt = userPrompt,
            tools = ToolSchemaRegistry.schemas.values.toList()
        )

        var finalReply = ""
        var providerLabel = "Local AI"
        var isOffline = true
        var detectedToolCall: AgentToolCall? = null

        aiBrain.generateResponse(settings, decision, request).collect { event ->
            when (event) {
                is AiStreamEvent.Token -> {
                    _streamingText.value += event.text
                }
                is AiStreamEvent.ToolCallDetected -> {
                    detectedToolCall = event.toolCall
                }
                is AiStreamEvent.Completed -> {
                    finalReply = event.fullText
                    providerLabel = event.providerName
                    isOffline = event.isOffline
                }
                is AiStreamEvent.Error -> {
                    finalReply = event.message
                    providerLabel = "AI Router Notice"
                    isOffline = true
                }
            }
        }
        _streamingText.value = ""

        if (detectedToolCall != null) {
            val toolReply = proposeOrExecuteTool(detectedToolCall!!, settings)
            if (finalReply.isBlank()) return toolReply
        }

        if (finalReply.isBlank()) {
            finalReply = "No AI model response was produced. Load a local model in AI Model Manager or enable an online provider in API Provider Settings."
        }

        val msg = ConversationMessage(
            sessionId = _sessionId.value,
            role = "assistant",
            content = finalReply,
            providerName = providerLabel,
            isOffline = isOffline,
            detectedLanguage = detectedLang,
            isPrivate = settings.privateConversationMode
        )
        recordMessage(msg, settings)
        return finalReply
    }

    private suspend fun proposeOrExecuteTool(rawCall: AgentToolCall, settings: AppSettings): String {
        val validation = ToolSchemaRegistry.validate(rawCall)
        if (!validation.isValid || validation.normalizedCall == null) {
            logRepo.log(LogCategory.SECURITY, LogSeverity.SECURITY, "Blocked invalid tool call", validation.errorReason ?: rawCall.toolName)
            return respondLocal("Security blocked action: ${validation.errorReason}", "Safety Manager", settings)
        }

        val call = validation.normalizedCall!!
        val schema = ToolSchemaRegistry.schemas[call.toolName]
        val perms = PermissionInspector.inspect(context)
        if (schema?.requiredPermission == "ACCESSIBILITY") {
            when (perms.accessibilityHealth) {
                AccessibilityHealthStatus.NOT_ENABLED -> {
                    return respondLocal(
                        "Permission required before executing '${call.toolName}': Accessibility Service. Open Accessibility Diagnostics or Privacy Center to enable it.",
                        "Permission Manager",
                        settings
                    )
                }
                AccessibilityHealthStatus.ENABLED_BUT_DISCONNECTED -> {
                    return respondLocal(
                        "Accessibility Service is enabled in Android Settings, but currently disconnected. Open Accessibility Diagnostics to toggle and reconnect it.",
                        "Accessibility Diagnostics",
                        settings
                    )
                }
                else -> Unit
            }
        }
        val missing = buildList {
            if (schema?.requiredPermission == "NOTIFICATION_LISTENER" && !perms.notificationListenerEnabled) add("Notification Access")
        }
        if (missing.isNotEmpty()) {
            return respondLocal(
                "Permission required before executing '${call.toolName}': ${missing.joinToString()}. Open Privacy & Permissions Center to grant it.",
                "Permission Manager",
                settings
            )
        }

        if (call.requiresConfirmation || call.riskLevel >= RiskLevel.HIGH) {
            val plan = ExecutionPlan(
                planId = "plan_${UUID.randomUUID().toString().take(8)}",
                userIntent = call.toolName,
                summary = call.confirmationPrompt ?: "Execute ${call.toolName}",
                steps = listOf(call),
                highestRisk = call.riskLevel,
                requiresConfirmation = true,
                missingPermissions = missing
            )
            _pendingPlan.value = plan
            return respondLocal("Confirmation required: ${plan.summary}. Tap Approve or Deny to continue.", "Safety Manager", settings)
        }

        _assistantState.value = AssistantState.EXECUTING
        val result = executeValidatedTool(call, settings)
        return respondLocal(result.output, "Device Tool (${call.toolName})", settings)
    }

    private suspend fun executeValidatedTool(call: AgentToolCall, settings: AppSettings): AgentToolResult {
        val a11y = JarvisAccessibilityService.current()
        val outcome: Result<String> = when (call.toolName) {
            "open_app" -> deviceController.openApp(call.arguments["app_query"].orEmpty())
            "open_website" -> deviceController.openWebsite(call.arguments["url"].orEmpty())
            "adjust_volume" -> deviceController.adjustMediaVolume(call.arguments["value"].orEmpty())
            "media_control" -> deviceController.controlMediaPlayback(call.arguments["command"].orEmpty())
            "toggle_flashlight" -> deviceController.setFlashlight(call.arguments["state"]?.equals("on", true) == true)
            "read_device_status" -> Result.success(deviceController.readDeviceStatusSummary(call.arguments["metric"] ?: "all"))
            "open_settings" -> deviceController.openSettings(call.arguments["section"] ?: "main")
            "set_alarm" -> deviceController.setAlarm(
                call.arguments["hour"]?.toIntOrNull() ?: 7,
                call.arguments["minute"]?.toIntOrNull() ?: 0,
                call.arguments["label"] ?: "JARVIS Alarm"
            )
            "set_timer" -> deviceController.setTimer(
                call.arguments["seconds"]?.toIntOrNull() ?: 60,
                call.arguments["label"] ?: "JARVIS Timer"
            )
            "create_reminder" -> {
                val title = call.arguments["title"].orEmpty()
                val timeText = call.arguments["time_text"].orEmpty()
                productivityRepo.upsertTask(
                    ProductivityTask(
                        title = if (timeText.isNotBlank()) "$title ($timeText)" else title,
                        category = "Reminder",
                        priority = 3
                    )
                )
                WorkflowScheduleWorker.scheduleReminder(context, title, delayMinutes = 30)
                Result.success("Reminder saved: '$title'${if (timeText.isNotBlank()) " for $timeText" else ""}.")
            }
            "draft_message" -> deviceController.draftSmsMessage(
                call.arguments["recipient"].orEmpty(),
                call.arguments["body"].orEmpty()
            )
            "prepare_email" -> deviceController.prepareEmail(
                call.arguments["to"].orEmpty(),
                call.arguments["subject"].orEmpty(),
                call.arguments["body"].orEmpty()
            )
            "delete_file" -> deviceController.deleteAuthorizedDocument(Uri.parse(call.arguments["uri"].orEmpty()))
            "open_maps" -> deviceController.openMaps(call.arguments["destination"].orEmpty())
            "navigate_device" -> {
                val ok = a11y?.performNavigation(call.arguments["action"].orEmpty()) == true
                if (ok) Result.success("Performed navigation: ${call.arguments["action"]}")
                else Result.failure(IllegalStateException("Accessibility Service not active."))
            }
            "tap_element" -> {
                val sel = SemanticSelector(
                    viewId = call.arguments["view_id"].orEmpty(),
                    text = call.arguments["label"].orEmpty()
                )
                val ok = a11y?.tapBySelector(sel) == true
                if (ok) Result.success("Tapped '${sel.text.ifBlank { sel.viewId }}'")
                else Result.failure(IllegalStateException("Could not locate visible element '${sel.text}'."))
            }
            "scroll_screen" -> {
                val forward = call.arguments["direction"]?.equals("down", true) != false
                val ok = a11y?.scrollScreen(forward) == true
                if (ok) Result.success("Scrolled ${if (forward) "down" else "up"}")
                else Result.failure(IllegalStateException("Accessibility Service not active."))
            }
            "enter_text" -> {
                val ok = a11y?.enterTextBySelector(SemanticSelector(), call.arguments["text"].orEmpty()) == true
                if (ok) Result.success("Entered text into focused field.")
                else Result.failure(IllegalStateException("No safe non-password input field is focused."))
            }
            "read_notifications" -> {
                val list = JarvisNotificationListenerService.notifications.value
                if (list.isEmpty()) Result.success("No active non-sensitive notifications found.")
                else Result.success("Active notifications:\n" + list.take(8).joinToString("\n") { "• ${it.title}: ${it.text}" })
            }
            "forget_memory" -> {
                val deleted = memoryRepo.deleteMatching(call.arguments["query"].orEmpty())
                Result.success("Deleted $deleted matching memory item(s).")
            }
            else -> Result.failure(IllegalArgumentException("Tool '${call.toolName}' has no executor."))
        }

        val output = outcome.getOrElse { "Action failed: ${it.localizedMessage}" }
        logRepo.log(
            LogCategory.DEVICE_CONTROL,
            if (outcome.isSuccess) LogSeverity.INFO else LogSeverity.WARN,
            "Tool ${call.toolName}",
            output
        )
        return AgentToolResult(call.id, call.toolName, outcome.isSuccess, output)
    }

    private suspend fun respondLocal(content: String, providerLabel: String, settings: AppSettings): String {
        val msg = ConversationMessage(
            sessionId = _sessionId.value,
            role = "assistant",
            content = content,
            providerName = providerLabel,
            isOffline = true,
            isPrivate = settings.privateConversationMode
        )
        recordMessage(msg, settings)
        return content
    }

    private suspend fun recordMessage(msg: ConversationMessage, settings: AppSettings) {
        if (settings.privateConversationMode || msg.isPrivate) {
            _privateSessionMessages.value = (_privateSessionMessages.value + msg).takeLast(50)
        } else {
            conversationRepo.appendMessage(msg)
        }
    }

    private fun inferMemoryCategory(text: String): MemoryCategory {
        val lower = text.lowercase()
        return when {
            lower.contains("prefer") || lower.contains("favorite") || lower.contains("like") -> MemoryCategory.PREFERENCE
            lower.contains("project") || lower.contains("working on") -> MemoryCategory.PROJECT
            lower.contains("goal") || lower.contains("exam") || lower.contains("target") -> MemoryCategory.GOAL
            lower.contains("friend") || lower.contains("mom") || lower.contains("dad") || lower.contains("colleague") -> MemoryCategory.PERSON
            lower.contains("today") || lower.contains("diary") -> MemoryCategory.DIARY
            else -> MemoryCategory.FACT
        }
    }
}
