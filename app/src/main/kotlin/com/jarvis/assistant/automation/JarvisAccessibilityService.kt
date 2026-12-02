package com.jarvis.assistant.automation

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.jarvis.core.domain.model.*
import com.jarvis.core.domain.security.SensitiveContentDetector
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicLong

/**
 * Sanitized runtime telemetry for Accessibility Diagnostic Center.
 * Never stores screen text, user inputs, OTPs, passwords, or API keys.
 */
data class AccessibilityDiagnosticTelemetry(
    val isConnected: Boolean = false,
    val lastConnectedAtMs: Long? = null,
    val lastDisconnectedAtMs: Long? = null,
    val reconnectCount: Int = 0,
    val lastEventAtMs: Long? = null,
    val lastEventTypeName: String = "None",
    val lastEventPackage: String = "None",
    val totalEventsProcessed: Long = 0L,
    val lastError: String? = null,
    val lastErrorAtMs: Long? = null,
    val errorCount: Int = 0,
    val interruptCount: Int = 0
)

/**
 * Hardened Android AccessibilityService (Android 10–16 compatible) powering:
 * - Semantic Screen Understanding (Accessibility Node Tree inspection)
 * - Safe Semantic Device Control (tap, scroll, swipe, back/home/recents, non-sensitive text entry)
 * - Visible Learn-by-Watching Stage A demonstration capture (only when Watch Mode is explicitly active)
 *
 * Reliability guarantees:
 * - Lightweight onServiceConnected() — never blocks main thread or triggers ANR
 * - Background throttled snapshot traversal off the main thread
 * - Defensive exception isolation on every event & node IPC call
 * - Graceful state restoration on reconnect & clean scope cancellation on unbind/destroy
 * - Strict automatic exclusion of passwords, OTPs, secure input fields, and sensitive packages
 */
class JarvisAccessibilityService : AccessibilityService() {

    private var serviceScope: CoroutineScope? = null
    private var snapshotJob: Job? = null
    private val lastSnapshotRequestMs = AtomicLong(0L)

    override fun onCreate() {
        super.onCreate()
        ensureScope()
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        try {
            ensureScope()
            instanceRef = WeakReference(this)
            val now = System.currentTimeMillis()
            _isConnected.value = true
            _diagnostics.value = _diagnostics.value.copy(
                isConnected = true,
                lastConnectedAtMs = now,
                reconnectCount = _diagnostics.value.reconnectCount + 1
            )
            // Perform initial snapshot asynchronously so onServiceConnected returns immediately
            scheduleAsyncSnapshot(force = true)
        } catch (t: Throwable) {
            recordSanitizedError("onServiceConnected", t)
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        markDisconnected("onUnbind")
        // Return false so Android cleanly calls onServiceConnected() again when re-enabled
        return false
    }

    override fun onDestroy() {
        markDisconnected("onDestroy")
        super.onDestroy()
    }

    override fun onInterrupt() {
        try {
            _diagnostics.value = _diagnostics.value.copy(
                interruptCount = _diagnostics.value.interruptCount + 1
            )
        } catch (t: Throwable) {
            recordSanitizedError("onInterrupt", t)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        try {
            val now = System.currentTimeMillis()
            val pkg = event.packageName?.toString().orEmpty()
            val cls = event.className?.toString().orEmpty()
            val isSensitivePkg = SensitiveContentDetector.isSensitivePackage(pkg)
            val eventType = event.eventType

            // Lightweight diagnostic counter update (zero screen text stored)
            _diagnostics.value = _diagnostics.value.copy(
                isConnected = true,
                lastEventAtMs = now,
                lastEventTypeName = eventTypeName(eventType),
                lastEventPackage = if (isSensitivePkg) "[protected-package]" else pkg.ifBlank { "unknown" },
                totalEventsProcessed = _diagnostics.value.totalEventsProcessed + 1L
            )

            // Throttle snapshot capture off the main thread so TYPE_WINDOW_CONTENT_CHANGED never causes ANR
            if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                scheduleAsyncSnapshot(force = true)
            } else if (eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
                scheduleAsyncSnapshot(force = false)
            }

            // Only emit demonstration events when visible Watch Mode listener is explicitly registered
            val listener = watchEventListener ?: return
            if (pkg == applicationContext.packageName) return

            dispatchWatchEventSafely(event, pkg, cls, isSensitivePkg, listener)
        } catch (t: Throwable) {
            // Isolate per-event exceptions so Android NEVER marks the service as malfunctioning
            recordSanitizedError("onAccessibilityEvent", t)
        }
    }

    private fun dispatchWatchEventSafely(
        event: AccessibilityEvent,
        pkg: String,
        cls: String,
        isSensitivePkg: Boolean,
        listener: (DemonstrationEvent) -> Unit
    ) {
        val source = runCatching { event.source }.getOrNull()
        val viewId = runCatching { source?.viewIdResourceName.orEmpty() }.getOrDefault("")
        val label = runCatching {
            source?.text?.toString().orEmpty()
                .ifBlank { event.text?.joinToString(" ") { it.toString() }.orEmpty() }
        }.getOrDefault("")
        val desc = runCatching { source?.contentDescription?.toString().orEmpty() }.getOrDefault("")
        val isPwd = runCatching { source?.isPassword == true || event.isPassword }.getOrDefault(false)

        val rect = Rect()
        runCatching { source?.getBoundsInScreen(rect) }
        val bounds = if (!rect.isEmpty) ElementBounds(rect.left, rect.top, rect.right, rect.bottom) else null

        if (isSensitivePkg || isPwd || SensitiveContentDetector.isSensitiveViewId(viewId, "$label $desc")) {
            listener(
                DemonstrationEvent(
                    sessionId = "",
                    timestampMs = System.currentTimeMillis(),
                    eventType = DemonstrationEventType.SCREEN_TRANSITION,
                    packageName = pkg,
                    redactedReason = "Protected/sensitive window or password field automatically excluded"
                )
            )
            return
        }

        val mappedType = when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> DemonstrationEventType.APP_SWITCH
            AccessibilityEvent.TYPE_VIEW_CLICKED -> DemonstrationEventType.CLICK
            AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> DemonstrationEventType.LONG_CLICK
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                if (event.scrollDeltaY < 0) DemonstrationEventType.SCROLL_UP else DemonstrationEventType.SCROLL_DOWN
            }
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> DemonstrationEventType.TEXT_INPUT
            else -> return
        }

