package com.sameerasw.essentials.utils.notification

import android.app.Notification
import android.content.Context
import android.graphics.drawable.Icon
import android.icu.text.DecimalFormat
import android.icu.text.NumberFormat
import android.os.Build
import android.os.Bundle
import android.service.notification.StatusBarNotification
import android.text.format.DateFormat
import android.util.Log
import com.sameerasw.essentials.utils.clock.SamsungClock
import java.time.ZoneId
import java.util.Date
import java.util.Locale

/** A running or paused clock shown alongside a live update's progress bar (e.g. a workout or an ETA countdown). */
data class LiveTimer(
    val countDown: Boolean,
    // Epoch millis: the target when counting down, the start when counting up.
    val base: Long,
    val running: Boolean,
    val frozenMillis: Long = 0L,
) {
    fun displayMillis(now: Long = System.currentTimeMillis()): Long = when {
        !running -> frozenMillis
        countDown -> (base - now).coerceAtLeast(0L)
        else -> (now - base).coerceAtLeast(0L)
    }

    fun format(now: Long = System.currentTimeMillis()): String {
        val total = displayMillis(now) / 1000L
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.getDefault(), "%d:%02d:%02d", h, m, s)
        else String.format(Locale.getDefault(), "%d:%02d", m, s)
    }
}

/** One part of an Android 16 segmented progress bar. [start] and [end] are fractions of the whole bar. */
data class ProgressSegment(val start: Float, val end: Float, val color: Int?)

/** A milestone point on a segmented progress bar, as a fraction of the whole bar. */
data class ProgressPoint(val position: Float, val color: Int?)

/** What Android's ProgressStyle (segments, points, tracker icon) adds on top of a plain progress bar. */
class SegmentedProgress(
    val progress: Int,
    val max: Int,
    val indeterminate: Boolean,
    val segments: List<ProgressSegment>,
    val points: List<ProgressPoint>,
    val trackerIcon: Icon?,
)

/** A number value from Android's MetricStyle (score, distance, price...), already formatted. */
data class LiveMetric(val label: String?, val value: String)

object LiveUpdateDetails {
    private const val TAG = "LiveUpdateDetails"
    private const val PROGRESS_STYLE = "android.app.Notification\$ProgressStyle"
    private const val METRIC_STYLE = "android.app.Notification\$MetricStyle"

    private fun template(n: Notification): String? = n.extras?.getString(Notification.EXTRA_TEMPLATE)

    fun isProgressStyle(n: Notification): Boolean = template(n) == PROGRESS_STYLE

    fun isMetricStyle(n: Notification): Boolean = template(n) == METRIC_STYLE

    private fun style(context: Context, n: Notification): Notification.Style? = try {
        Notification.Builder.recoverBuilder(context, n).style
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't read notification style", e)
        null
    }

    /** Android 16's segmented progress, read through the platform's own ProgressStyle. */
    fun segmentedProgress(context: Context, n: Notification): SegmentedProgress? {
        if (Build.VERSION.SDK_INT < 36 || !isProgressStyle(n)) return null
        val style = style(context, n) as? Notification.ProgressStyle ?: return null
        val max = style.progressMax.coerceAtLeast(0)
        val total = max.toFloat().takeIf { it > 0f }
        var at = 0
        val segments = style.progressSegments.mapNotNull { seg ->
            val start = at
            at += seg.length
            total?.let { ProgressSegment(start / it, (at / it).coerceAtMost(1f), seg.color.takeIf { c -> c != 0 }) }
        }
        val points = style.progressPoints.mapNotNull { p ->
            total?.let { ProgressPoint((p.position / it).coerceIn(0f, 1f), p.color.takeIf { c -> c != 0 }) }
        }
        return SegmentedProgress(style.progress, max, style.isProgressIndeterminate, segments, points, style.progressTrackerIcon)
    }

    /**
     * The notification's critical number value (MetricStyle), when it isn't a time. Times are clocks and
     * go to the Timer item or [LiveTimer].
     */
    fun metric(context: Context, n: Notification): LiveMetric? {
        if (Build.VERSION.SDK_INT < 37 || !isMetricStyle(n)) return null
        val style = style(context, n) as? Notification.MetricStyle ?: return null
        val metric = (listOfNotNull(style.criticalMetric) + style.metrics)
            .firstOrNull { it.value !is Notification.Metric.TimeDifference } ?: return null
        val value = format(context, metric.value) ?: return null
        return LiveMetric(metric.label?.toString()?.trim()?.takeIf { it.isNotEmpty() }, value)
    }

