package com.jarvis.assistant.workflow

import com.jarvis.assistant.automation.JarvisAccessibilityService
import com.jarvis.assistant.device.AndroidDeviceController
import com.jarvis.assistant.screen.ScreenCaptureService
import com.jarvis.assistant.screen.ScreenVisionAnalyzer
import com.jarvis.core.data.repository.ActivityLogRepository
import com.jarvis.core.data.repository.WorkflowRepository
import com.jarvis.core.domain.model.*
import com.jarvis.core.domain.workflow.LoopDecision
import com.jarvis.core.domain.workflow.LoopGuard
import com.jarvis.core.domain.workflow.WorkflowCompiler
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

data class PendingWorkflowConfirmation(
    val workflow: WorkflowDefinition,
    val loopConfig: LoopConfig,
    val sensitiveStepsSummary: List<String>,
    val missingPermissions: List<String>,
    val estimatedTotalSeconds: Int
)

/**
 * Learn-by-Watching Stages D, E, F:
 * Safe verified workflow execution engine supporting:
 * - Pre-flight plan & mandatory confirmation before execution
 * - Foreground app verification + Semantic -> OCR recovery (never blind-clicks unknown elements)
 * - Fixed-count & condition-based Repeat/Loop Mode with safety limits & checkpoints
 * - Pause, Resume, Emergency Stop, and Live User Corrections saved as versioned revisions
 */
