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

/** Tracks ringing alarm / finished timer notifications from supported clock apps (currently Samsung Clock). */
object ClockAlertRepository {
    private val tracked = LinkedHashMap<String, ClockAlert>()
    private val _alerts = MutableStateFlow<List<ClockAlert>>(emptyList())
    val alerts: StateFlow<List<ClockAlert>> = _alerts.asStateFlow()

    fun isCandidate(sbn: StatusBarNotification): Boolean =
        SamsungClock.isAlert(sbn) || synchronized(this) { tracked.containsKey(sbn.key) }

    @Synchronized
    fun onPosted(sbn: StatusBarNotification) {
        if (!SamsungClock.isAlert(sbn)) {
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
                ?.toString()?.takeIf { it.isNotBlank() },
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
