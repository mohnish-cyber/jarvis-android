package com.jarvis.assistant.workflow

import com.jarvis.assistant.automation.JarvisAccessibilityService
import com.jarvis.core.data.repository.ActivityLogRepository
import com.jarvis.core.data.repository.WorkflowRepository
import com.jarvis.core.domain.model.*
import com.jarvis.core.domain.workflow.WorkflowCompilationResult
import com.jarvis.core.domain.workflow.WorkflowCompiler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

enum class WatchSessionStatus {
    IDLE,
    RECORDING,
    PAUSED,
    READY_TO_SAVE
}

data class WatchModeState(
    val status: WatchSessionStatus = WatchSessionStatus.IDLE,
    val sessionId: String = "",
    val startedAtMs: Long = 0L,
    val events: List<DemonstrationEvent> = emptyList(),
    val redactedCount: Int = 0,
    val lastCompilation: WorkflowCompilationResult? = null,
    val statusMessage: String = "Ready to visibly record your demonstration."
)

/**
 * Learn-by-Watching Stage A & B:
 * Visible demonstration recorder with explicit pause/resume/stop controls,
 * voice narration attachment, and automatic exclusion of passwords/OTPs/banking screens.
 */
class WatchModeRecorder(
    private val workflowRepo: WorkflowRepository,
    private val logRepo: ActivityLogRepository
) {
    private val _state = MutableStateFlow(WatchModeState())
    val state: StateFlow<WatchModeState> = _state.asStateFlow()

    suspend fun startWatching(): Boolean {
        val sid = "watch_${UUID.randomUUID().toString().take(8)}"
        _state.value = WatchModeState(
            status = WatchSessionStatus.RECORDING,
            sessionId = sid,
            startedAtMs = System.currentTimeMillis(),
            events = emptyList(),
            redactedCount = 0,
            lastCompilation = null,
            statusMessage = "RECORDING VISIBLE — Perform your task normally. Passwords & banking windows are excluded."
        )
        JarvisAccessibilityService.watchEventListener = { ev -> onCapturedEvent(ev) }
        logRepo.log(LogCategory.WORKFLOW, LogSeverity.INFO, "Watch Mode started", "Visible recording session $sid initiated")
        return true
    }

    fun pauseWatching() {
        if (_state.value.status != WatchSessionStatus.RECORDING) return
        _state.value = _state.value.copy(
            status = WatchSessionStatus.PAUSED,
            statusMessage = "Watch Mode PAUSED — Events are not being recorded."
        )
    }

    fun resumeWatching() {
        if (_state.value.status != WatchSessionStatus.PAUSED) return
        _state.value = _state.value.copy(
            status = WatchSessionStatus.RECORDING,
            statusMessage = "RECORDING VISIBLE — Resumed capturing demonstration."
        )
    }

    fun addVoiceNarration(narration: String) {
        val cur = _state.value
        if (cur.status != WatchSessionStatus.RECORDING || narration.isBlank()) return
        val ev = DemonstrationEvent(
            id = (cur.events.size + 1).toLong(),
            sessionId = cur.sessionId,
            timestampMs = System.currentTimeMillis(),
            eventType = DemonstrationEventType.VOICE_NARRATION,
            narration = narration.trim()
        )
        _state.value = cur.copy(events = cur.events + ev)
    }

    /** Also allows manual/programmatic step addition during testing or when AccessibilityService isn't active */
    fun recordManualEvent(event: DemonstrationEvent) {
        onCapturedEvent(event)
    }

    suspend fun stopAndCompile(workflowName: String = "Learned Workflow"): WorkflowCompilationResult {
        JarvisAccessibilityService.watchEventListener = null
        val cur = _state.value
        val result = WorkflowCompiler.compile(
            name = workflowName,
            events = cur.events
        )
        _state.value = cur.copy(
            status = WatchSessionStatus.READY_TO_SAVE,
            lastCompilation = result,
            statusMessage = "Compiled ${result.workflow.steps.size} steps (${result.redactedEventCount} sensitive events excluded, ${result.collapsedNoiseCount} redundant events cleaned)."
        )
        logRepo.log(
            LogCategory.WORKFLOW,
            LogSeverity.INFO,
            "Watch Mode compiled '${result.workflow.name}'",
            "Steps=${result.workflow.steps.size}, Clarifications=${result.clarificationsNeeded.size}"
        )
        return result
    }

    suspend fun saveCompiledWorkflow(customName: String, triggerPhrase: String, description: String): WorkflowDefinition? {
        val compiled = _state.value.lastCompilation?.workflow ?: return null
        val finalWf = compiled.copy(
            name = customName.trim().ifBlank { compiled.name },
            triggerPhrase = triggerPhrase.trim().ifBlank { customName.trim().lowercase() },
            description = description.trim().ifBlank { compiled.description },
            updatedAtMs = System.currentTimeMillis()
        )
        workflowRepo.save(finalWf, "Initial Watch Mode compilation")
        _state.value = WatchModeState(statusMessage = "Saved workflow '${finalWf.name}' (${finalWf.steps.size} steps).")
        logRepo.log(LogCategory.WORKFLOW, LogSeverity.INFO, "Saved workflow '${finalWf.name}'", "id=${finalWf.id}")
        return finalWf
    }

    fun cancelRecording() {
        JarvisAccessibilityService.watchEventListener = null
        _state.value = WatchModeState(statusMessage = "Watch Mode cancelled.")
    }

    private fun onCapturedEvent(raw: DemonstrationEvent) {
        val cur = _state.value
        if (cur.status != WatchSessionStatus.RECORDING) return
        if (raw.redactedReason != null) {
            _state.value = cur.copy(redactedCount = cur.redactedCount + 1)
            return
        }
        val stamped = raw.copy(
            id = (cur.events.size + 1).toLong(),
            sessionId = cur.sessionId
        )
        _state.value = cur.copy(events = (cur.events + stamped).takeLast(120))
    }
}
