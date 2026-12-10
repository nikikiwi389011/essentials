package com.sameerasw.essentials.utils.notification

import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.util.Log
import com.sameerasw.essentials.services.NotificationListener
import java.util.concurrent.ConcurrentHashMap
import android.service.notification.StatusBarNotification
import androidx.annotation.StringRes
import com.sameerasw.essentials.R
import com.sameerasw.essentials.data.repository.SettingsRepository

/**
 * Apps whose ongoing notification behaves like a live update but doesn't use the live update API
 * (no requestPromotedOngoing, no progress bar, no chronometer). Island shows these channels in the
 * Live Updates item as text-only live updates.
 *
 * Matching is by package + channel so the app's other ongoing notifications aren't picked up.
 */
object OngoingLiveUpdateApps {
    /** A compatible app, listed under Island > Island apps. */
    class App(
        val packageName: String,
        val channels: Set<String>,
        @StringRes val descriptionRes: Int,
        // Resource name of a view in the app's custom notification layout to show before the text line.
        val badgeViewName: String? = null,
    )

    val all: List<App> = listOf(
        // Transit: the "GO" trip guidance notification ("Go in 3 minutes"), drawn with a custom view.
        // Its big layout draws the route-line badge ("12" on the line colour, or a line icon) in `floatingServiceName`.
        App("com.thetransitapp.droid", setOf("go_mode"), R.string.island_compat_app_transit_desc, badgeViewName = "floatingServiceName"),
    )

    private val byPackage = all.associateBy { it.packageName }

    fun matches(sbn: StatusBarNotification, settings: SettingsRepository): Boolean {
        if (!sbn.isOngoing) return false
        val app = byPackage[sbn.packageName] ?: return false
        val n = sbn.notification ?: return false
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return false
        return n.channelId in app.channels && settings.isIslandCompatAppEnabled(app.packageName)
    }

    private const val TAG = "OngoingLiveUpdateApps"
    private val badges = ConcurrentHashMap<String, Bitmap>()

    fun badge(key: String): Bitmap? = badges[key]

    fun onRemoved(key: String) {
        badges.remove(key)
    }

    /** Renders the app's badge view from its custom layout. Inflating RemoteViews needs the main thread. */
    fun onPosted(context: Context, sbn: StatusBarNotification, settings: SettingsRepository) {
        if (!matches(sbn, settings)) return
        val viewName = byPackage[sbn.packageName]?.badgeViewName ?: return
        val remote = sbn.notification.bigContentView ?: sbn.notification.contentView ?: return
        val render = {
            val bitmap = runCatching { renderView(context, remote, viewName) }
                .onFailure { Log.w(TAG, "Couldn't render ${sbn.packageName} badge", it) }
                .getOrNull()
            if (bitmap != null) badges[sbn.key] = bitmap else badges.remove(sbn.key)
            NotificationListener.instance?.refreshProgressNow()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) render() else Handler(Looper.getMainLooper()).post { render() }
    }

    private fun renderView(context: Context, remote: RemoteViews, viewName: String): Bitmap? {
        val root = remote.apply(context, FrameLayout(context))
        val width = context.resources.displayMetrics.widthPixels
        root.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        val target = find(root, viewName) ?: return null
        if (target.visibility != View.VISIBLE || target.width <= 0 || target.height <= 0) {
            Log.d(TAG, "$viewName not drawable: vis=${target.visibility} ${target.width}x${target.height}")
            return null
        }
        val bitmap = Bitmap.createBitmap(target.width, target.height, Bitmap.Config.ARGB_8888)
        target.draw(Canvas(bitmap))
        return bitmap
    }

    private fun find(v: View, name: String): View? {
        if (v.id != View.NO_ID && runCatching { v.resources.getResourceEntryName(v.id) }.getOrNull() == name) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), name)?.let { return it }
        return null
    }

    private val DURATION = Regex(
        """(\d+)\s*(minutes?|mins?|hours?|hrs?|stops?|seconds?|secs?)\b""",
        RegexOption.IGNORE_CASE,
    )

    /** A short label for the compact island, e.g. "Go in 3 minutes" -> "3 min". */
    fun compactLabel(vararg texts: CharSequence?): String? {
        for (text in texts) {
            val match = DURATION.find(text ?: continue) ?: continue
            val (value, unit) = match.destructured
            val short = when (unit.lowercase().first()) {
                'm' -> "min"
                'h' -> "h"
                's' -> if (unit.lowercase().startsWith("st")) (if (value == "1") "stop" else "stops") else "s"
                else -> unit
            }
            return if (short == "h" || short == "s") "$value$short" else "$value $short"
        }
        return null
    }
}
