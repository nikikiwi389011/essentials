/*
 * Copyright (c) 2026 sameerasw.com
 * License: MIT License
 *
 * Feature Module: Domain Models
 * File: ProgressNotificationData.kt
 * Description: Data class representing active progress notification details.
 */

package com.sameerasw.essentials.domain.model

import android.app.PendingIntent
import android.graphics.Bitmap

data class ProgressNotificationData(
    val key: String,
    val packageName: String,
    val progress: Float,
    val isIndeterminate: Boolean,
    val icon: Bitmap?,
    val postTime: Long,
    val title: String? = null,
    val text: String? = null,
    val appName: String? = null,
    val contentIntent: PendingIntent? = null,
    val actions: List<NotificationActionItem> = emptyList(),
    val shortText: String? = null,
    val iconIsGlyph: Boolean = false,
    val isSilent: Boolean = false,
    // False for Android live updates (promoted ongoing) that carry only text, e.g. a focus timer or delivery status.
    val hasProgress: Boolean = true,
    // Image shown before `text`, e.g. Transit's route-line badge.
    val textBadge: Bitmap? = null,
    // Image shown before `title`, e.g. Transit's walk/bus mode icon.
    val titleIcon: Bitmap? = null,
    // The rest of a compatible app's layout, for the Mac.
    val details: com.sameerasw.essentials.utils.notification.OngoingLiveUpdateApps.Details? = null,
    // The notification's own expanded layout, shown as-is in the expanded island (e.g. Transit).
    val expandedView: android.widget.RemoteViews? = null,
    // A clock shown with the progress bar, e.g. a workout's elapsed time or an ETA countdown.
    val timer: com.sameerasw.essentials.utils.notification.LiveTimer? = null,
    // Android 16 segmented progress: coloured parts and milestone points, as fractions of the bar.
    val segments: List<com.sameerasw.essentials.utils.notification.ProgressSegment> = emptyList(),
    val points: List<com.sameerasw.essentials.utils.notification.ProgressPoint> = emptyList(),
    val trackerIcon: Bitmap? = null,
    // A number value (score, distance, price) from MetricStyle.
    val metric: com.sameerasw.essentials.utils.notification.LiveMetric? = null,
    // Fallbacks for the compact text when a text-only live update sets no short text.
    val whenMillis: Long = 0L,
    val showWhen: Boolean = false,
)