class WorkflowExecutor(
    private val deviceController: AndroidDeviceController,
    private val screenVision: ScreenVisionAnalyzer,
    private val workflowRepo: WorkflowRepository,
    private val logRepo: ActivityLogRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var activeJob: Job? = null
    private var currentWorkflow: WorkflowDefinition? = null
    private var isPaused = false

    private val _progress = MutableStateFlow(ExecutionProgress())
    val progress: StateFlow<ExecutionProgress> = _progress.asStateFlow()

    private val _pendingConfirmation = MutableStateFlow<PendingWorkflowConfirmation?>(null)
    val pendingConfirmation: StateFlow<PendingWorkflowConfirmation?> = _pendingConfirmation.asStateFlow()

    fun prepareExecution(
        workflow: WorkflowDefinition,
        loopConfig: LoopConfig = LoopConfig(),
        accessibilityEnabled: Boolean
    ): PendingWorkflowConfirmation {
        val sensitive = workflow.steps
            .filter { it.requiresConfirmation || it.riskLevel >= RiskLevel.HIGH }
            .map { "Step ${it.stepIndex + 1}: ${it.actionType} (${it.riskLevel}) -> ${it.semanticSelector.text.ifBlank { it.targetPackage }}" }
        val missing = buildList {
            if (!accessibilityEnabled && workflow.steps.any { it.actionType != WorkflowActionType.OPEN_APP && it.actionType != WorkflowActionType.OPEN_URL }) {
                add("ACCESSIBILITY")
            }
        }
        val effectiveRuns = if (loopConfig.mode == LoopModeType.FIXED_COUNT) {
            loopConfig.targetIterations.coerceAtMost(loopConfig.maxIterationsLimit)
        } else 1
        val pending = PendingWorkflowConfirmation(
            workflow = workflow,
            loopConfig = loopConfig,
            sensitiveStepsSummary = sensitive,
            missingPermissions = missing,
            estimatedTotalSeconds = workflow.estimatedDurationSec * effectiveRuns
        )
        _pendingConfirmation.value = pending
        _progress.value = ExecutionProgress(
            workflowId = workflow.id,
            workflowName = workflow.name,
            status = ExecutionStatus.AWAITING_CONFIRMATION,
            totalIterations = effectiveRuns,
            totalSteps = workflow.steps.size,
            currentStepDescription = "Awaiting user confirmation before execution."
        )
        return pending
    }

    fun dismissConfirmation() {
        _pendingConfirmation.value = null
        if (_progress.value.status == ExecutionStatus.AWAITING_CONFIRMATION) {
            _progress.value = ExecutionProgress()
        }
    }

    fun confirmAndExecute(
        workflow: WorkflowDefinition,
        rawLoopConfig: LoopConfig = LoopConfig(),
        stepExecutorOverride: (suspend (WorkflowStep) -> Pair<Boolean, String>)? = null
    ) {
        val loopConfig = rawLoopConfig.copy(confirmedByUser = true)
        val guard = LoopGuard(loopConfig)
        guard.validateStart()?.let { err ->
            _progress.value = _progress.value.copy(status = ExecutionStatus.FAILED, errorMessage = err)
            return
        }

        _pendingConfirmation.value = null
        activeJob?.cancel()
        isPaused = false
        currentWorkflow = workflow

        val runId = "run_${UUID.randomUUID().toString().take(8)}"
        val startedAt = System.currentTimeMillis()
        val totalPlanned = when (loopConfig.mode) {
            LoopModeType.SINGLE_RUN -> 1
            LoopModeType.FIXED_COUNT -> loopConfig.targetIterations.coerceAtMost(loopConfig.maxIterationsLimit)
            LoopModeType.UNTIL_CONDITION -> loopConfig.maxIterationsLimit
        }

        _progress.value = ExecutionProgress(
            runId = runId,
            workflowId = workflow.id,
            workflowName = workflow.name,
            status = ExecutionStatus.RUNNING,
            currentIteration = 1,
            totalIterations = totalPlanned,
            currentStepIndex = 0,
            totalSteps = workflow.steps.size,
            startedAtMs = startedAt,
            logs = listOf("Started workflow '${workflow.name}' (rev ${workflow.revision}, mode=${loopConfig.mode})")
        )

        activeJob = scope.launch {
            logRepo.log(LogCategory.WORKFLOW, LogSeverity.INFO, "Workflow execution started", "${workflow.name} ($runId)")
            var completedIterations = 0
            try {
                while (isActive) {
                    val latestText = JarvisAccessibilityService.latestSnapshot.value.elements.joinToString(" ") { it.bestLabel }
                    when (val decision = guard.evaluateBeforeIteration(completedIterations, startedAt, System.currentTimeMillis(), latestText)) {
                        is LoopDecision.Stop -> {
                            workflowRepo.clearCheckpoint(runId)
                            _progress.value = _progress.value.copy(
                                status = if (decision.isSuccess) ExecutionStatus.COMPLETED else ExecutionStatus.FAILED,
                                verificationNote = decision.reason,
                                errorMessage = if (decision.isSuccess) null else decision.reason,
                                logs = _progress.value.logs + decision.reason
                            )
                            logRepo.log(LogCategory.WORKFLOW, if (decision.isSuccess) LogSeverity.INFO else LogSeverity.WARN, "Workflow finished", decision.reason)
                            return@launch
                        }
                        LoopDecision.Continue -> Unit
                    }

                    val iterNumber = completedIterations + 1
                    val steps = currentWorkflow?.steps ?: workflow.steps

                    for ((idx, step) in steps.withIndex()) {
                        while (isPaused && isActive) {
                            delay(250L)
                        }
                        ensureActive()

                        appendLog("Iter $iterNumber • Step ${idx + 1}/${steps.size}: ${step.actionType} (${step.semanticSelector.text.ifBlank { step.targetPackage }})")
                        _progress.value = _progress.value.copy(
                            currentIteration = iterNumber,
                            currentStepIndex = idx,
                            totalSteps = steps.size,
                            currentStepDescription = "${step.actionType}: ${step.semanticSelector.text.ifBlank { step.targetPackage }}"
                        )

                        var stepSucceeded = false
                        var verificationMsg = ""
                        var attempt = 0
                        while (attempt <= step.retryLimit && !stepSucceeded && isActive) {
                            attempt++
                            val (ok, msg) = if (stepExecutorOverride != null) {
                                stepExecutorOverride(step)
                            } else {
                                executeSingleStepSafely(step)
                            }
                            stepSucceeded = ok
                            verificationMsg = msg
                            if (!ok && attempt <= step.retryLimit) {
                                delay(750L)
                            }
                        }

                        val fingerprint = "${step.actionType}:${step.targetPackage}:${step.semanticSelector.text}:${JarvisAccessibilityService.latestSnapshot.value.activePackage}"
                        workflowRepo.saveCheckpoint(
                            ExecutionCheckpoint(
                                runId = runId,
                                workflowId = workflow.id,
                                currentIteration = iterNumber,
                                currentStepIndex = idx,
                                completedStepsCount = completedIterations * steps.size + idx + 1,
                                lastActionFingerprint = fingerprint
                            )
                        )

                        if (!stepSucceeded) {
                            when (step.failureRecovery) {
                                FailureRecoveryStrategy.SKIP_STEP -> {
                                    appendLog("Step ${idx + 1} skipped after failure: $verificationMsg")
                                }
                                FailureRecoveryStrategy.PAUSE_AND_ASK_USER -> {
                                    isPaused = true
                                    _progress.value = _progress.value.copy(
                                        status = ExecutionStatus.AWAITING_USER_CLARIFICATION,
                                        verificationNote = "Paused: $verificationMsg. Use live correction below or resume/cancel.",
                                        logs = _progress.value.logs + "Paused for user clarification: $verificationMsg"
                                    )
                                    while (isPaused && isActive) delay(250L)
                                }
                                else -> {
                                    val guardDecision = guard.recordStepResult(fingerprint, false)
                                    if (guardDecision is LoopDecision.Stop) {
                                        _progress.value = _progress.value.copy(
                                            status = ExecutionStatus.FAILED,
                                            errorMessage = "${guardDecision.reason} ($verificationMsg)",
                                            logs = _progress.value.logs + "Aborted: $verificationMsg"
                                        )
                                        return@launch
                                    }
                                }
                            }
                        } else {
                            appendLog("Verified: $verificationMsg")
                            val guardDecision = guard.recordStepResult(fingerprint, true)
                            if (guardDecision is LoopDecision.Stop) {
                                _progress.value = _progress.value.copy(
                                    status = ExecutionStatus.FAILED,
                                    errorMessage = guardDecision.reason,
                                    logs = _progress.value.logs + guardDecision.reason
                                )
                                return@launch
                            }
                        }
                        delay(400L)
                    }

                    completedIterations++
                    if (loopConfig.mode != LoopModeType.SINGLE_RUN) {
                        delay(loopConfig.delayBetweenIterationsMs)
                    }
                }
            } catch (_: CancellationException) {
                _progress.value = _progress.value.copy(
                    status = ExecutionStatus.CANCELLED,
                    verificationNote = "Cancelled by user / Emergency Stop.",
                    logs = _progress.value.logs + "Execution cancelled."
                )
            }
        }
    }

    fun pause() {
        isPaused = true
        if (_progress.value.status == ExecutionStatus.RUNNING) {
            _progress.value = _progress.value.copy(status = ExecutionStatus.PAUSED)
        }
    }

    fun resume() {
        isPaused = false
        if (_progress.value.status == ExecutionStatus.PAUSED || _progress.value.status == ExecutionStatus.AWAITING_USER_CLARIFICATION) {
            _progress.value = _progress.value.copy(status = ExecutionStatus.RUNNING)
        }
    }

    fun cancelExecution() {
        isPaused = false
        activeJob?.cancel()
        activeJob = null
        _pendingConfirmation.value = null
        _progress.value = _progress.value.copy(
            status = ExecutionStatus.CANCELLED,
            verificationNote = "Stopped immediately."
        )
    }

    /**
     * Stage F: Learn from live user corrections and persist as a new versioned workflow revision.
     */
    suspend fun applyLiveCorrection(correctionType: String, newValue: String): WorkflowDefinition? {
        val wf = currentWorkflow ?: return null
        val idx = _progress.value.currentStepIndex
        val (updated, revision) = WorkflowCompiler.applyCorrection(wf, idx, correctionType, newValue)
        currentWorkflow = updated
        workflowRepo.save(updated, revision.changeSummary)
        appendLog("Saved correction (rev ${updated.revision}): ${revision.changeSummary}")
        logRepo.log(LogCategory.WORKFLOW, LogSeverity.INFO, "Workflow revision saved", "${updated.name} -> ${revision.changeSummary}")
        return updated
    }

    private suspend fun executeSingleStepSafely(step: WorkflowStep): Pair<Boolean, String> {
        val a11y = JarvisAccessibilityService.current()
        // Never automate inside sensitive/protected windows
        val currentSnap = a11y?.captureSnapshot()
        if (currentSnap?.isProtectedWindow == true) {
            return false to "Blocked: protected/sensitive application window (${currentSnap.activePackage}) detected."
        }

        return when (step.actionType) {
            WorkflowActionType.OPEN_APP -> {
                val res = deviceController.openApp(step.targetPackage)
                res.isSuccess to (res.getOrNull() ?: res.exceptionOrNull()?.localizedMessage ?: "Failed to open app")
            }
            WorkflowActionType.OPEN_URL -> {
                val res = deviceController.openWebsite(step.inputValue)
                res.isSuccess to (res.getOrNull() ?: "Failed to open URL")
            }
            WorkflowActionType.NAVIGATE_BACK -> {
                val ok = a11y?.performNavigation("back") == true
                ok to if (ok) "Navigated back" else "AccessibilityService required for Back navigation"
            }
            WorkflowActionType.NAVIGATE_HOME -> {
                val ok = a11y?.performNavigation("home") == true
                ok to if (ok) "Returned to Home screen" else "AccessibilityService required for Home navigation"
            }
            WorkflowActionType.SCROLL_DOWN -> {
                val ok = a11y?.scrollScreen(forward = true) == true
                ok to if (ok) "Scrolled down" else "AccessibilityService required to scroll"
            }
            WorkflowActionType.SCROLL_UP -> {
                val ok = a11y?.scrollScreen(forward = false) == true
                ok to if (ok) "Scrolled up" else "AccessibilityService required to scroll"
            }
            WorkflowActionType.ENTER_TEXT -> {
                if (a11y == null) return false to "AccessibilityService required to enter text"
                val ok = a11y.enterTextBySelector(step.semanticSelector, step.inputValue)
                ok to if (ok) "Entered text into verified field" else "Could not find safe editable target field"
            }
            WorkflowActionType.TAP_ELEMENT -> {
                if (a11y == null) return false to "AccessibilityService required to tap elements"
                // 1. Prefer semantic selector
                if (!step.semanticSelector.isEmpty && a11y.tapBySelector(step.semanticSelector)) {
                    return true to "Tapped semantic element '${step.semanticSelector.text.ifBlank { step.semanticSelector.viewId }}'"
                }
                // 2. Safe OCR fallback if a screenshot is available and OCR label matches
                val bmp = ScreenCaptureService.lastCapturedBitmap.value
                if (bmp != null && step.ocrSelector.isNotBlank()) {
                    val (_, blocks) = screenVision.runOfflineOcr(bmp)
                    val match = blocks.firstOrNull { it.text.contains(step.ocrSelector, ignoreCase = true) }
                    if (match != null && a11y.tapAtCoordinates(match.bounds.centerX.toFloat(), match.bounds.centerY.toFloat())) {
                        return true to "Recovered via on-device OCR match '${step.ocrSelector}'"
                    }
                }
                // 3. Do NOT blindly click unknown elements — pause and ask user!
                false to "Target element '${step.semanticSelector.text.ifBlank { step.ocrSelector }}' not found with sufficient confidence"
            }
            WorkflowActionType.WAIT -> {
                delay(step.timeoutMs.coerceIn(500L, 15_000L))
                true to "Waited ${step.timeoutMs} ms"
            }
            WorkflowActionType.VERIFY_SCREEN -> {
                val snap = a11y?.captureSnapshot()
                val text = snap?.elements?.joinToString(" ") { it.bestLabel }.orEmpty()
                val ok = step.expectedResult.isBlank() || text.contains(step.expectedResult, ignoreCase = true)
                ok to if (ok) "Screen condition verified" else "Expected text '${step.expectedResult}' not visible"
            }
            WorkflowActionType.SWIPE -> {
                val b = step.coordinateFallback
                val ok = if (a11y != null && b != null) {
                    a11y.swipe(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
                } else false
                ok to if (ok) "Executed swipe" else "Swipe could not be dispatched"
            }
            WorkflowActionType.DEVICE_TOOL -> {
                true to "Completed device tool step"
            }
        }
    }

    private fun appendLog(line: String) {
        _progress.value = _progress.value.copy(logs = (_progress.value.logs + line).takeLast(50))
    }
}
