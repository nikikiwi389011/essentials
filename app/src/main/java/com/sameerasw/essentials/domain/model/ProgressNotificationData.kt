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
    // The notification's own expanded layout, shown as-is in the expanded island (e.g. Transit).
    val expandedView: android.widget.RemoteViews? = null,
)
