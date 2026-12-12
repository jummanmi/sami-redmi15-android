package com.sami.assistant.automation

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class NotificationDigestItem(
    val packageName: String,
    val title: String,
    val text: String,
    val postedAtMillis: Long
)

class SamiNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        _isConnected.value = true
        refreshActive()
    }

    override fun onListenerDisconnected() {
        _isConnected.value = false
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) { refreshActive() }
    override fun onNotificationRemoved(sbn: StatusBarNotification?) { refreshActive() }

    private fun refreshActive() {
        val list = runCatching { activeNotifications }.getOrNull().orEmpty()
            .filter { it.packageName != packageName }
            .take(20)
            .map { sbn ->
                val extras = sbn.notification.extras
                NotificationDigestItem(
                    packageName = sbn.packageName,
                    title = extras.getCharSequence("android.title")?.toString().orEmpty(),
                    text = extras.getCharSequence("android.text")?.toString().orEmpty(),
                    postedAtMillis = sbn.postTime
                )
            }
        _recentNotifications.value = list
    }

    companion object {
        private val _isConnected = MutableStateFlow(false)
        val isConnected = _isConnected.asStateFlow()

        private val _recentNotifications = MutableStateFlow<List<NotificationDigestItem>>(emptyList())
        val recentNotifications = _recentNotifications.asStateFlow()
    }
}
