package com.sameerasw.essentials.island.mac

import android.graphics.Bitmap
import com.sameerasw.essentials.utils.notification.LiveTimer
import com.sameerasw.essentials.utils.notification.ProgressSegment

/** What kind of thing a [MacItem] is. The Mac picks its icon, order and default state from [id]. */
enum class MacItemKind(val id: String) {
    TIMER("timer"),
    LIVE_UPDATE("live"),
    NAVIGATION("navigation"),
    ALARM("alarm"),
    CALENDAR("calendar"),
    CAFFEINATE("caffeinate"),
}

class MacAction(val title: String, val run: () -> Unit)

/**
 * An Island item as plain data, for showing outside the phone. Clocks are sent as times ([timer], [at])
 * rather than text, so the Mac counts by itself and the phone only sends real changes.
 */
class MacItem(
    val id: String,
    val kind: MacItemKind,
    val title: String,
    val text: String? = null,
    // Short text for the compact form, e.g. "20 min" or "450 m".
    val value: String? = null,
    val app: String? = null,
    val packageName: String? = null,
    val icon: Bitmap? = null,
    // A single-colour icon that should take the text colour.
    val iconIsGlyph: Boolean = false,
    val titleIcon: Bitmap? = null,
    val textBadge: Bitmap? = null,
    // For a card that looks like the app's own: its icon, a line above the title, its progress bar, and the texts below.
    val appIcon: Bitmap? = null,
    val overline: String? = null,
    val bar: Bitmap? = null,
    val footStart: String? = null,
    val footEnd: String? = null,
    val progress: Float? = null,
    val indeterminate: Boolean = false,
    val segments: List<ProgressSegment> = emptyList(),
    val timer: LiveTimer? = null,
    // The moment an alarm or event starts, in epoch millis, and when the event ends.
    val at: Long? = null,
    val until: Long? = null,
    // Needs attention now: a ringing alarm or finished timer.
    val ringing: Boolean = false,
    // Goes up when the app alerts about a change, such as the next turn.
    val alerts: Int = 0,
    val actions: List<MacAction> = emptyList(),
)
