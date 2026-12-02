package com.jarvis.assistant.automation

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.jarvis.core.domain.model.*
import com.jarvis.core.domain.security.SensitiveContentDetector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference

/**
 * Official Android AccessibilityService powering:
 * - Semantic Screen Understanding (Accessibility Node Tree inspection)
 * - Safe Semantic Device Control (tap, scroll, swipe, back/home/recents, non-sensitive text entry)
 * - Visible Learn-by-Watching Stage A demonstration capture (only when user explicitly enables Watch Mode)
 *
 * Strictly excludes passwords, OTPs, secure input fields, and protected/banking windows.
 */
class JarvisAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instanceRef = WeakReference(this)
        _isConnected.value = true
        captureSnapshot()
    }

    override fun onDestroy() {
        super.onDestroy()
        instanceRef = null
        _isConnected.value = false
    }

    override fun onInterrupt() = Unit

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString().orEmpty()
        val cls = event.className?.toString().orEmpty()

        // Never inspect or record inside JARVIS's own watch controls unless needed, or sensitive packages
        val isSensitivePkg = SensitiveContentDetector.isSensitivePackage(pkg)

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) {
            captureSnapshot()
        }

        // Only emit demonstration events when visible Watch Mode listener is explicitly registered
        val listener = watchEventListener ?: return
        if (pkg == applicationContext.packageName) return

        val source = event.source
        val viewId = source?.viewIdResourceName.orEmpty()
        val label = source?.text?.toString().orEmpty()
            .ifBlank { event.text?.joinToString(" ") { it.toString() }.orEmpty() }
        val desc = source?.contentDescription?.toString().orEmpty()
        val isPwd = source?.isPassword == true || event.isPassword

        val rect = Rect()
        source?.getBoundsInScreen(rect)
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
            val txt = event.text?.joinToString(" ") { it.toString() }.orEmpty()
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

    fun captureSnapshot(): ScreenSnapshot {
        val root = rootInActiveWindow ?: return _latestSnapshot.value
        val pkg = root.packageName?.toString().orEmpty()
        val cls = root.className?.toString().orEmpty()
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
        traverse(root, elements, maxNodes = 90) { sensitiveFound ->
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
        return snap
    }

    private fun traverse(
        node: AccessibilityNodeInfo?,
        out: MutableList<ScreenElement>,
        maxNodes: Int,
        onSensitive: (Boolean) -> Unit
    ) {
        if (node == null || out.size >= maxNodes) return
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

        for (i in 0 until node.childCount) {
            if (out.size >= maxNodes) break
            traverse(node.getChild(i), out, maxNodes, onSensitive)
        }
    }

    fun performNavigation(action: String): Boolean {
        val code = when (action.lowercase()) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents" -> GLOBAL_ACTION_RECENTS
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
            else -> return false
        }
        return performGlobalAction(code)
    }

    fun tapBySelector(selector: SemanticSelector): Boolean {
        val root = rootInActiveWindow ?: return false
        if (SensitiveContentDetector.isSensitivePackage(root.packageName?.toString().orEmpty())) return false

        val node = findNodeBySelector(root, selector) ?: return false
        if (node.isPassword) return false

        var clickable: AccessibilityNodeInfo? = node
        while (clickable != null && !clickable.isClickable) {
            clickable = clickable.parent
        }
        return if (clickable != null && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            true
        } else {
            val r = Rect()
            node.getBoundsInScreen(r)
            if (!r.isEmpty) tapAtCoordinates(r.centerX().toFloat(), r.centerY().toFloat()) else false
        }
    }

    fun enterTextBySelector(selector: SemanticSelector, text: String): Boolean {
        if (SensitiveContentDetector.containsSensitiveData(text)) return false
        val root = rootInActiveWindow ?: return false
        if (SensitiveContentDetector.isSensitivePackage(root.packageName?.toString().orEmpty())) return false

        val target = (if (!selector.isEmpty) findNodeBySelector(root, selector) else null)
            ?: root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: findFirstEditable(root)
            ?: return false

        if (target.isPassword || SensitiveContentDetector.isSensitiveViewId(target.viewIdResourceName.orEmpty(), target.contentDescription?.toString().orEmpty())) {
            return false
        }
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun scrollScreen(forward: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val scrollable = findFirstScrollable(root)
        val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        if (scrollable != null && scrollable.performAction(action)) return true
        // Fallback swipe gesture
        return if (forward) swipe(540f, 1500f, 540f, 550f, 320L) else swipe(540f, 550f, 540f, 1500f, 320L)
    }

    fun tapAtCoordinates(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 65L)
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    fun swipe(startX: Float, startY: Float, endX: Float, endY: Float, durationMs: Long = 320L): Boolean {
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun findNodeBySelector(root: AccessibilityNodeInfo, selector: SemanticSelector): AccessibilityNodeInfo? {
        if (selector.viewId.isNotBlank()) {
            root.findAccessibilityNodeInfosByViewId(selector.viewId)?.firstOrNull()?.let { return it }
        }
        if (selector.text.isNotBlank()) {
            root.findAccessibilityNodeInfosByText(selector.text)?.firstOrNull()?.let { return it }
        }
        return searchRecursive(root, selector)
    }

    private fun searchRecursive(node: AccessibilityNodeInfo?, selector: SemanticSelector): AccessibilityNodeInfo? {
        if (node == null) return null
        val txt = node.text?.toString().orEmpty()
        val desc = node.contentDescription?.toString().orEmpty()
        val vid = node.viewIdResourceName.orEmpty()
        val match = (selector.viewId.isNotBlank() && vid.equals(selector.viewId, true)) ||
            (selector.text.isNotBlank() && (txt.contains(selector.text, true) || desc.contains(selector.text, true))) ||
            (selector.contentDescription.isNotBlank() && desc.contains(selector.contentDescription, true))
        if (match) return node
        for (i in 0 until node.childCount) {
            searchRecursive(node.getChild(i), selector)?.let { return it }
        }
        return null
    }

    private fun findFirstEditable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable && !node.isPassword) return node
        for (i in 0 until node.childCount) {
            findFirstEditable(node.getChild(i))?.let { return it }
        }
        return null
    }

    private fun findFirstScrollable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isScrollable) return node
        for (i in 0 until node.childCount) {
            findFirstScrollable(node.getChild(i))?.let { return it }
        }
        return null
    }

    companion object {
        private var instanceRef: WeakReference<JarvisAccessibilityService>? = null
        fun current(): JarvisAccessibilityService? = instanceRef?.get()

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _latestSnapshot = MutableStateFlow(ScreenSnapshot())
        val latestSnapshot: StateFlow<ScreenSnapshot> = _latestSnapshot.asStateFlow()

        @Volatile
        var watchEventListener: ((DemonstrationEvent) -> Unit)? = null
    }
}
