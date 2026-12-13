package com.sameerasw.essentials.utils.notification

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.service.notification.StatusBarNotification

/**
 * Counts how often an app alerted about its live update, such as Transit for "Get off at the next stop" or Maps for
 * a turn. Apps mark the updates that shouldn't alert with FLAG_ONLY_ALERT_ONCE, or post them to a quieter channel.
 */
object LiveUpdateAlerts {
    private const val COOLDOWN_MS = 10_000L

    private class State(var count: Int, var text: String, var at: Long)

    private val states = HashMap<String, State>()

    // Android doesn't give the channel of one that's hidden from the shade, so this remembers it from before.
    private val channels = HashMap<String, NotificationChannel>()

    @Synchronized
    fun count(key: String): Int = states[key]?.count ?: 0

    @Synchronized
    fun onPosted(sbn: StatusBarNotification, channel: NotificationChannel?, isBlocked: Boolean) {
        if (!sbn.isOngoing) return
        val n = sbn.notification
        val channelKey = "${sbn.packageName}/${n.channelId}"
        if (channel != null) channels[channelKey] = channel
        val text = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_SUB_TEXT)
            .joinToString("\n") { n.extras.getCharSequence(it)?.toString().orEmpty() }
        val state = states[sbn.key]
        // The first one is new anyway.
        if (state == null) {
            states[sbn.key] = State(0, text, 0L)
            return
        }
        val now = System.currentTimeMillis()
        // Apps that never set the flag would alert again for the same thing, or for every number that changes.
        if (!isBlocked && alerts(n, channel ?: channels[channelKey]) && text != state.text && now - state.at >= COOLDOWN_MS) {
            state.count++
            state.at = now
        }
        state.text = text
    }

    @Synchronized
    fun onRemoved(key: String) {
        states.remove(key)
    }

    private fun alerts(n: Notification, channel: NotificationChannel?): Boolean {
        if (n.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0) return false
        // setSilent() does this.
        if (n.group != null && n.flags and Notification.FLAG_GROUP_SUMMARY == 0 &&
            n.groupAlertBehavior == Notification.GROUP_ALERT_SUMMARY
        ) return false
        val importance = channel?.importance ?: return false
        // It pops up, or makes itself heard.
        return importance >= NotificationManager.IMPORTANCE_HIGH ||
            (importance == NotificationManager.IMPORTANCE_DEFAULT && (channel.sound != null || channel.shouldVibrate()))
    }
}
