package com.sameerasw.essentials.utils.clock

import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import android.util.Log

/**
 * Stops or snoozes a ringing alarm or timer with Android's own requests to the clock app. Samsung's alert has no
 * buttons in its notification, and this works the same for its full screen (locked) and its popup (unlocked).
 * Only use these while it rings: otherwise the clock app opens its list to ask which one is meant.
 */
object ClockAlertDismisser {
    private const val TAG = "ClockAlertDismisser"

    fun stop(context: Context, alert: ClockAlert) =
        send(context, alert, if (alert.isTimer) AlarmClock.ACTION_DISMISS_TIMER else AlarmClock.ACTION_DISMISS_ALARM)

    fun snooze(context: Context, alert: ClockAlert) = send(context, alert, AlarmClock.ACTION_SNOOZE_ALARM)

    private fun send(context: Context, alert: ClockAlert, action: String) {
        val intent = Intent(action).setPackage(alert.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        runCatching { context.startActivity(intent) }.onFailure { Log.w(TAG, "${alert.packageName} didn't take $action", it) }
    }
}
