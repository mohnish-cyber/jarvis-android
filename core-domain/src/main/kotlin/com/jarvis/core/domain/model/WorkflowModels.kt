package com.jarvis.core.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class ElementBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
}

@Serializable
data class ScreenElement(
    val viewId: String = "",
    val className: String = "",
    val text: String = "",
    val contentDescription: String = "",
    val packageName: String = "",
    val clickable: Boolean = false,
    val scrollable: Boolean = false,
    val editable: Boolean = false,
    val isPassword: Boolean = false,
    val bounds: ElementBounds = ElementBounds(0, 0, 0, 0)
) {
    val bestLabel: String
        get() = text.ifBlank { contentDescription }.ifBlank { viewId.substringAfterLast('/') }
}

@Serializable
data class ScreenSnapshot(
    val timestampMs: Long = System.currentTimeMillis(),
    val activePackage: String = "",
    val activeClassName: String = "",
    val elements: List<ScreenElement> = emptyList(),
    val ocrText: String = "",
    val isProtectedWindow: Boolean = false,
    val containsSensitiveFields: Boolean = false
)

@Serializable
enum class DemonstrationEventType {
    APP_SWITCH,
    CLICK,
    LONG_CLICK,
    SCROLL_DOWN,
    SCROLL_UP,
    SWIPE,
    TEXT_INPUT,
    NAVIGATE_BACK,
    NAVIGATE_HOME,
    VOICE_NARRATION,
    SCREEN_TRANSITION
}

@Serializable
data class DemonstrationEvent(
    val id: Long = 0,
    val sessionId: String,
    val timestampMs: Long,
    val eventType: DemonstrationEventType,
    val packageName: String = "",
    val className: String = "",
    val viewId: String = "",
    val textLabel: String = "",
    val contentDescription: String = "",
    val inputText: String = "", // Never populated for password/OTP/sensitive fields
    val bounds: ElementBounds? = null,
    val narration: String = "",
    val screenshotRef: String? = null,
    val redactedReason: String? = null
)

@Serializable
enum class WorkflowActionType {
    OPEN_APP,
    TAP_ELEMENT,
    ENTER_TEXT,
    SCROLL_DOWN,
    SCROLL_UP,
    SWIPE,
    WAIT,
    NAVIGATE_BACK,
    NAVIGATE_HOME,
    OPEN_URL,
    DEVICE_TOOL,
    VERIFY_SCREEN
}

@Serializable
enum class FailureRecoveryStrategy {
    PAUSE_AND_ASK_USER,
    RETRY_SEMANTIC_THEN_OCR,
    SKIP_STEP,
    ABORT_WORKFLOW
}

@Serializable
data class SemanticSelector(
    val viewId: String = "",
    val text: String = "",
    val contentDescription: String = "",
    val className: String = ""
) {
    val isEmpty: Boolean
        get() = viewId.isBlank() && text.isBlank() && contentDescription.isBlank()
}

@Serializable
data class WorkflowStep(
    val stepIndex: Int,
    val actionType: WorkflowActionType,
    val targetPackage: String = "",
    val semanticSelector: SemanticSelector = SemanticSelector(),
    val ocrSelector: String = "",
    val coordinateFallback: ElementBounds? = null,
    val inputValue: String = "",
    val dynamicVariableName: String? = null,
    val preconditions: List<String> = emptyList(),
    val expectedResult: String = "",
    val timeoutMs: Long = 8_000L,
    val retryLimit: Int = 2,
    val riskLevel: RiskLevel = RiskLevel.LOW,
    val requiresConfirmation: Boolean = false,
    val failureRecovery: FailureRecoveryStrategy = FailureRecoveryStrategy.PAUSE_AND_ASK_USER,
    val notes: String = ""
)

@Serializable
data class WorkflowDefinition(
    val id: String,
    val schemaVersion: Int = 1,
    val revision: Int = 1,
    val name: String,
    val description: String = "",
    val triggerPhrase: String = "",
    val involvedPackages: List<String> = emptyList(),
    val requiredPermissions: List<String> = emptyList(),
    val initialConditions: List<String> = emptyList(),
    val dynamicVariables: List<String> = emptyList(),
    val steps: List<WorkflowStep> = emptyList(),
    val successConditions: List<String> = emptyList(),
    val failureConditions: List<String> = emptyList(),
    val estimatedDurationSec: Int = 10,
    val highestRisk: RiskLevel = RiskLevel.LOW,
    val scheduleCronOrDailyTime: String? = null, // e.g., "07:30"
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Serializable
data class WorkflowRevision(
    val id: Long = 0,
    val workflowId: String,
    val revision: Int,
    val changeSummary: String,
    val serializedWorkflowJson: String,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Serializable
enum class LoopModeType {
    SINGLE_RUN,
    FIXED_COUNT,
    UNTIL_CONDITION
}

@Serializable
data class LoopConfig(
    val mode: LoopModeType = LoopModeType.SINGLE_RUN,
    val targetIterations: Int = 1,
    val maxIterationsLimit: Int = 25,
    val maxDurationMs: Long = 10 * 60 * 1000L, // 10 min safety cap
    val stopConditionText: String = "", // e.g., "folder is empty" / screen text match
    val delayBetweenIterationsMs: Long = 1_500L,
    val maxConsecutiveFailures: Int = 2,
    val confirmedByUser: Boolean = false
)

@Serializable
enum class ExecutionStatus {
    IDLE,
    AWAITING_CONFIRMATION,
    RUNNING,
    PAUSED,
    AWAITING_USER_CLARIFICATION,
    COMPLETED,
    CANCELLED,
    FAILED
}

@Serializable
data class ExecutionCheckpoint(
    val runId: String,
    val workflowId: String,
    val currentIteration: Int,
    val currentStepIndex: Int,
    val completedStepsCount: Int,
    val lastActionFingerprint: String = "",
    val timestampMs: Long = System.currentTimeMillis()
)

@Serializable
data class ExecutionProgress(
    val runId: String = "",
    val workflowId: String = "",
    val workflowName: String = "",
    val status: ExecutionStatus = ExecutionStatus.IDLE,
    val currentIteration: Int = 0,
    val totalIterations: Int = 1,
    val currentStepIndex: Int = 0,
    val totalSteps: Int = 0,
    val currentStepDescription: String = "",
    val verificationNote: String = "",
    val errorMessage: String? = null,
    val startedAtMs: Long = 0L,
    val logs: List<String> = emptyList()
)
