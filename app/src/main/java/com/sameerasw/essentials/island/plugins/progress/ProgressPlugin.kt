package com.sameerasw.essentials.island.plugins.progress

import com.sameerasw.essentials.island.ui.components.RollingText

import com.sameerasw.essentials.island.ui.components.rememberLoopValue
import com.sameerasw.essentials.island.ui.components.islandStill
import com.sameerasw.essentials.island.ui.components.islandAccent

import com.sameerasw.essentials.island.ui.motionTween

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import android.graphics.Bitmap
import androidx.compose.ui.graphics.ColorFilter
import com.sameerasw.essentials.utils.AppIconUtil
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sameerasw.essentials.data.repository.SettingsRepository
import com.sameerasw.essentials.domain.model.ProgressNotificationData
import com.sameerasw.essentials.island.mac.MacAction
import com.sameerasw.essentials.island.mac.MacItem
import com.sameerasw.essentials.island.mac.MacItemKind
import com.sameerasw.essentials.island.model.CompactCell
import com.sameerasw.essentials.island.model.CompactPlacement
import com.sameerasw.essentials.island.model.ExpandedContent
import com.sameerasw.essentials.island.model.IslandItem
import com.sameerasw.essentials.island.model.LineContent
import com.sameerasw.essentials.island.model.IslandPriority
import com.sameerasw.essentials.island.model.PluginRequest
import com.sameerasw.essentials.island.plugins.BaseIslandPlugin
import com.sameerasw.essentials.island.plugins.launchPackage
import com.sameerasw.essentials.island.plugins.sendPendingIntent
import com.sameerasw.essentials.island.ui.IslandHaptics
import com.sameerasw.essentials.island.ui.IslandMotion
import com.sameerasw.essentials.services.NotificationListener
import com.sameerasw.essentials.utils.AppUtil
import com.sameerasw.essentials.utils.notification.LiveUpdateAlerts
import com.sameerasw.essentials.utils.notification.LiveUpdateDetails
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class ProgressPlugin : BaseIslandPlugin() {
    override val id = "progress"

    override val settingKeys = setOf(
        SettingsRepository.KEY_ISLAND_NOTIF_KEEP_PROGRESS,
        SettingsRepository.KEY_ISLAND_NOTIF_SKIP_SILENT,
        SettingsRepository.KEY_ISLAND_LIVE_UPDATES_COUNT,
        SettingsRepository.KEY_ISLAND_ONGOING_APPS,
        SettingsRepository.KEY_ISLAND_ONGOING_SELECTED_APPS,
    )

    // Re-renders while a live update shows a running clock (every second) or a "when" countdown (every 30 s).
    private var ticker: Job? = null
    private var tickInterval: Long? = null

    private var all: List<ProgressNotificationData> = emptyList()
    private val icons = HashMap<String, Pair<Bitmap?, ImageBitmap?>>()
    private val order = mutableListOf<String>()

    // How often each app had alerted about its live update when it was last shown for that.
    private val seenAlerts = HashMap<String, Int>()

    private val listener = object : NotificationListener.ProgressNotificationListener {
        override fun onProgressNotificationUpdated(data: ProgressNotificationData?) {}

        override fun onProgressNotificationsUpdated(all: List<ProgressNotificationData>) {
            ctx?.mainHandler?.post { update(all) }
        }
    }

    override fun onStart() {
        NotificationListener.addProgressNotificationListener(listener)
    }

    override fun onStop() {
        NotificationListener.removeProgressNotificationListener(listener)
        ticker?.cancel()
        ticker = null
        tickInterval = null
        all = emptyList()
        icons.clear()
        order.clear()
        seenAlerts.clear()
    }

    override fun refresh() {
        ctx ?: return
        update(NotificationListener.getProgressNotifications())
        // Which ongoing notifications count may have changed (Other ongoing notifications): read them again.
        NotificationListener.instance?.refreshProgressNow()
    }

    private fun update(incoming: List<ProgressNotificationData>) {
        if (ctx == null) return
        val skipSilent = settings.isIslandNotifSkipSilentEnabled()
        val next = if (skipSilent) incoming.filterNot { it.isSilent && it.isIndeterminate } else incoming
        val keys = next.mapTo(HashSet()) { it.key }
        order.retainAll(keys)
        next.asReversed().forEach { if (it.key !in order) order.add(it.key) }
        val byKey = next.associateBy { it.key }
        all = order.mapNotNull { byKey[it] }
        icons.keys.retainAll(keys)
        next.forEach { d ->
            val cached = icons[d.key]
            val fresh = d.icon
            val same = cached != null && (cached.first === fresh || (fresh != null && cached.first?.sameAs(fresh) == true))
            if (!same) icons[d.key] = fresh to fresh?.asImageBitmap()
        }
        render()
        showAlerted()
    }

    /** Opens one for a moment when its app alerts, such as Transit before your stop. */
    private fun showAlerted() {
        seenAlerts.keys.retainAll(all.mapTo(HashSet()) { it.key })
        val alerted = all.filter { d ->
            val count = LiveUpdateAlerts.count(d.key)
            count > (seenAlerts.put(d.key, count) ?: count)
        }
        val d = alerted.firstOrNull { it in all.take(settings.getIslandLiveUpdatesCount()) } ?: return
        if (!settings.isIslandNotifKeepProgressEnabled() || !settings.isIslandLiveUpdatesAlertsEnabled()) return
        ctx?.request?.invoke(PluginRequest.Peek(itemKey(d), settings.getIslandPeekDurationMs()))
    }

    private fun render() {
        if (ctx == null || all.isEmpty() || !settings.isIslandNotifKeepProgressEnabled()) {
            ticker?.cancel()
            ticker = null
            tickInterval = null
            publish(null)
            return
        }
        // Each live update is its own pill item (icon + text preview), like alarms and timers.
        val shown = all.take(settings.getIslandLiveUpdatesCount())
        publish(shown.mapIndexed { index, d -> itemFor(d, index) })
        scheduleTick(shown)
    }

    private fun scheduleTick(shown: List<ProgressNotificationData>) {
        val interval = when {
            shown.any { it.timer?.running == true && it.shortText == null } -> 1000L
            shown.any { countdownText(it) != null } -> 30_000L
            else -> null
        }
        if (interval == tickInterval && (interval == null || ticker?.isActive == true)) return
        ticker?.cancel()
        tickInterval = interval
        ticker = interval?.let {
            ctx?.scope?.launch {
                while (isActive) {
                    delay(it - System.currentTimeMillis() % it + 2L)
                    render()
                }
            }
        }
    }

    private fun itemFor(d: ProgressNotificationData, index: Int): IslandItem {
        val image = icons[d.key]?.second
        val progress = d.progress / 100f
        val indeterminate = d.isIndeterminate
        val preview = previewText(d)
        val title = d.title ?: d.appName ?: d.packageName
        return IslandItem(
            key = itemKey(d),
            // Keep the newest first among live updates without overtaking other kinds of item.
            priority = IslandPriority.PROGRESS,
            expandedParticles = true,
            placement = CompactPlacement.Dynamic,
            compact = listOfNotNull(
                CompactCell("progress.icon.$index") {
                    if (d.hasProgress) {
                        ProgressRing(progress, indeterminate, image, islandAccent(), tinted = d.iconIsGlyph)
                    } else {
                        LiveUpdateGlyph(image, islandAccent(), tinted = d.iconIsGlyph)
                    }
                },
                preview?.let { text -> CompactCell("progress.text.$index") { RollingText(text) } },
            ),
            line = LineContent(
                icon = {
                    if (d.hasProgress) {
                        ProgressRing(progress, indeterminate, image, islandAccent(), tinted = d.iconIsGlyph)
                    } else {
                        LiveUpdateGlyph(image, islandAccent(), size = 24.dp, tinted = d.iconIsGlyph)
                    }
                },
                start = title,
                end = listOfNotNull(preview, d.text?.takeIf { it != preview }).firstOrNull().orEmpty(),
            ),
            expanded = ExpandedContent { scope ->
                ProgressExpanded(
                    icon = icons[d.key]?.first ?: d.icon,
                    iconIsGlyph = d.iconIsGlyph,
                    title = title,
                    text = d.text,
                    progress = progress,
                    indeterminate = indeterminate,
                    accent = islandAccent(),
                    hasProgress = d.hasProgress,
                    shortText = d.shortText ?: d.timer?.format() ?: d.metric?.value ?: countdownText(d),
                    metricLabel = d.metric?.label,
                    segments = d.segments,
                    points = d.points,
                    trackerIcon = d.trackerIcon,
                    textBadge = d.textBadge,
                    titleIcon = d.titleIcon,
                    expandedView = d.expandedView,
                    actions = d.actions,
                    onAction = { action ->
                        IslandHaptics.button(context)
                        NotificationListener.instance?.performNotificationAction(action)
                    },
                    onOpen = { open(d) },
                    scope = scope,
                )
            },
            onOpen = { open(d) },
            sourcePackage = d.packageName,
        ).also { it.macItems = listOf(macItem(d, title)) }
    }

    private fun macItem(d: ProgressNotificationData, title: String) = MacItem(
        id = itemKey(d),
        kind = MacItemKind.LIVE_UPDATE,
        title = title,
        text = d.text,
        value = d.shortText ?: d.metric?.value ?: if (d.hasProgress && !d.isIndeterminate) "${d.progress.toInt()}%" else null,
        app = d.appName,
        packageName = d.packageName,
        icon = d.icon,
        iconIsGlyph = d.iconIsGlyph,
        titleIcon = d.titleIcon,
        textBadge = d.textBadge,
        appIcon = if (d.details != null) appIcon(d.packageName) else null,
        overline = d.details?.overline,
        bar = d.details?.bar,
        footStart = d.details?.start,
        footEnd = d.details?.end,
        progress = if (d.hasProgress) d.progress / 100f else null,
        indeterminate = d.hasProgress && d.isIndeterminate,
        segments = d.segments,
        alerts = LiveUpdateAlerts.count(d.key),
        timer = d.timer,
        at = d.whenMillis.takeIf { countdownText(d) != null },
        // A reply needs a text field, which the Mac card doesn't have.
        actions = d.actions.filterNot { it.isQuickReply }.take(3).map { action ->
            MacAction(action.title) { NotificationListener.instance?.performNotificationAction(action) }
        },
    )

    private val appIcons = HashMap<String, Bitmap?>()

    private fun appIcon(packageName: String): Bitmap? = appIcons.getOrPut(packageName) {
        runCatching { AppUtil.drawableToBitmap(context.packageManager.getApplicationIcon(packageName)) }.getOrNull()
    }

    /**
     * The short text shown next to the icon: the app's status chip text, else its running clock, its number
     * value, the percentage, or for a text-only update the countdown to its time and then its title.
     */
    private fun previewText(d: ProgressNotificationData): String? =
        (d.shortText
            ?: d.timer?.format()
            ?: d.metric?.value
            ?: (if (d.hasProgress && !d.isIndeterminate) "${d.progress.toInt()}%" else null)
            ?: countdownText(d)
            ?: d.title?.takeIf { !d.hasProgress }?.let(::shorten))
            ?.take(PREVIEW_MAX_CHARS)

    private fun countdownText(d: ProgressNotificationData): String? =
        if (d.hasProgress || d.shortText != null || d.metric != null || !d.showWhen) null
        else LiveUpdateDetails.whenCountdown(d.whenMillis, true)

    /** Whole words that fit the compact cell, so "Delivery arriving soon" reads "Delivery…", not "Delivery ". */
    private fun shorten(text: String): String {
        val trimmed = text.trim()
        if (trimmed.length <= PREVIEW_MAX_CHARS) return trimmed
        val cut = trimmed.take(PREVIEW_MAX_CHARS - 1)
        val word = cut.substringBeforeLast(' ', cut).trimEnd()
        return "$word…"
    }

    private fun itemKey(d: ProgressNotificationData) = "$ITEM_KEY:${d.key}"

    private fun open(d: ProgressNotificationData) {
        if (!sendPendingIntent(context, d.contentIntent)) launchPackage(context, d.packageName)
    }

    companion object {
        const val ITEM_KEY = "progress"
        private const val PREVIEW_MAX_CHARS = 9
    }
}

