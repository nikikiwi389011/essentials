package com.sameerasw.essentials.utils.clock

import android.app.Notification
import android.os.Build
import android.os.Bundle
import android.widget.RemoteViews
import android.service.notification.StatusBarNotification

/**
 * Recognises the notifications Samsung Clock (One UI) posts for timers, stopwatches,
 * and ringing alarms / finished timers.
 *
 * Samsung Clock does not always use the standard chronometer extras: depending on the
 * One UI version the running time lives in a custom RemoteViews Chronometer, and the
 * timer notification can carry a progress bar. These helpers let the generic parsers
 * accept those shapes for this one package without loosening the rules for other apps.
 */
object SamsungClock {
    const val PACKAGE = "com.sec.android.app.clockpackage"

    /**
     * One UI "ongoing activity" (Now Bar) extra. On One UI 9 the timer/stopwatch notification has no
     * standard chronometer and no contentView; the live counter exists only in this RemoteViews.
     */
    const val EXTRA_CHRONOMETER_REMOTE_VIEW = "android.ongoingActivityNoti.chronometerRemoteView"

    @Suppress("DEPRECATION")
    fun chronometerRemoteView(extras: Bundle): RemoteViews? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            extras.getParcelable(EXTRA_CHRONOMETER_REMOTE_VIEW, RemoteViews::class.java)
        } else {
            extras.getParcelable(EXTRA_CHRONOMETER_REMOTE_VIEW)
        }
    } catch (_: Exception) {
        null
    }

    fun isPackage(sbn: StatusBarNotification): Boolean = sbn.packageName == PACKAGE

    /**
     * A ringing alarm or a finished ("time's up") timer. Both use the same channel. One UI 9 gives them
     * no full-screen intent and no buttons.
     */
    fun isAlert(sbn: StatusBarNotification): Boolean {
        if (!isPackage(sbn)) return false
        val n = sbn.notification ?: return false
        return n.category == Notification.CATEGORY_ALARM &&
            (n.fullScreenIntent != null || n.channelId.orEmpty().contains("firing", ignoreCase = true))
    }

    /**
     * A running or paused timer / stopwatch. Alarm-category notifications (ringing alarms,
     * "upcoming alarm" reminders) are excluded; the chronometer parser still drops anything
     * it can't read a time from.
     */
    fun isChronometerCandidate(sbn: StatusBarNotification): Boolean {
        if (!isPackage(sbn) || !sbn.isOngoing) return false
        val n = sbn.notification ?: return false
        if (n.category == Notification.CATEGORY_ALARM) return false
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return false
        return true
    }

    fun isStopwatch(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification
        if (n?.category == Notification.CATEGORY_STOPWATCH) return true
        return listOfNotNull(n?.channelId, sbn.tag, n?.group).any { it.contains("stopwatch", ignoreCase = true) }
    }

    fun isTimerOrStopwatch(sbn: StatusBarNotification): Boolean {
        if (isStopwatch(sbn)) return true
        val n = sbn.notification
        return listOfNotNull(n?.channelId, sbn.tag, n?.group).any { it.contains("timer", ignoreCase = true) }
    }

    /** Best-effort guess at whether an alert is a finished timer rather than an alarm. */
    fun isTimerAlert(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification
        // Its channel is named after both, but only alarms are in a group.
        if (isPackage(sbn) && n?.channelId.orEmpty().contains("firing", ignoreCase = true)) {
            return !n?.group.orEmpty().contains("alarm", ignoreCase = true)
        }
        return listOfNotNull(n?.channelId, sbn.tag, n?.group).any { it.contains("timer", ignoreCase = true) }
    }
}
