package com.sameerasw.essentials.island.plugins.alarm

import com.sameerasw.essentials.island.ui.components.islandAccent

import com.sameerasw.essentials.island.IslandTimeFormat
import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import com.sameerasw.essentials.R
import com.sameerasw.essentials.data.repository.SettingsRepository
import com.sameerasw.essentials.island.mac.IslandMacBridge
import com.sameerasw.essentials.island.mac.MacAction
import com.sameerasw.essentials.island.mac.MacItem
import com.sameerasw.essentials.island.mac.MacItemKind
import com.sameerasw.essentials.island.model.CompactCell
import com.sameerasw.essentials.island.model.CompactPlacement
import com.sameerasw.essentials.island.model.ExpandedContent
import com.sameerasw.essentials.island.model.IslandExpandedScope
import com.sameerasw.essentials.island.model.IslandItem
import com.sameerasw.essentials.island.model.IslandPriority
import com.sameerasw.essentials.island.model.LineContent
import com.sameerasw.essentials.island.model.PluginRequest
import com.sameerasw.essentials.island.plugins.BaseIslandPlugin
import com.sameerasw.essentials.island.plugins.launchPackage
import com.sameerasw.essentials.island.plugins.sendPendingIntent
import com.sameerasw.essentials.island.ui.IslandTextStyles
import com.sameerasw.essentials.island.ui.components.CameraRow
import com.sameerasw.essentials.island.ui.components.ConnectedButtonRow
import com.sameerasw.essentials.island.ui.components.ConnectedItem
import com.sameerasw.essentials.island.ui.components.ConnectedTextLabel
import com.sameerasw.essentials.island.ui.components.IslandIcon
import com.sameerasw.essentials.island.ui.components.MarqueeText
import com.sameerasw.essentials.utils.CalendarEventUtil
import com.sameerasw.essentials.utils.clock.ClockAlert
import com.sameerasw.essentials.utils.clock.ClockAlertDismisser
import com.sameerasw.essentials.utils.clock.ClockAlertRepository
import com.sameerasw.essentials.utils.clock.SamsungClock
import android.provider.AlarmClock
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AlarmPlugin : BaseIslandPlugin() {
    override val id = "alarm"

    override val settingKeys = setOf(
        SettingsRepository.KEY_ISLAND_SHOW_ALARM,
        SettingsRepository.KEY_ISLAND_ALARM_WINDOW_HOURS,
        SettingsRepository.KEY_ISLAND_ALARM_HIDE_TIME,
        SettingsRepository.KEY_ISLAND_ALARM_SHOW_REMAINING,
        SettingsRepository.KEY_ISLAND_ALARM_FILTER_APPS,
        SettingsRepository.KEY_ISLAND_ALARM_SELECTED_APPS,
        SettingsRepository.KEY_ISLAND_TIME_FORMAT,
        SettingsRepository.KEY_ISLAND_TIME_LEADING_ZERO,
        SettingsRepository.KEY_ISLAND_TIME_PERIOD,
    )

    private var registered = false
    private val recheck = Runnable { render() }

    // Ringing alarm / finished timer; shown in place of the upcoming alarm.
    private var ringing: ClockAlert? = null
    private var alertObserver: Job? = null

    // Also if the clock app shows it. Samsung already plans the snooze then, which would look like another alarm.
    private var isRinging = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, intent: Intent?) = render()
    }

    override fun onStart() {
        alertObserver = ctx?.scope?.launch {
            ClockAlertRepository.alerts.collect { alerts ->
                IslandMacBridge.onRinging(alerts.filter { settings.isIslandAlarmAppAllowed(it.packageName) }.map(::ringingMacItem))
                isRinging = alerts.isNotEmpty()
                // Samsung already shows its own over everything.
                val next = alerts.filter { it.packageName != SamsungClock.PACKAGE }.maxByOrNull { it.postedAt }
                val fresh = next != null && next.key != ringing?.key && settings.isIslandAlarmAppAllowed(next.packageName)
                ringing = next
                render()
                if (fresh && settings.isIslandShowAlarmEnabled()) ctx?.let { it.request(PluginRequest.Expand(ITEM_KEY)) }
            }
        }
        try {
            context.registerReceiver(
                receiver,
                IntentFilter().apply {
                    addAction(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED)
                    addAction(Intent.ACTION_TIME_CHANGED)
                    addAction(Intent.ACTION_TIMEZONE_CHANGED)
                },
            )
            registered = true
        } catch (_: Exception) {
        }
    }

    override fun onStop() {
        alertObserver?.cancel()
        alertObserver = null
        ringing = null
        isRinging = false
        IslandMacBridge.onRinging(emptyList())
        ctx?.mainHandler?.removeCallbacks(recheck)
        if (registered) {
            try {
                context.unregisterReceiver(receiver)
            } catch (_: Exception) {
            }
            registered = false
        }
    }

    override fun refresh() {
        ctx ?: return
        render()
    }

    private fun render() {
        val c = ctx ?: return
        c.mainHandler.removeCallbacks(recheck)
        if (!settings.isIslandShowAlarmEnabled()) {
            publish(null)
            return
        }
        ringing?.takeIf { settings.isIslandAlarmAppAllowed(it.packageName) }?.let {
            publishRinging(it)
            return
        }
        val windowMs = settings.getIslandAlarmWindowHours() * HOUR_MS
        val info = NextAlarm.get(context)
        val now = System.currentTimeMillis()
        // Android only reports the single next alarm, so a filtered-out app hides the item until it fires.
        if (info == null || info.triggerTime <= now || !settings.isIslandAlarmAppAllowed(info.showIntent?.creatorPackage)) {
            publish(null)
            return
        }
        val untilWindow = info.triggerTime - windowMs - now
        if (untilWindow > 0) {
            c.mainHandler.postDelayed(recheck, untilWindow + 1_000L)
            publish(null)
            return
        }
        val untilAlarm = info.triggerTime - now
        val shortTime = NextAlarm.format(context, info.triggerTime, withPeriod = false)
        val fullTime = NextAlarm.format(context, info.triggerTime, withPeriod = true)
        val hideTime = settings.getBoolean(SettingsRepository.KEY_ISLAND_ALARM_HIDE_TIME, false)
        val remaining = if (settings.isIslandAlarmShowRemainingEnabled()) {
            CalendarEventUtil.formatRelativeTimeCompact(info.triggerTime, now)
        } else null
        c.mainHandler.postDelayed(recheck, untilAlarm % 60_000L + 50L)
        val title = context.getString(R.string.island_show_alarm_title)
        val remainingFull = CalendarEventUtil.formatRelativeTime(context, info.triggerTime, now)
        val compactText = remaining ?: shortTime.takeUnless { hideTime }
        publish(
            IslandItem(
                key = ITEM_KEY,
                priority = IslandPriority.ALARM,
                placement = CompactPlacement.Dynamic,
                compact = buildList {
                    add(CompactCell("alarm.icon") { IslandIcon(R.drawable.rounded_alarm_24, size = 18.dp, tint = islandAccent()) })
                    if (compactText != null) add(CompactCell("alarm.time") { Text(compactText, style = IslandTextStyles.compact) })
                },
                line = LineContent(
                    icon = { IslandIcon(R.drawable.rounded_alarm_24, tint = islandAccent()) },
                    start = title,
                    end = listOfNotNull(
                        fullTime.takeUnless { hideTime },
                        remaining?.let { context.getString(R.string.status_glance_calendar_event_in_time, it) },
                    ).joinToString(" · "),
                ),
                expanded = ExpandedContent { scope ->
                    AlarmExpanded(title, fullTime, remainingFull, scope) { openUpcoming(info) }
                },
                onOpen = { openUpcoming(info) },
            ).also { item ->
                if (!isRinging) item.macItems = listOf(MacItem(id = ITEM_KEY, kind = MacItemKind.ALARM, title = title, at = info.triggerTime))
            },
        )
    }

    private fun openUpcoming(info: AlarmManager.AlarmClockInfo) {
        if (sendPendingIntent(context, info.showIntent)) return
        // Some clock apps (e.g. Samsung Clock) don't always set a usable show intent.
        try {
            context.startActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: Exception) {
        }
        info.showIntent?.creatorPackage?.let { launchPackage(context, it) }
    }

    private fun publishRinging(alert: ClockAlert) {
        val icon = if (alert.isTimer) R.drawable.rounded_timer_24 else R.drawable.rounded_alarm_24
        val title = titleOf(alert)
        val nowMs = System.currentTimeMillis()
        val now = NextAlarm.format(context, nowMs, withPeriod = true)
        // Keep the shown clock time current while it rings.
        ctx?.mainHandler?.postDelayed(recheck, 60_000L - nowMs % 60_000L + 50L)
        val open = {
            if (!sendPendingIntent(context, alert.fullScreenIntent) && !sendPendingIntent(context, alert.contentIntent)) {
                launchPackage(context, alert.packageName)
            }
        }
        publish(
            IslandItem(
                key = ITEM_KEY,
                priority = IslandPriority.ALARM,
                priorityOverride = IslandPriority.TIMER_OVERRIDE,
                placement = CompactPlacement.Dynamic,
                compact = listOf(
                    CompactCell("alarm.icon") { IslandIcon(icon, size = 18.dp, tint = islandAccent()) },
                    CompactCell("alarm.time") { Text(now, style = IslandTextStyles.compact) },
                ),
                line = LineContent(
                    icon = { IslandIcon(icon, tint = islandAccent()) },
                    start = title,
                    end = alert.text ?: now,
                ),
                expanded = ExpandedContent { scope ->
                    RingingExpanded(alert, icon, title, now, scope, open)
                },
                onOpen = open,
                sourcePackage = alert.packageName,
                contentId = alert.key,
            ),
        )
    }

    private fun ringingMacItem(alert: ClockAlert) = MacItem(
        id = "$ITEM_KEY:${alert.key}",
        kind = if (alert.isTimer) MacItemKind.TIMER else MacItemKind.ALARM,
        title = titleOf(alert),
        text = alert.text,
        packageName = alert.packageName,
        ringing = true,
        actions = if (alert.actions.isNotEmpty()) {
            alert.actions.take(3).map { action -> MacAction(action.title) { action.perform(context) } }
        } else {
            listOfNotNull(
                MacAction(context.getString(R.string.island_alarm_snooze)) { ClockAlertDismisser.snooze(context, alert) }.takeIf { !alert.isTimer },
                MacAction(context.getString(R.string.action_stop)) { ClockAlertDismisser.stop(context, alert) },
            )
        },
    )

    private fun titleOf(alert: ClockAlert): String =
        alert.title ?: context.getString(if (alert.isTimer) R.string.island_timer_default else R.string.island_show_alarm_title)

    @Composable
    private fun RingingExpanded(alert: ClockAlert, icon: Int, title: String, time: String, scope: IslandExpandedScope, open: () -> Unit) {
        val spec = scope.spec
        val sidePadding = spec.expandedPadding + spec.expandedCorner * 0.35f
        Box(propagateMinConstraints = true) {
            Column(Modifier.fillMaxWidth().padding(spec.expandedOutset)) {
                Spacer(Modifier.height(spec.expandedTopPadding))
                scope.CameraRow(
                    title = title,
                    start = { IslandIcon(icon, size = 20.dp, tint = islandAccent()) },
                    end = { Text(time, style = IslandTextStyles.title) },
                )
                alert.text?.let {
                    Spacer(Modifier.height(4.dp))
                    MarqueeText(
                        text = it,
                        style = IslandTextStyles.body,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = sidePadding),
                    )
                }
                Spacer(Modifier.height(16.dp))
                val buttons = alert.actions.take(3).map { action ->
                    ConnectedItem({
                        action.perform(context)
                        scope.collapse()
                    }) { ConnectedTextLabel(action.title) }
                }.ifEmpty {
                    listOf(
                        ConnectedItem({
                            open()
                            scope.collapse()
                        }) { ConnectedTextLabel(stringResource(R.string.island_progress_open)) },
                    )
                }
                ConnectedButtonRow(
                    height = 44.dp,
                    modifier = Modifier.padding(horizontal = sidePadding).padding(bottom = spec.expandedBottomPadding),
                    container = Color.White.copy(alpha = 0.2f),
                    items = buttons,
                )
            }
        }
    }

    @Composable
    private fun AlarmExpanded(title: String, time: String, remaining: String, scope: IslandExpandedScope, open: () -> Unit) {
        val spec = scope.spec
        val sidePadding = spec.expandedPadding + spec.expandedCorner * 0.35f
        Box(propagateMinConstraints = true) {
            Column(Modifier.fillMaxWidth().padding(spec.expandedOutset)) {
                Spacer(Modifier.height(spec.expandedTopPadding))
                scope.CameraRow(
                    title = title,
                    start = {
                        IslandIcon(R.drawable.rounded_alarm_24, size = 20.dp, tint = islandAccent())
                    },
                    end = { Text(time, style = IslandTextStyles.title) },
                )
                Spacer(Modifier.height(4.dp))
                MarqueeText(
                    text = remaining,
                    style = IslandTextStyles.body,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = sidePadding),
                )
                Spacer(Modifier.height(16.dp))
                ConnectedButtonRow(
                    height = 44.dp,
                    modifier = Modifier.padding(horizontal = sidePadding).padding(bottom = spec.expandedBottomPadding),
                    container = Color.White.copy(alpha = 0.2f),
                    items = listOf(
                        ConnectedItem({
                            open()
                            scope.collapse()
                        }) { ConnectedTextLabel(stringResource(R.string.island_progress_open)) },
                    ),
                )
            }
        }
    }

    companion object {
        const val ITEM_KEY = "alarm"
        private const val HOUR_MS = 3_600_000L
    }
}

object NextAlarm {
    fun get(context: Context): AlarmManager.AlarmClockInfo? =
        try {
            context.getSystemService(AlarmManager::class.java)?.nextAlarmClock
        } catch (_: Exception) {
            null
        }

    fun within(context: Context, hours: Int): AlarmManager.AlarmClockInfo? {
        val info = get(context) ?: return null
        val delta = info.triggerTime - System.currentTimeMillis()
        return info.takeIf { delta in 0..hours * 3_600_000L }
    }

    fun format(context: Context, millis: Long, withPeriod: Boolean): String {
        return IslandTimeFormat.format(context, SettingsRepository(context), millis, period = withPeriod)
    }
}