        val inputVal = if (mappedType == DemonstrationEventType.TEXT_INPUT) {
            val txt = runCatching { event.text?.joinToString(" ") { it.toString() }.orEmpty() }.getOrDefault("")
            if (SensitiveContentDetector.containsSensitiveData(txt)) "" else txt
        } else ""

        listener(
            DemonstrationEvent(
                sessionId = "",
                timestampMs = System.currentTimeMillis(),
                eventType = mappedType,
                packageName = pkg,
                className = cls,
                viewId = viewId,
                textLabel = label.take(140),
                contentDescription = desc.take(140),
                inputText = inputVal.take(240),
                bounds = bounds
            )
        )
    }

    private fun scheduleAsyncSnapshot(force: Boolean) {
        val now = System.currentTimeMillis()
        val prev = lastSnapshotRequestMs.get()
        if (!force && (now - prev) < SNAPSHOT_THROTTLE_MS) return
        lastSnapshotRequestMs.set(now)

        val scope = ensureScope()
        snapshotJob?.cancel()
        snapshotJob = scope.launch {
            if (!force) delay(120L)
            captureSnapshot()
        }
    }

    fun captureSnapshot(): ScreenSnapshot {
        return try {
            val root = runCatching { rootInActiveWindow }.getOrNull() ?: return _latestSnapshot.value
            val pkg = runCatching { root.packageName?.toString().orEmpty() }.getOrDefault("")
            val cls = runCatching { root.className?.toString().orEmpty() }.getOrDefault("")
            val isSensitivePkg = SensitiveContentDetector.isSensitivePackage(pkg)

            if (isSensitivePkg) {
                val protectedSnap = ScreenSnapshot(
                    timestampMs = System.currentTimeMillis(),
                    activePackage = pkg,
                    activeClassName = cls,
                    elements = emptyList(),
                    isProtectedWindow = true,
                    containsSensitiveFields = true
                )
                _latestSnapshot.value = protectedSnap
                return protectedSnap
            }

            val elements = mutableListOf<ScreenElement>()
            var hasSensitive = false
            traverse(root, elements, maxNodes = 80, depth = 0) { sensitiveFound ->
                if (sensitiveFound) hasSensitive = true
            }
            val snap = ScreenSnapshot(
                timestampMs = System.currentTimeMillis(),
                activePackage = pkg,
                activeClassName = cls,
                elements = elements,
                isProtectedWindow = false,
                containsSensitiveFields = hasSensitive
            )
            _latestSnapshot.value = snap
            snap
        } catch (t: Throwable) {
            recordSanitizedError("captureSnapshot", t)
            _latestSnapshot.value
        }
    }

    private fun traverse(
        node: AccessibilityNodeInfo?,
        out: MutableList<ScreenElement>,
        maxNodes: Int,
        depth: Int,
        onSensitive: (Boolean) -> Unit
    ) {
        if (node == null || out.size >= maxNodes || depth > 18) return
        try {
            val viewId = node.viewIdResourceName.orEmpty()
            val rawText = node.text?.toString().orEmpty()
            val rawDesc = node.contentDescription?.toString().orEmpty()
            val isPwd = node.isPassword || SensitiveContentDetector.isSensitiveViewId(viewId, "$rawText $rawDesc")
            val sensitiveText = SensitiveContentDetector.containsSensitiveData(rawText)

            if (isPwd || sensitiveText) {
                onSensitive(true)
            } else if (rawText.isNotBlank() || rawDesc.isNotBlank() || node.isClickable || node.isEditable) {
                val rect = Rect()
                node.getBoundsInScreen(rect)
                out.add(
                    ScreenElement(
                        viewId = viewId,
                        className = node.className?.toString().orEmpty(),
                        text = rawText.take(160),
                        contentDescription = rawDesc.take(160),
                        packageName = node.packageName?.toString().orEmpty(),
                        clickable = node.isClickable,
                        scrollable = node.isScrollable,
                        editable = node.isEditable,
                        isPassword = false,
                        bounds = ElementBounds(rect.left, rect.top, rect.right, rect.bottom)
                    )
                )
            }

            val count = node.childCount.coerceAtMost(40)
            for (i in 0 until count) {
                if (out.size >= maxNodes) break
                val child = runCatching { node.getChild(i) }.getOrNull()
                traverse(child, out, maxNodes, depth + 1, onSensitive)
            }
        } catch (_: Throwable) {
            // Skip stale/recycled node safely without aborting whole tree traversal
        }
    }

    fun performNavigation(action: String): Boolean = runCatching {
        val code = when (action.lowercase()) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents" -> GLOBAL_ACTION_RECENTS
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
            else -> return false
        }
        performGlobalAction(code)
    }.onFailure { recordSanitizedError("performNavigation", it) }.getOrDefault(false)

    fun tapBySelector(selector: SemanticSelector): Boolean = runCatching {
        val root = rootInActiveWindow ?: return false
        if (SensitiveContentDetector.isSensitivePackage(root.packageName?.toString().orEmpty())) return false

        val node = findNodeBySelector(root, selector) ?: return false
        if (node.isPassword) return false

        var clickable: AccessibilityNodeInfo? = node
        var hops = 0
        while (clickable != null && !clickable.isClickable && hops < 8) {
            clickable = clickable.parent
            hops++
        }
        if (clickable != null && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            true
        } else {
            val r = Rect()
            node.getBoundsInScreen(r)
            if (!r.isEmpty) tapAtCoordinates(r.centerX().toFloat(), r.centerY().toFloat()) else false
        }
    }.onFailure { recordSanitizedError("tapBySelector", it) }.getOrDefault(false)

    fun enterTextBySelector(selector: SemanticSelector, text: String): Boolean = runCatching {
        if (SensitiveContentDetector.containsSensitiveData(text)) return false
        val root = rootInActiveWindow ?: return false
        if (SensitiveContentDetector.isSensitivePackage(root.packageName?.toString().orEmpty())) return false

        val target = (if (!selector.isEmpty) findNodeBySelector(root, selector) else null)
            ?: root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: findFirstEditable(root, 0)
            ?: return false

        if (target.isPassword || SensitiveContentDetector.isSensitiveViewId(
                target.viewIdResourceName.orEmpty(),
                target.contentDescription?.toString().orEmpty()
            )
        ) {
            return false
        }
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }.onFailure { recordSanitizedError("enterTextBySelector", it) }.getOrDefault(false)

    fun scrollScreen(forward: Boolean): Boolean = runCatching {
        val root = rootInActiveWindow ?: return false
        val scrollable = findFirstScrollable(root, 0)
        val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        if (scrollable != null && scrollable.performAction(action)) return true
        val dm = resources.displayMetrics
        val cx = (dm.widthPixels * 0.5f).coerceAtLeast(200f)
        val yStart = if (forward) dm.heightPixels * 0.72f else dm.heightPixels * 0.28f
        val yEnd = if (forward) dm.heightPixels * 0.28f else dm.heightPixels * 0.72f
        swipe(cx, yStart, cx, yEnd, 300L)
    }.onFailure { recordSanitizedError("scrollScreen", it) }.getOrDefault(false)

    fun tapAtCoordinates(x: Float, y: Float): Boolean = runCatching {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 65L)
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }.onFailure { recordSanitizedError("tapAtCoordinates", it) }.getOrDefault(false)

    fun swipe(startX: Float, startY: Float, endX: Float, endY: Float, durationMs: Long = 320L): Boolean = runCatching {
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }.onFailure { recordSanitizedError("swipe", it) }.getOrDefault(false)

    private fun findNodeBySelector(root: AccessibilityNodeInfo, selector: SemanticSelector): AccessibilityNodeInfo? {
        if (selector.viewId.isNotBlank()) {
            runCatching { root.findAccessibilityNodeInfosByViewId(selector.viewId)?.firstOrNull() }.getOrNull()?.let { return it }
        }
        if (selector.text.isNotBlank()) {
            runCatching { root.findAccessibilityNodeInfosByText(selector.text)?.firstOrNull() }.getOrNull()?.let { return it }
        }
        return searchRecursive(root, selector, 0)
    }

    private fun searchRecursive(node: AccessibilityNodeInfo?, selector: SemanticSelector, depth: Int): AccessibilityNodeInfo? {
        if (node == null || depth > 18) return null
        val txt = node.text?.toString().orEmpty()
        val desc = node.contentDescription?.toString().orEmpty()
        val vid = node.viewIdResourceName.orEmpty()
        val match = (selector.viewId.isNotBlank() && vid.equals(selector.viewId, true)) ||
            (selector.text.isNotBlank() && (txt.equals(selector.text, true) || desc.equals(selector.text, true) || txt.contains(selector.text, true) || desc.contains(selector.text, true))) ||
            (selector.contentDescription.isNotBlank() && desc.contains(selector.contentDescription, true))
        if (match) return node
        for (i in 0 until node.childCount.coerceAtMost(40)) {
            searchRecursive(runCatching { node.getChild(i) }.getOrNull(), selector, depth + 1)?.let { return it }
        }
        return null
    }

    private fun findFirstEditable(node: AccessibilityNodeInfo?, depth: Int): AccessibilityNodeInfo? {
        if (node == null || depth > 18) return null
        if (node.isEditable && !node.isPassword) return node
        for (i in 0 until node.childCount.coerceAtMost(40)) {
            findFirstEditable(runCatching { node.getChild(i) }.getOrNull(), depth + 1)?.let { return it }
        }
        return null
    }

    private fun findFirstScrollable(node: AccessibilityNodeInfo?, depth: Int): AccessibilityNodeInfo? {
        if (node == null || depth > 18) return null
        if (node.isScrollable) return node
        for (i in 0 until node.childCount.coerceAtMost(40)) {
            findFirstScrollable(runCatching { node.getChild(i) }.getOrNull(), depth + 1)?.let { return it }
        }
        return null
    }

    private fun ensureScope(): CoroutineScope {
        val existing = serviceScope
        if (existing != null && existing.isActive) return existing
        val created = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        serviceScope = created
        return created
    }

    private fun markDisconnected(source: String) {
        snapshotJob?.cancel()
        snapshotJob = null
        serviceScope?.cancel()
        serviceScope = null
        instanceRef = null
        _isConnected.value = false
        _diagnostics.value = _diagnostics.value.copy(
            isConnected = false,
            lastDisconnectedAtMs = System.currentTimeMillis()
        )
    }

    private fun recordSanitizedError(stage: String, throwable: Throwable) {
        val safeMsg = SensitiveContentDetector.redactSensitiveText(
            "${stage}: ${throwable::class.java.simpleName} (${throwable.message?.take(100).orEmpty()})"
        )
        _diagnostics.value = _diagnostics.value.copy(
            lastError = safeMsg,
            lastErrorAtMs = System.currentTimeMillis(),
            errorCount = _diagnostics.value.errorCount + 1
        )
    }

    private fun eventTypeName(type: Int): String = when (type) {
        AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> "WINDOW_STATE_CHANGED"
        AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> "WINDOW_CONTENT_CHANGED"
        AccessibilityEvent.TYPE_VIEW_CLICKED -> "VIEW_CLICKED"
        AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> "VIEW_LONG_CLICKED"
        AccessibilityEvent.TYPE_VIEW_SCROLLED -> "VIEW_SCROLLED"
        AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> "VIEW_TEXT_CHANGED"
        else -> "EVENT_$type"
    }

    companion object {
        private const val SNAPSHOT_THROTTLE_MS = 350L

        private var instanceRef: WeakReference<JarvisAccessibilityService>? = null
        fun current(): JarvisAccessibilityService? = instanceRef?.get()

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _latestSnapshot = MutableStateFlow(ScreenSnapshot())
        val latestSnapshot: StateFlow<ScreenSnapshot> = _latestSnapshot.asStateFlow()

        private val _diagnostics = MutableStateFlow(AccessibilityDiagnosticTelemetry())
        val diagnostics: StateFlow<AccessibilityDiagnosticTelemetry> = _diagnostics.asStateFlow()

        @Volatile
        var watchEventListener: ((DemonstrationEvent) -> Unit)? = null

        /** Test-friendly helper to reset static telemetry between unit tests */
        internal fun resetDiagnosticsForTest() {
            instanceRef = null
            _isConnected.value = false
            _latestSnapshot.value = ScreenSnapshot()
            _diagnostics.value = AccessibilityDiagnosticTelemetry()
            watchEventListener = null
        }
    }
}
