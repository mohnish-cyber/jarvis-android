package com.jarvis.assistant.device

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.jarvis.core.domain.security.SensitiveContentDetector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SafeNotificationSummary(
    val key: String,
    val packageName: String,
    val title: String,
    val text: String,
    val postedAtMs: Long
)

/**
 * Strictly opt-in NotificationListenerService (active only after explicit user grant
 * in Android Notification Access Settings). Automatically redacts OTPs/sensitive notifications.
 */
class JarvisNotificationListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        _isConnected.value = true
        refreshActive()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        _isConnected.value = false
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        refreshActive()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        refreshActive()
    }

    private fun refreshActive() {
        val list = runCatching { activeNotifications?.toList().orEmpty() }.getOrDefault(emptyList())
        val safeList = list.mapNotNull { sbn ->
            val extras = sbn.notification.extras
            val title = extras.getCharSequence("android.title")?.toString().orEmpty()
            val body = extras.getCharSequence("android.text")?.toString().orEmpty()
            if (title.isBlank() && body.isBlank()) return@mapNotNull null

            val sensitive = SensitiveContentDetector.isSensitivePackage(sbn.packageName) ||
                SensitiveContentDetector.containsSensitiveData("$title $body")

            SafeNotificationSummary(
                key = sbn.key,
                packageName = sbn.packageName,
                title = if (sensitive) "[Protected Notification]" else title,
                text = if (sensitive) "Hidden to protect OTPs or sensitive credentials." else body,
                postedAtMs = sbn.postTime
            )
        }.take(25)
        _notifications.value = safeList
    }

    companion object {
        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _notifications = MutableStateFlow<List<SafeNotificationSummary>>(emptyList())
        val notifications: StateFlow<List<SafeNotificationSummary>> = _notifications.asStateFlow()
    }
}
