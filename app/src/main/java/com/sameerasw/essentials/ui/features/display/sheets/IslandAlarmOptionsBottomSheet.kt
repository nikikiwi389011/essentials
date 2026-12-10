/*
 * Copyright (c) 2026 sameerasw.com
 * License: MIT License
 *
 * Feature Module: UI Feature - Display
 * File: IslandAlarmOptionsBottomSheet.kt
 * Description: Bottom sheet for configuring Island alarm options.
 */

package com.sameerasw.essentials.ui.features.display.sheets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sameerasw.essentials.R
import com.sameerasw.essentials.data.repository.SettingsRepository
import com.sameerasw.essentials.translation.TranslatableText
import com.sameerasw.essentials.ui.components.menus.SegmentedDropdownMenuItem
import com.sameerasw.essentials.ui.core.cards.ConfigPickerItem
import com.sameerasw.essentials.ui.core.cards.IconToggleItem
import com.sameerasw.essentials.ui.core.sheets.AppSelectionSheet
import com.sameerasw.essentials.ui.core.containers.RoundedCardContainer
import com.sameerasw.essentials.ui.core.sheets.EssentialsBottomSheet
import com.sameerasw.essentials.utils.HapticUtil
import com.sameerasw.essentials.viewmodels.MainViewModel

private val ALARM_WINDOW_OPTIONS = listOf(4, 8, 12, 24)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IslandAlarmOptionsBottomSheet(
    viewModel: MainViewModel,
    onDismissRequest: () -> Unit,
) {
    val view = LocalView.current
    val context = LocalContext.current
    var showAppSelectionSheet by remember { mutableStateOf(false) }

    EssentialsBottomSheet(
        onDismissRequest = onDismissRequest,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            TranslatableText(
                stringResId = R.string.island_alarm_options_title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(start = 8.dp, bottom = 4.dp),
            )

            RoundedCardContainer(
                spacing = 2.dp,
                cornerRadius = 24.dp,
            ) {
                ConfigPickerItem(
                    title = stringResource(R.string.island_alarm_window_title),
                    selectedValue = stringResource(R.string.island_alarm_window_hours, viewModel.islandAlarmWindowHours.intValue),
                    iconRes = R.drawable.rounded_schedule_24,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    ALARM_WINDOW_OPTIONS.forEach { hours ->
                        SegmentedDropdownMenuItem(
                            text = { TranslatableText(R.string.island_alarm_window_hours, formatArgs = listOf(hours)) },
                            onClick = {
                                HapticUtil.performVirtualKeyHaptic(view)
                                viewModel.setIslandAlarmWindowHours(hours)
                            },
                        )
                    }
                }
                IslandPrefToggle(
                    settingKey = SettingsRepository.KEY_ISLAND_ALARM_HIDE_TIME,
                    iconRes = R.drawable.rounded_schedule_24,
                    title = stringResource(R.string.island_alarm_hide_time_title),
                )
                IslandPrefToggle(
                    settingKey = SettingsRepository.KEY_ISLAND_ALARM_SHOW_REMAINING,
                    iconRes = R.drawable.rounded_timer_24,
                    title = stringResource(R.string.island_alarm_show_remaining_title),
                )
            }

            RoundedCardContainer(
                spacing = 2.dp,
                cornerRadius = 24.dp,
            ) {
                IconToggleItem(
                    iconRes = R.drawable.rounded_apps_24,
                    title = stringResource(R.string.island_timers_filter_apps_title),
                    description = stringResource(R.string.island_alarm_filter_apps_desc),
                    isChecked = viewModel.isIslandAlarmFilterApps.value,
                    onCheckedChange = { checked ->
                        HapticUtil.performVirtualKeyHaptic(view)
                        viewModel.setIslandAlarmFilterApps(checked)
                    },
                )
                IconToggleItem(
                    iconRes = R.drawable.rounded_apps_24,
                    title = stringResource(R.string.action_select_apps),
                    showToggle = false,
                    enabled = viewModel.isIslandAlarmFilterApps.value,
                    onClick = {
                        HapticUtil.performVirtualKeyHaptic(view)
                        showAppSelectionSheet = true
                    },
                )
            }

            IslandVisibilityOptions("alarm")
        }
    }

    if (showAppSelectionSheet) {
        AppSelectionSheet(
            onDismissRequest = { showAppSelectionSheet = false },
            onLoadApps = { viewModel.loadIslandAlarmSelectedApps(it) },
            onSaveApps = { ctx, apps -> viewModel.saveIslandAlarmSelectedApps(ctx, apps) },
            onAppToggle = { ctx, pkg, enabled -> viewModel.updateIslandAlarmAppEnabled(ctx, pkg, enabled) },
            context = context,
        )
    }
}
