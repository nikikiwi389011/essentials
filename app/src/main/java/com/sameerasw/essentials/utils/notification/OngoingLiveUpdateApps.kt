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
import android.widget.TextView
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
        // Resource name of a view to show before the title, e.g. Transit's walk/bus mode icon.
        val titleIconViewName: String? = null,
        // Show the notification's own expanded layout in the expanded island, as the shade draws it.
        val mirrorExpanded: Boolean = false,
        // Resource names of the rest of that layout, so the Mac's card can look the same.
        val details: DetailViews? = null,
    )

    class DetailViews(val overline: String, val bar: String, val start: String, val end: String)

    /** The small line above the title, the app's own progress bar, and the two texts below it. */
    class Details(val overline: String?, val bar: Bitmap?, val start: String?, val end: String?)

    val all: List<App> = listOf(
        // Transit: the "GO" trip guidance notification ("Go in 3 minutes"), drawn with a custom view.
        // Its big layout draws the route-line badge ("12" on the line colour, or a line icon) in `floatingServiceName`.
        App(
            "com.thetransitapp.droid",
            setOf("go_mode"),
            R.string.island_compat_app_transit_desc,
            badgeViewName = "floatingServiceName",
            // The current step's mode icon (walking figure, bus, ...) next to "Go now".
            titleIconViewName = "image",
            mirrorExpanded = true,
            // The trip bar with your avatar on it, then "Arrive at 1:09 PM" and "31 min".
            details = DetailViews("previous_instruction", "timebarContainer", "leftTextView", "rightTextView"),
        ),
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

    // About as wide as the Mac's card shows the progress bar.
    private const val LAYOUT_WIDTH_DP = 260
    private val badges = ConcurrentHashMap<String, Bitmap>()
    private val titleIcons = ConcurrentHashMap<String, Bitmap>()
    private val details = ConcurrentHashMap<String, Details>()

    fun badge(key: String): Bitmap? = badges[key]

    fun titleIcon(key: String): Bitmap? = titleIcons[key]

    fun details(key: String): Details? = details[key]

    /**
     * The app's own expanded layout for [sbn], for apps that want their notification mirrored, without
     * Android's header around it. Rebuilt with Android's own template if the notification has none.
     */
    fun expandedView(context: Context, sbn: StatusBarNotification): RemoteViews? {
        if (byPackage[sbn.packageName]?.mirrorExpanded != true) return null
        @Suppress("DEPRECATION")
        return sbn.notification.bigContentView ?: runCatching {
            Notification.Builder.recoverBuilder(context, sbn.notification).createBigContentView()
        }
            .onFailure { Log.w(TAG, "Couldn't rebuild ${sbn.packageName} expanded view", it) }
            .getOrNull()
    }

    fun onRemoved(key: String) {
        badges.remove(key)
        titleIcons.remove(key)
        details.remove(key)
    }

    /** Renders the app's badge view from its custom layout. Inflating RemoteViews needs the main thread. */
    fun onPosted(context: Context, sbn: StatusBarNotification, settings: SettingsRepository) {
        if (!matches(sbn, settings)) return
        val app = byPackage[sbn.packageName] ?: return
        if (app.badgeViewName == null && app.titleIconViewName == null) return
        val remote = sbn.notification.bigContentView ?: sbn.notification.contentView ?: return
        val render = {
            runCatching {
                val root = layout(context, remote)
                store(badges, sbn.key, app.badgeViewName?.let { drawView(root, it) })
                store(titleIcons, sbn.key, app.titleIconViewName?.let { drawView(root, it) })
                app.details?.let { names ->
                    details[sbn.key] = Details(textOf(root, names.overline), drawView(root, names.bar), textOf(root, names.start), textOf(root, names.end))
                }
            }.onFailure { Log.w(TAG, "Couldn't render ${sbn.packageName} views", it) }
            NotificationListener.instance?.refreshProgressNow()
        }
        if (Looper.myLooper() == Looper.getMainLooper()) render() else Handler(Looper.getMainLooper()).post { render() }
    }

    private fun store(map: MutableMap<String, Bitmap>, key: String, bitmap: Bitmap?) {
        if (bitmap != null) map[key] = bitmap else map.remove(key)
    }

    // Inflates and lays out the custom view off-screen so its pieces can be drawn.
    private fun layout(context: Context, remote: RemoteViews): View {
        val root = remote.apply(context, FrameLayout(context))
        val width = (LAYOUT_WIDTH_DP * context.resources.displayMetrics.density).toInt()
        root.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        return root
    }

    private fun textOf(root: View, viewName: String): String? =
        (find(root, viewName) as? TextView)?.takeIf { it.visibility == View.VISIBLE }?.text?.toString()?.takeIf { it.isNotBlank() }

    private fun drawView(root: View, viewName: String): Bitmap? {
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