    private fun format(context: Context, value: Notification.Metric.MetricValue): String? {
        fun withUnit(number: String, unit: CharSequence?) =
            unit?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { "$number $it" } ?: number
        return when (value) {
            is Notification.Metric.FixedInt -> withUnit(NumberFormat.getIntegerInstance().format(value.value.toLong()), value.unit)
            is Notification.Metric.FixedFloat -> {
                val fmt = NumberFormat.getNumberInstance() as? DecimalFormat ?: NumberFormat.getNumberInstance()
                fmt.minimumFractionDigits = value.minFractionDigits
                fmt.maximumFractionDigits = value.maxFractionDigits.coerceAtLeast(value.minFractionDigits)
                withUnit(fmt.format(value.value.toDouble()), value.unit)
            }
            is Notification.Metric.FixedText -> withUnit(value.value.toString(), value.unit)
            is Notification.Metric.FixedTime -> {
                val date = Date.from(value.value.atDate(java.time.LocalDate.now()).atZone(ZoneId.systemDefault()).toInstant())
                DateFormat.getTimeFormat(context).format(date)
            }
            is Notification.Metric.FixedDate -> {
                val date = Date.from(value.value.atStartOfDay(ZoneId.systemDefault()).toInstant())
                DateFormat.getMediumDateFormat(context).format(date)
            }
            else -> null
        }?.trim()?.takeIf { it.isNotEmpty() }
    }

    /**
     * The countdown Android's status chip shows for a live update that sets no short text but has a
     * future `when` ("5 min"), or null.
     */
    fun whenCountdown(whenMillis: Long, showWhen: Boolean, now: Long = System.currentTimeMillis()): String? {
        if (!showWhen || whenMillis <= now + 30_000L) return null
        val minutes = (whenMillis - now + 59_999L) / 60_000L
        return if (minutes >= 60) "${minutes / 60}h ${minutes % 60}m" else "$minutes min"
    }
}

/**
 * Samsung One UI "ongoing activity" notifications: what apps put in the Now Bar and the status bar
 * chip through `android.ongoingActivityNoti.*` extras, instead of Android's live update flag.
 */
object NowBar {
    private const val PREFIX = "android.ongoingActivityNoti."
    private const val PRIMARY = PREFIX + "primaryInfo"
    private const val SECONDARY = PREFIX + "secondaryInfo"
    private const val NOWBAR_PRIMARY = PREFIX + "nowbarPrimaryInfo"
    private const val NOWBAR_SECONDARY = PREFIX + "nowbarSecondaryInfo"
    private const val CHIP_TEXT = PREFIX + "chipExpandedText"
    private const val CHIP_ICON = PREFIX + "chipIcon"
    private const val FIRST_ICON = PREFIX + "firstIcon"
    private const val NOWBAR_ICON = PREFIX + "nowbarIcon"
    private const val PROGRESS = PREFIX + "progress"
    private const val PROGRESS_MAX = PREFIX + "progressMax"
    private const val SYSTEM_UI = "com.android.systemui"

    fun has(extras: Bundle?): Boolean = try {
        extras?.keySet()?.any { it.startsWith(PREFIX) } == true
    } catch (_: Exception) {
        false
    }

    /**
     * A Now Bar notification Island should show as a live update. System UI's own (media) and Samsung
     * Clock's (shown by the Timer and Alarm items) are left to their items.
     */
    fun matches(sbn: StatusBarNotification): Boolean {
        if (sbn.packageName == SYSTEM_UI || SamsungClock.isPackage(sbn)) return false
        val n = sbn.notification ?: return false
        // Some Now Bar apps (e.g. Interpreter) post a foreground-service notification that isn't flagged ongoing.
        val persistent = sbn.isOngoing || n.flags and (Notification.FLAG_FOREGROUND_SERVICE or Notification.FLAG_NO_CLEAR) != 0
        if (!persistent) return false
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return false
        if (n.extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true) return false
        return has(n.extras)
    }

    private fun text(extras: Bundle, key: String): String? =
        try { extras.getCharSequence(key)?.toString()?.trim()?.takeIf { it.isNotEmpty() } } catch (_: Exception) { null }

    private fun int(extras: Bundle, key: String): Int? =
        try { (extras.get(key) as? Number)?.toInt() } catch (_: Exception) { null }

    fun primary(extras: Bundle): String? = text(extras, NOWBAR_PRIMARY) ?: text(extras, PRIMARY)

    fun secondary(extras: Bundle): String? = text(extras, NOWBAR_SECONDARY) ?: text(extras, SECONDARY)

    fun chipText(extras: Bundle): String? = text(extras, CHIP_TEXT)

    /** The Now Bar's own progress, as (current, max), when the app sets it there instead of the standard extras. */
    fun progress(extras: Bundle): Pair<Int, Int>? {
        val max = int(extras, PROGRESS_MAX)?.takeIf { it > 0 } ?: return null
        return (int(extras, PROGRESS) ?: 0).coerceIn(0, max) to max
    }

    @Suppress("DEPRECATION")
    fun chipIcon(extras: Bundle): Icon? = icon(extras, CHIP_ICON) ?: icon(extras, NOWBAR_ICON) ?: icon(extras, FIRST_ICON)

    @Suppress("DEPRECATION")
    private fun icon(extras: Bundle, key: String): Icon? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) extras.getParcelable(key, Icon::class.java)
        else extras.getParcelable(key)
    } catch (_: Exception) {
        null
    }
}