@Composable
private fun LiveUpdateGlyph(icon: ImageBitmap?, color: Color, size: Dp = 18.dp, tinted: Boolean = false) {
    if (icon == null) return
    Image(
        bitmap = icon,
        contentDescription = null,
        contentScale = if (tinted) ContentScale.Fit else ContentScale.Crop,
        colorFilter = if (tinted) ColorFilter.tint(color) else null,
        modifier = Modifier.size(size).clip(CircleShape),
    )
}

@Composable
internal fun ProgressRing(progress: Float, indeterminate: Boolean, icon: ImageBitmap?, color: Color, size: Dp = 24.dp, tinted: Boolean = false) {
    val sweep by animateFloatAsState(360f * progress.coerceIn(0f, 1f), IslandMotion.float(), label = "progressSweep")
    val rotation = rememberLoopValue(indeterminate && !islandStill(), 360f, 1200)
    Box(
        Modifier
            .sizeIn(maxWidth = size, maxHeight = size)
            .aspectRatio(1f, matchHeightConstraintsFirst = true),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val diameter = this.size.minDimension
            val stroke = diameter * 0.1f
            val topLeft = Offset((this.size.width - diameter + stroke) / 2f, (this.size.height - diameter + stroke) / 2f)
            val arcSize = Size(diameter - stroke, diameter - stroke)
            drawArc(color.copy(alpha = 0.25f), 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
            if (indeterminate) {
                drawArc(color, rotation - 90f, 90f, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            } else {
                drawArc(color, -90f, sweep, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            }
        }
        if (icon != null) {
            Image(
                bitmap = icon,
                contentDescription = null,
                contentScale = if (tinted) ContentScale.Fit else ContentScale.Crop,
                colorFilter = if (tinted) ColorFilter.tint(color) else null,
                modifier = Modifier.fillMaxSize(if (tinted) 0.8f else 0.62f).aspectRatio(1f).clip(CircleShape),
            )
        }
    }
}
