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
import com.sameerasw.essentials.island.model.CompactCell
import com.sameerasw.essentials.island.model.CompactPlacement
import com.sameerasw.essentials.island.model.ExpandedContent
import com.sameerasw.essentials.island.model.IslandItem
import com.sameerasw.essentials.island.model.LineContent
import com.sameerasw.essentials.island.model.IslandPriority
import com.sameerasw.essentials.island.plugins.BaseIslandPlugin
import com.sameerasw.essentials.island.plugins.launchPackage
import com.sameerasw.essentials.island.plugins.sendPendingIntent
import com.sameerasw.essentials.island.ui.IslandHaptics
import com.sameerasw.essentials.island.ui.IslandMotion
import com.sameerasw.essentials.services.NotificationListener

class ProgressPlugin : BaseIslandPlugin() {
    override val id = "progress"

    override val settingKeys = setOf(
        SettingsRepository.KEY_ISLAND_NOTIF_KEEP_PROGRESS,
        SettingsRepository.KEY_ISLAND_NOTIF_SKIP_SILENT,
        SettingsRepository.KEY_ISLAND_LIVE_UPDATES_COUNT,
    )

    private var all: List<ProgressNotificationData> = emptyList()
    private val icons = HashMap<String, Pair<Bitmap?, ImageBitmap?>>()
    private val order = mutableListOf<String>()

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
        all = emptyList()
        icons.clear()
        order.clear()
    }

    override fun refresh() {
        ctx ?: return
        update(NotificationListener.getProgressNotifications())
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
    }

    private fun render() {
        if (ctx == null || all.isEmpty() || !settings.isIslandNotifKeepProgressEnabled()) {
            publish(null)
            return
        }
        // Each live update is its own pill item (icon + text preview), like alarms and timers.
        publish(all.take(settings.getIslandLiveUpdatesCount()).mapIndexed { index, d -> itemFor(d, index) })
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
                    shortText = d.shortText,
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
        )
    }

    /** The short text shown next to the icon: the app's status chip text, else the percentage. */
    private fun previewText(d: ProgressNotificationData): String? =
        (d.shortText ?: if (d.hasProgress && !d.isIndeterminate) "${d.progress.toInt()}%" else null)?.take(PREVIEW_MAX_CHARS)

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
