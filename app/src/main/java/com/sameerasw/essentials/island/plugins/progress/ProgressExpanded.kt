package com.sameerasw.essentials.island.plugins.progress

import androidx.compose.ui.viewinterop.AndroidView
import android.util.Log
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.remember

import com.sameerasw.essentials.island.ui.IslandSurfaceAccent
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sameerasw.essentials.R
import com.sameerasw.essentials.domain.model.NotificationActionItem
import com.sameerasw.essentials.island.model.IslandExpandedScope
import com.sameerasw.essentials.island.ui.IslandTextStyles
import com.sameerasw.essentials.island.ui.islandTextColor
import com.sameerasw.essentials.island.ui.components.CameraRow
import com.sameerasw.essentials.island.ui.components.ConnectedButtonRow
import com.sameerasw.essentials.island.ui.components.ConnectedItem
import com.sameerasw.essentials.island.ui.components.ConnectedTextLabel
import com.sameerasw.essentials.island.ui.components.IslandBitmap
import com.sameerasw.essentials.island.ui.components.MarqueeText
import com.sameerasw.essentials.utils.notification.ProgressPoint
import com.sameerasw.essentials.utils.notification.ProgressSegment

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ProgressExpanded(
    icon: Bitmap?,
    iconIsGlyph: Boolean = false,
    title: String,
    text: String?,
    progress: Float,
    indeterminate: Boolean,
    accent: Color,
    hasProgress: Boolean = true,
    shortText: String? = null,
    metricLabel: String? = null,
    segments: List<ProgressSegment> = emptyList(),
    points: List<ProgressPoint> = emptyList(),
    trackerIcon: Bitmap? = null,
    textBadge: Bitmap? = null,
    titleIcon: Bitmap? = null,
    expandedView: RemoteViews? = null,
    actions: List<NotificationActionItem>,
    onAction: (NotificationActionItem) -> Unit,
    onOpen: () -> Unit,
    scope: IslandExpandedScope,
) {
    IslandSurfaceAccent(accent)
    val spec = scope.spec
    if (expandedView != null) {
        MirroredExpanded(expandedView, onOpen, scope)
        return
    }
    val sidePadding = spec.expandedPadding + spec.expandedCorner * 0.35f
    Box(propagateMinConstraints = true) {
        Column(Modifier.fillMaxWidth().padding(spec.expandedOutset)) {
            Spacer(Modifier.height(spec.expandedTopPadding))
            scope.CameraRow(
                title = title,
                titleIcon = titleIcon?.let { icon ->
                    {
                        Image(
                            bitmap = remember(icon) { icon.asImageBitmap() },
                            contentDescription = null,
                            modifier = Modifier.height(22.dp).width(22.dp * (icon.width.toFloat() / icon.height.coerceAtLeast(1))),
                        )
                    }
                },
                start = {
                    IslandBitmap(icon, spec.cellSize, fallbackRes = R.drawable.rounded_downloading_24, tint = if (iconIsGlyph) accent else null)
                },
                end = {
                    // The app's short text, clock or number value; else the percentage.
                    val value = shortText ?: if (hasProgress && !indeterminate) "${(progress * 100).toInt()}%" else null
                    value?.let {
                        Column(horizontalAlignment = Alignment.End) {
                            metricLabel?.let { label ->
                                Text(label, style = IslandTextStyles.body.copy(color = islandTextColor().copy(alpha = 0.7f), fontSize = 12.sp), maxLines = 1)
                            }
                            Text(it, style = IslandTextStyles.body.copy(color = islandTextColor()), maxLines = 1)
                        }
                    }
                },
            )
            if (!text.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = sidePadding),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // e.g. Transit's route-line badge before "in 12 minutes"
                    textBadge?.let { badge ->
                        val height = 22.dp
                        Image(
                            bitmap = remember(badge) { badge.asImageBitmap() },
                            contentDescription = null,
                            modifier = Modifier
                                .height(height)
                                .width(height * (badge.width.toFloat() / badge.height.coerceAtLeast(1))),
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        text = text,
                        style = IslandTextStyles.body.copy(color = islandTextColor(), fontSize = 15.sp, lineHeight = 20.sp),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            val barModifier = Modifier.fillMaxWidth().padding(horizontal = sidePadding)
            if (!hasProgress) {
                // Text-only live update: no bar.
            } else if (segments.isNotEmpty() || points.isNotEmpty()) {
                SegmentedProgressBar(progress, segments, points, trackerIcon, accent, barModifier)
            } else if (indeterminate) {
                LinearWavyProgressIndicator(modifier = barModifier, color = accent, trackColor = Color.White.copy(alpha = 0.2f))
            } else {
                LinearWavyProgressIndicator(
                    progress = { progress },
                    modifier = barModifier,
                    color = accent,
                    trackColor = Color.White.copy(alpha = 0.2f),
                )
            }
            if (hasProgress) Spacer(Modifier.height(16.dp))
            ConnectedButtonRow(
                height = 44.dp,
                modifier = Modifier.padding(horizontal = sidePadding).padding(bottom = spec.expandedBottomPadding),
                container = Color.White.copy(alpha = 0.2f),
                items = listOf(
                    ConnectedItem({
                        onOpen()
                        scope.collapse()
                    }) { ConnectedTextLabel(stringResource(R.string.island_progress_open)) },
                ) + actions.take(3).map { action ->
                    ConnectedItem({ onAction(action) }) { ConnectedTextLabel(action.title) }
                },
            )
        }
    }
}

/**
 * Draws an app's own expanded notification layout, exactly as the shade does, below the camera.
 * It is re-inflated whenever the app posts a new layout; tapping it opens the app.
 */
@Composable
private fun MirroredExpanded(remote: RemoteViews, onOpen: () -> Unit, scope: IslandExpandedScope) {
    val spec = scope.spec
    Column(
        Modifier
            .fillMaxWidth()
            .padding(spec.expandedOutset)
            .padding(top = spec.expandedTopPadding + spec.compactHeight, bottom = spec.expandedBottomPadding),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxWidth(),
            factory = { context ->
                FrameLayout(context).apply {
                    setOnClickListener {
                        onOpen()
                        scope.collapse()
                    }
                }
            },
            update = { frame ->
                if (frame.tag !== remote) {
                    frame.tag = remote
                    frame.removeAllViews()
                    runCatching { remote.apply(frame.context, frame) }
                        .onSuccess {
                            frame.addView(it)
                            showAppIcon(it, remote.`package`)
                        }
                        .onFailure { Log.w("ProgressExpanded", "Couldn't draw mirrored notification", it) }
                }
            },
        )
    }
}

/**
 * Outside the shade the header's icon slot loses the notification colour and draws a pale, hard to
 * see glyph. Put the app's own launcher icon there, as the shade shows it.
 */
private fun showAppIcon(root: android.view.View, packageName: String) {
    val id = root.resources.getIdentifier("icon", "id", "android").takeIf { it != 0 } ?: return
    val slot = root.findViewById<android.widget.ImageView>(id) ?: return
    val icon = runCatching { root.context.packageManager.getApplicationIcon(packageName) }.getOrNull() ?: return
    slot.background = null
    slot.imageTintList = null
    slot.colorFilter = null
    slot.setPadding(0, 0, 0, 0)
    slot.scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
    // A plain bitmap, so the slot can't restyle an adaptive icon (it drops the coloured background).
    val size = 192
    val bitmap = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
    icon.setBounds(0, 0, size, size)
    icon.draw(android.graphics.Canvas(bitmap))
    slot.setImageBitmap(bitmap)
}

/**
 * Android 16's segmented progress (ProgressStyle): each segment in its own colour, dimmed past the
 * current progress, milestone points as dots, and the tracker icon riding at the current position.
 */
@Composable
private fun SegmentedProgressBar(
    progress: Float,
    segments: List<ProgressSegment>,
    points: List<ProgressPoint>,
    trackerIcon: Bitmap?,
    accent: Color,
    modifier: Modifier,
) {
    val tracker = remember(trackerIcon) { trackerIcon?.asImageBitmap() }
    val height = if (tracker != null) 24.dp else 12.dp
    androidx.compose.foundation.Canvas(modifier.height(height)) {
        val barHeight = 6.dp.toPx()
        val gap = if (segments.size > 1) 3.dp.toPx() else 0f
        val y = (size.height - barHeight) / 2f
        val radius = androidx.compose.ui.geometry.CornerRadius(barHeight / 2f)
        val parts = segments.ifEmpty { listOf(ProgressSegment(0f, 1f, null)) }
        parts.forEachIndexed { i, seg ->
            val left = seg.start * size.width + if (i > 0) gap / 2f else 0f
            val right = seg.end * size.width - if (i < parts.lastIndex) gap / 2f else 0f
            if (right <= left) return@forEachIndexed
            val color = seg.color?.let { Color(it) } ?: accent
            drawRoundRect(color.copy(alpha = 0.3f), androidx.compose.ui.geometry.Offset(left, y), androidx.compose.ui.geometry.Size(right - left, barHeight), radius)
            val filled = (progress * size.width).coerceIn(left, right)
            if (filled > left) {
                drawRoundRect(color, androidx.compose.ui.geometry.Offset(left, y), androidx.compose.ui.geometry.Size(filled - left, barHeight), radius)
            }
        }
        points.forEach { p ->
            val color = p.color?.let { Color(it) } ?: Color.White
            drawCircle(color, radius = barHeight * 0.75f, center = androidx.compose.ui.geometry.Offset(p.position * size.width, size.height / 2f))
        }
        tracker?.let { img ->
            val side = size.height
            val x = (progress * size.width - side / 2f).coerceIn(0f, size.width - side)
            drawImage(
                img,
                dstOffset = androidx.compose.ui.unit.IntOffset(x.toInt(), 0),
                dstSize = androidx.compose.ui.unit.IntSize(side.toInt(), side.toInt()),
            )
        }
    }
}
