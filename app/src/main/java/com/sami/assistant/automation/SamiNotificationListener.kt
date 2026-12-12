package com.sami.assistant.automation

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class NotificationDigestItem(
    val packageName: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val postedAtMillis: Long
)

class SamiNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        _isConnected.value = true
        refreshActive()
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
        _isConnected.value = false
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        _isConnected.value = false
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) { refreshActive() }
    override fun onNotificationRemoved(sbn: StatusBarNotification?) { refreshActive() }

    private fun resolveAppLabel(pkg: String): String = runCatching {
        val pm = applicationContext.packageManager
        val info = pm.getApplicationInfo(pkg, 0)
        pm.getApplicationLabel(info).toString().ifBlank { pkg.substringAfterLast('.') }
    }.getOrElse { pkg.substringAfterLast('.') }

    fun refreshActive(): List<NotificationDigestItem> {
        val pmList = runCatching { activeNotifications }.getOrNull().orEmpty()
        val seen = HashSet<String>()
        val list = pmList
            .filter { it.packageName != packageName }
            .sortedByDescending { it.postTime }
            .mapNotNull { sbn ->
                val notif = sbn.notification ?: return@mapNotNull null
                val extras = notif.extras
                val isGroupSummary = (notif.flags and Notification.FLAG_GROUP_SUMMARY) != 0
                val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
                val bigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
                val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
                val subText = extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()
                val lines = extras?.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                    ?.mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotBlank() } }
                    ?.takeLast(3)
                    ?.joinToString(" | ")
                    .orEmpty()

                val body = bigText
                    .ifBlank { lines }
                    .ifBlank { text }
                    .ifBlank { subText }

                if (title.isBlank() && body.isBlank()) return@mapNotNull null
                if (isGroupSummary && body.isBlank()) return@mapNotNull null

                val dedupKey = "${sbn.packageName}|$title|$body"
                if (!seen.add(dedupKey)) return@mapNotNull null

                NotificationDigestItem(
                    packageName = sbn.packageName,
                    appLabel = resolveAppLabel(sbn.packageName),
                    title = title,
                    text = body,
                    postedAtMillis = sbn.postTime
                )
            }
            .take(25)
        _recentNotifications.value = list
        return list
    }

    companion object {
        @Volatile
        private var instance: SamiNotificationListener? = null

        private val _isConnected = MutableStateFlow(false)
        val isConnected = _isConnected.asStateFlow()

        private val _recentNotifications = MutableStateFlow<List<NotificationDigestItem>>(emptyList())
        val recentNotifications = _recentNotifications.asStateFlow()

        fun readLatestNotifications(): List<NotificationDigestItem> {
            return instance?.refreshActive() ?: _recentNotifications.value
        }

        fun clearAllNotifications(): Boolean {
            val svc = instance ?: return false
            return runCatching {
                svc.cancelAllNotifications()
                _recentNotifications.value = emptyList()
                true
            }.getOrDefault(false)
        }
    }
}
