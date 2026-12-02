package com.jarvis.core.domain.workflow

import com.jarvis.core.domain.model.*
import com.jarvis.core.domain.security.SensitiveContentDetector
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

data class WorkflowCompilationResult(
    val workflow: WorkflowDefinition,
    val clarificationsNeeded: List<String>,
    val redactedEventCount: Int,
    val collapsedNoiseCount: Int
)

/**
 * Learn-by-Watching Stage B & F:
 * Converts raw demonstration events into a clean, versioned, semantic WorkflowDefinition
 * and supports revisioned user corrections + rollback.
 */
object WorkflowCompiler {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }

    fun compile(
        name: String,
        events: List<DemonstrationEvent>,
        description: String = "",
        triggerPhrase: String = name.lowercase()
    ): WorkflowCompilationResult {
        val steps = mutableListOf<WorkflowStep>()
        val clarifications = mutableListOf<String>()
        val involvedPackages = linkedSetOf<String>()
        val requiredPermissions = linkedSetOf("ACCESSIBILITY")
        val dynamicVariables = linkedSetOf<String>()
        var redactedCount = 0
        var collapsedNoise = 0

        // Deduplicate consecutive noisy text-input events on the same field (keep latest non-empty value)
        val compacted = mutableListOf<DemonstrationEvent>()
        for (ev in events.sortedBy { it.timestampMs }) {
            if (ev.redactedReason != null ||
                SensitiveContentDetector.isSensitivePackage(ev.packageName) ||
                SensitiveContentDetector.isSensitiveViewId(ev.viewId, ev.textLabel) ||
                SensitiveContentDetector.containsSensitiveData(ev.inputText)
            ) {
                redactedCount++
                continue
            }
            val prev = compacted.lastOrNull()
            if (prev != null &&
                prev.eventType == DemonstrationEventType.TEXT_INPUT &&
                ev.eventType == DemonstrationEventType.TEXT_INPUT &&
                prev.viewId == ev.viewId &&
                prev.packageName == ev.packageName
            ) {
                compacted[compacted.lastIndex] = ev
                collapsedNoise++
                continue
            }
            if (prev != null &&
                prev.eventType == DemonstrationEventType.APP_SWITCH &&
                ev.eventType == DemonstrationEventType.APP_SWITCH &&
                prev.packageName == ev.packageName
            ) {
                collapsedNoise++
                continue
            }
            compacted.add(ev)
        }

        var lastNarration = ""
        for (ev in compacted) {
            if (ev.eventType == DemonstrationEventType.VOICE_NARRATION) {
                lastNarration = ev.narration
                continue
            }
            if (ev.eventType == DemonstrationEventType.SCREEN_TRANSITION) continue
            if (ev.packageName.isNotBlank()) involvedPackages.add(ev.packageName)

            val selector = SemanticSelector(
                viewId = ev.viewId,
                text = ev.textLabel,
                contentDescription = ev.contentDescription,
                className = ev.className
            )

            val stepIndex = steps.size
            val risk = classifyStepRisk(ev)
            val requiresConfirm = risk >= RiskLevel.HIGH

            val step = when (ev.eventType) {
                DemonstrationEventType.APP_SWITCH -> WorkflowStep(
                    stepIndex = stepIndex,
                    actionType = WorkflowActionType.OPEN_APP,
                    targetPackage = ev.packageName,
                    expectedResult = "App ${ev.packageName} is in foreground",
                    riskLevel = RiskLevel.LOW,
                    notes = lastNarration
                )
                DemonstrationEventType.CLICK, DemonstrationEventType.LONG_CLICK -> {
                    if (selector.isEmpty) {
                        clarifications.add("Step ${stepIndex + 1} in ${ev.packageName.ifBlank { "screen" }} had no text/viewId label — please verify its target button or add an OCR label.")
                    }
                    WorkflowStep(
                        stepIndex = stepIndex,
                        actionType = WorkflowActionType.TAP_ELEMENT,
                        targetPackage = ev.packageName,
                        semanticSelector = selector,
                        ocrSelector = ev.textLabel.ifBlank { ev.contentDescription },
                        coordinateFallback = ev.bounds,
                        preconditions = if (ev.packageName.isNotBlank()) listOf("package == ${ev.packageName}") else emptyList(),
                        expectedResult = "Element '${ev.textLabel.ifBlank { ev.viewId }}' activated",
                        riskLevel = risk,
                        requiresConfirmation = requiresConfirm,
                        failureRecovery = FailureRecoveryStrategy.RETRY_SEMANTIC_THEN_OCR,
                        notes = lastNarration
                    )
                }
                DemonstrationEventType.TEXT_INPUT -> {
                    val varName = "input_${stepIndex + 1}"
                    dynamicVariables.add(varName)
                    WorkflowStep(
                        stepIndex = stepIndex,
                        actionType = WorkflowActionType.ENTER_TEXT,
                        targetPackage = ev.packageName,
                        semanticSelector = selector,
                        inputValue = ev.inputText,
                        dynamicVariableName = varName,
                        preconditions = if (ev.packageName.isNotBlank()) listOf("package == ${ev.packageName}") else emptyList(),
                        expectedResult = "Field contains entered text",
                        riskLevel = RiskLevel.MEDIUM,
                        requiresConfirmation = false,
                        failureRecovery = FailureRecoveryStrategy.PAUSE_AND_ASK_USER,
                        notes = lastNarration
                    )
                }
                DemonstrationEventType.SCROLL_DOWN -> WorkflowStep(
                    stepIndex = stepIndex,
                    actionType = WorkflowActionType.SCROLL_DOWN,
                    targetPackage = ev.packageName,
                    expectedResult = "Viewport scrolled down",
                    notes = lastNarration
                )
                DemonstrationEventType.SCROLL_UP -> WorkflowStep(
                    stepIndex = stepIndex,
                    actionType = WorkflowActionType.SCROLL_UP,
                    targetPackage = ev.packageName,
                    expectedResult = "Viewport scrolled up",
                    notes = lastNarration
                )
                DemonstrationEventType.SWIPE -> WorkflowStep(
                    stepIndex = stepIndex,
                    actionType = WorkflowActionType.SWIPE,
                    targetPackage = ev.packageName,
                    coordinateFallback = ev.bounds,
                    expectedResult = "Swipe gesture completed",
                    notes = lastNarration
                )
                DemonstrationEventType.NAVIGATE_BACK -> WorkflowStep(
                    stepIndex = stepIndex,
                    actionType = WorkflowActionType.NAVIGATE_BACK,
                    targetPackage = ev.packageName,
                    expectedResult = "Navigated back",
                    notes = lastNarration
                )
                DemonstrationEventType.NAVIGATE_HOME -> WorkflowStep(
                    stepIndex = stepIndex,
                    actionType = WorkflowActionType.NAVIGATE_HOME,
                    expectedResult = "Returned to home screen",
                    notes = lastNarration
                )
                else -> null
            }

            if (step != null) {
                steps.add(step)
                lastNarration = ""
            }
        }

        val highestRisk = steps.maxOfOrNull { it.riskLevel } ?: RiskLevel.LOW
        val workflow = WorkflowDefinition(
            id = "wf_${UUID.randomUUID().toString().take(8)}",
            schemaVersion = 1,
            revision = 1,
            name = name.ifBlank { "Learned Workflow" },
            description = description.ifBlank { "Compiled from ${events.size} demonstrated events (${steps.size} executable steps)" },
            triggerPhrase = triggerPhrase,
            involvedPackages = involvedPackages.toList(),
            requiredPermissions = requiredPermissions.toList(),
            initialConditions = listOf("Device unlocked", "Accessibility service active"),
            dynamicVariables = dynamicVariables.toList(),
            steps = steps,
            successConditions = listOf("All ${steps.size} steps verified without error"),
            failureConditions = listOf("Target element missing after retries", "Protected/sensitive window encountered", "User cancelled execution"),
            estimatedDurationSec = (steps.size * 3).coerceAtLeast(3),
            highestRisk = highestRisk
        )

        return WorkflowCompilationResult(
            workflow = workflow,
            clarificationsNeeded = clarifications,
            redactedEventCount = redactedCount,
            collapsedNoiseCount = collapsedNoise
        )
    }

    fun applyCorrection(
        current: WorkflowDefinition,
        stepIndex: Int,
        correctionType: String,
        newValue: String
    ): Pair<WorkflowDefinition, WorkflowRevision> {
        val updatedSteps = current.steps.toMutableList()
        var summary = "Updated step ${stepIndex + 1}"
        when (correctionType) {
            "SKIP_STEP" -> {
                if (stepIndex in updatedSteps.indices) {
                    updatedSteps.removeAt(stepIndex)
                    summary = "Removed step ${stepIndex + 1} per user correction"
                }
            }
            "REPLACE_SELECTOR" -> {
                if (stepIndex in updatedSteps.indices) {
                    val existing = updatedSteps[stepIndex]
                    updatedSteps[stepIndex] = existing.copy(
                        semanticSelector = existing.semanticSelector.copy(text = newValue),
                        ocrSelector = newValue
                    )
                    summary = "Changed step ${stepIndex + 1} target selector to '$newValue'"
                }
            }
            "CHANGE_APP" -> {
                if (stepIndex in updatedSteps.indices) {
                    val existing = updatedSteps[stepIndex]
                    updatedSteps[stepIndex] = existing.copy(targetPackage = newValue)
                    summary = "Changed step ${stepIndex + 1} app to '$newValue'"
                }
            }
            "UPDATE_INPUT" -> {
                if (stepIndex in updatedSteps.indices) {
                    val existing = updatedSteps[stepIndex]
                    updatedSteps[stepIndex] = existing.copy(inputValue = newValue)
                    summary = "Updated step ${stepIndex + 1} text input"
                }
            }
        }
        val reindexed = updatedSteps.mapIndexed { idx, s -> s.copy(stepIndex = idx) }
        val nextRevision = current.revision + 1
        val updatedWorkflow = current.copy(
            revision = nextRevision,
            steps = reindexed,
            highestRisk = reindexed.maxOfOrNull { it.riskLevel } ?: RiskLevel.LOW,
            updatedAtMs = System.currentTimeMillis()
        )
        val snapshot = WorkflowRevision(
            workflowId = updatedWorkflow.id,
            revision = nextRevision,
            changeSummary = summary,
            serializedWorkflowJson = serialize(updatedWorkflow)
        )
        return updatedWorkflow to snapshot
    }

    fun serialize(workflow: WorkflowDefinition): String = json.encodeToString(workflow)

    fun deserialize(rawJson: String): WorkflowDefinition = json.decodeFromString(rawJson)

    private fun classifyStepRisk(ev: DemonstrationEvent): RiskLevel {
        val label = "${ev.textLabel} ${ev.contentDescription} ${ev.viewId}".lowercase()
        return when {
            listOf("delete", "remove", "erase", "pay", "buy", "purchase", "checkout", "confirm order", "transfer").any { label.contains(it) } -> RiskLevel.CRITICAL
            listOf("send", "post", "share", "submit", "publish", "uninstall").any { label.contains(it) } -> RiskLevel.HIGH
            ev.eventType == DemonstrationEventType.TEXT_INPUT -> RiskLevel.MEDIUM
            else -> RiskLevel.LOW
        }
    }
}

