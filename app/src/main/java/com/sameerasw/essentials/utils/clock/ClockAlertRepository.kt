package com.sameerasw.essentials.utils.clock

import android.app.Notification
import android.app.PendingIntent
import android.service.notification.StatusBarNotification
import com.sameerasw.essentials.utils.chronometer.ChronometerAction
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A ringing alarm or finished timer posted by a clock app. */
data class ClockAlert(
    val key: String,
    val packageName: String,
    val title: String?,
    val text: String?,
    val isTimer: Boolean,
    val actions: List<ChronometerAction>,
    val contentIntent: PendingIntent?,
    val fullScreenIntent: PendingIntent?,
    val postedAt: Long,
)

/** Tracks ringing alarm / finished timer notifications from supported clock apps . */
object ClockAlertRepository {
    private val tracked = LinkedHashMap<String, ClockAlert>()
    private val _alerts = MutableStateFlow<List<ClockAlert>>(emptyList())
    val alerts: StateFlow<List<ClockAlert>> = _alerts.asStateFlow()

    /** Clock apps post these with the alarm category and a full-screen alert, and keep them until it's stopped. */
    fun isAlert(sbn: StatusBarNotification): Boolean {
        if (SamsungClock.isPackage(sbn)) return SamsungClock.isAlert(sbn)
        val n = sbn.notification ?: return false
        return sbn.isOngoing && n.category == Notification.CATEGORY_ALARM && n.fullScreenIntent != null
    }

    fun isCandidate(sbn: StatusBarNotification): Boolean =
        isAlert(sbn) || synchronized(this) { tracked.containsKey(sbn.key) }

    @Synchronized
    fun onPosted(sbn: StatusBarNotification) {
        if (!isAlert(sbn)) {
            remove(sbn.key)
            return
        }
        val n = sbn.notification
        val extras = n.extras
        tracked[sbn.key] = ClockAlert(
            key = sbn.key,
            packageName = sbn.packageName,
            title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.takeIf { it.isNotBlank() },
            text = (extras.getCharSequence(Notification.EXTRA_TEXT) ?: extras.getCharSequence(Notification.EXTRA_SUB_TEXT))
                ?.toString()?.takeIf { it.isNotBlank() }
                // "Alarm set for 12:17 PM. Select to cancel."
                ?.takeIf { !SamsungClock.isPackage(sbn) },
            isTimer = SamsungClock.isTimerAlert(sbn),
            actions = n.actions.orEmpty().mapNotNull { a ->
                val title = a.title?.toString()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                a.actionIntent?.let { ChronometerAction(title, it) }
            },
            contentIntent = n.contentIntent,
            fullScreenIntent = n.fullScreenIntent,
            postedAt = sbn.postTime,
        )
        publish()
    }

    @Synchronized
    fun onRemoved(key: String) = remove(key)

    @Synchronized
    fun clear() {
        if (tracked.isEmpty()) return
        tracked.clear()
        publish()
    }

    private fun remove(key: String) {
        if (tracked.remove(key) != null) publish()
    }

    private fun publish() {
        _alerts.value = tracked.values.toList()
    }
}