sealed class LoopDecision {
    data object Continue : LoopDecision()
    data class Stop(val reason: String, val isSuccess: Boolean) : LoopDecision()
}

class LoopGuard(private val config: LoopConfig) {
    private var lastActionFingerprint: String = ""
    private var duplicateCount: Int = 0
    private var consecutiveFailures: Int = 0

    fun validateStart(): String? {
        if (config.mode != LoopModeType.SINGLE_RUN && !config.confirmedByUser) {
            return "Loop conditions and limits must be confirmed by the user before execution."
        }
        if (config.targetIterations < 1) return "Iteration count must be at least 1."
        if (config.targetIterations > config.maxIterationsLimit) {
            return "Requested ${config.targetIterations} iterations exceeds safety limit of ${config.maxIterationsLimit}."
        }
        return null
    }

    fun evaluateBeforeIteration(
        completedIterations: Int,
        startedAtMs: Long,
        nowMs: Long,
        latestScreenText: String = ""
    ): LoopDecision {
        val effectiveTarget = when (config.mode) {
            LoopModeType.SINGLE_RUN -> 1
            LoopModeType.FIXED_COUNT -> config.targetIterations.coerceAtMost(config.maxIterationsLimit)
            LoopModeType.UNTIL_CONDITION -> config.maxIterationsLimit
        }
        if (completedIterations >= effectiveTarget) {
            return LoopDecision.Stop("Reached target iteration count ($completedIterations).", isSuccess = true)
        }
        if ((nowMs - startedAtMs) >= config.maxDurationMs) {
            return LoopDecision.Stop("Reached maximum execution duration limit (${config.maxDurationMs / 1000}s).", isSuccess = false)
        }
        if (consecutiveFailures >= config.maxConsecutiveFailures) {
            return LoopDecision.Stop("Stopped after $consecutiveFailures consecutive failures.", isSuccess = false)
        }
        if (config.mode == LoopModeType.UNTIL_CONDITION &&
            config.stopConditionText.isNotBlank() &&
            latestScreenText.contains(config.stopConditionText, ignoreCase = true)
        ) {
            return LoopDecision.Stop("Stop condition satisfied: '${config.stopConditionText}'.", isSuccess = true)
        }
        return LoopDecision.Continue
    }

    fun recordStepResult(fingerprint: String, success: Boolean): LoopDecision {
        if (!success) {
            consecutiveFailures++
            if (consecutiveFailures >= config.maxConsecutiveFailures) {
                return LoopDecision.Stop("Consecutive failure threshold reached ($consecutiveFailures).", isSuccess = false)
            }
            return LoopDecision.Continue
        }
        consecutiveFailures = 0
        if (fingerprint.isNotBlank() && fingerprint == lastActionFingerprint) {
            duplicateCount++
            if (duplicateCount >= 3) {
                return LoopDecision.Stop("Duplicate-action safety guard triggered (repeated identical UI state).", isSuccess = false)
            }
        } else {
            lastActionFingerprint = fingerprint
            duplicateCount = 0
        }
        return LoopDecision.Continue
    }
}
