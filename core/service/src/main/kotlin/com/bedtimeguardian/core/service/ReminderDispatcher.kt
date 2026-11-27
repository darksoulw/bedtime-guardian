package com.bedtimeguardian.core.service

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.bedtimeguardian.core.data.di.AppGraph
import com.bedtimeguardian.core.data.repository.ReminderType
import com.bedtimeguardian.core.model.Plan
import com.bedtimeguardian.core.service.notifications.GuardNotifier
import com.bedtimeguardian.core.service.notifications.NotificationChannels
import com.bedtimeguardian.core.service.reminder.ReminderActionReceiver
import com.bedtimeguardian.core.service.reminder.ReminderActivity
import com.bedtimeguardian.core.time.PlanTimeCalculator
import kotlinx.coroutines.flow.first
import java.time.ZoneId
import java.util.Locale

class ReminderDispatcher(private val context: Context) {

    private val notifier = GuardNotifier(context)

    init {
        NotificationChannels.ensure(context)
    }

    suspend fun dispatch(type: GuardAlarmType, plan: Plan) {
        Log.d("GuardAlarm", "dispatch $type canNotify=${canNotify()}")
        val now = AppGraph.timeProvider.wallClockMillis()
        val nowInstant = AppGraph.timeProvider.now()
        val zone = AppGraph.timeProvider.zoneId()
        val times = AlarmPlanCalculator.compute(plan, nowInstant, zone) ?: return
        val planDay = if (type == GuardAlarmType.END) {
            AlarmPlanCalculator.planDayForEnd(plan, nowInstant, zone)
                ?: PlanTimeCalculator.planDayKey(times.bedtimeAt, zone)
        } else {
            PlanTimeCalculator.planDayKey(times.bedtimeAt, zone)
        }

        when (type) {
            GuardAlarmType.PREVIEW -> sendPreview(plan, planDay, times.previewAt?.toEpochMilli() ?: now, now)
            GuardAlarmType.BEDTIME -> sendBedtime(plan, planDay, times, now)
            GuardAlarmType.FOLLOW_UP_1 -> sendFollowUp(plan, planDay, times, 1, now)
            GuardAlarmType.FOLLOW_UP_2 -> sendFollowUp(plan, planDay, times, 2, now)
            GuardAlarmType.FOLLOW_UP_3 -> sendFollowUp(plan, planDay, times, 3, now)
            GuardAlarmType.END -> sendMorningReport(plan, planDay, now)
            else -> Unit
        }
    }

    private suspend fun sendMorningReport(plan: Plan, planDay: String, now: Long) {
        if (!canNotify()) return
        val session = AppGraph.sessionRepository.latest(planDay) ?: return
        val events = AppGraph.interceptRepository.listBySession(session.id)
        val tampers = AppGraph.tamperRepository.listBetween(session.plannedStart, session.plannedEnd)
        val summary = com.bedtimeguardian.core.block.records.SessionSummaryCalculator.compute(
            planDay = planDay,
            plannedStart = session.plannedStart,
            plannedEnd = session.plannedEnd,
            actualStart = session.actualStart,
            actualEnd = session.actualEnd,
            degraded = session.degraded,
            interruptMinutes = session.interruptMinutes,
            events = events,
            tamperTypes = tampers.map { it.type },
        )
        val title = if (summary.interceptCount == 0) "上次守住了" else "上次冲关 ${summary.interceptCount} 次"
        val body = buildString {
            append(if (summary.interceptCount == 0) "这段时间没有被打破的承诺。" else "本次记录已经生成。")
            if (summary.interruptedMinutes > 0) append(" 守卫中断约 ${summary.interruptedMinutes} 分钟。")
            if (tampers.any { it.type == "clock_tamper" }) append(" 检测到时间异常。")
        }
        notify(NOTIFICATION_MORNING_REPORT, notifier.alert(title, body))
    }

    private suspend fun sendPreview(plan: Plan, planDay: String, scheduledAt: Long, now: Long) {
        if (!canNotify()) {
            suppressed(planDay, GuardAlarmType.PREVIEW, plan)
            return
        }
        val id = AppGraph.reminderRepository.record(planDay, ReminderType.PREVIEW, scheduledAt)
        AppGraph.reminderRepository.markFired(id, now, false)
        val firstApp = plan.managedApps.firstOrNull()?.label.orEmpty()
        val body = "${clock(plan.startMinuteOfDay)} 起锁定 ${plan.managedApps.size} 个应用" +
            if (firstApp.isNotEmpty()) " · 首个：$firstApp" else ""
        notify(NOTIFICATION_PREVIEW, notifier.bedtime("${plan.remindLeadMinutes} 分钟后锁定", body))
    }

    private suspend fun sendBedtime(
        plan: Plan,
        planDay: String,
        times: AlarmTimes,
        now: Long,
    ) {
        if (AppGraph.reminderRepository.listByPlanDay(planDay)
                .any { event ->
                    event.type == ReminderType.BEDTIME.code &&
                        event.firedAt?.let { fired -> now - fired < DEDUP_WINDOW_MS } == true
                }
        ) {
            return
        }
        if (!canNotify()) {
            suppressed(planDay, GuardAlarmType.BEDTIME, plan)
            return
        }
        val id = AppGraph.reminderRepository.record(planDay, ReminderType.BEDTIME, now)
        val fullScreen = fullScreenIntent(id, times.endAt.toEpochMilli())
        AppGraph.reminderRepository.markFired(id, now, fullScreen != null)
        val unlock = times.endAt.atZone(AppGraph.timeProvider.zoneId()).toLocalTime()
            .format(TIME_FORMATTER)
        val notification = notifier.bedtimeRich(
            title = "锁定即将开始",
            text = "距离解锁 $unlock · 受管应用已锁定",
            ackIntent = actionIntent(ReminderActionReceiver.ACTION_ACK, id, NOTIFICATION_BEDTIME),
            dismissIntent = actionIntent(ReminderActionReceiver.ACTION_DISMISS, id, NOTIFICATION_BEDTIME),
            fullScreenIntent = fullScreen,
        )
        notify(NOTIFICATION_BEDTIME, notification)
        Log.d("GuardAlarm", "bedtime notification posted id=$id fullscreen=${fullScreen != null}")
    }

    private suspend fun sendFollowUp(
        plan: Plan,
        planDay: String,
        times: AlarmTimes,
        index: Int,
        now: Long,
    ) {
        if (!canNotify()) {
            suppressed(planDay, GuardAlarmType.entries.first { it.name == "FOLLOW_UP_$index" }, plan)
            return
        }
        if (shouldSkipFollowUps(planDay, times)) return

        val id = AppGraph.reminderRepository.record(planDay, ReminderType.FOLLOW_UP, now)
        AppGraph.reminderRepository.markFired(id, now, false)
        val notificationId = NOTIFICATION_FOLLOW_UP_BASE + index
        notify(
            notificationId,
            notifier.followUp(
                title = "锁定已开始（第 $index 次提醒）",
                text = "受管应用仍处于锁定状态",
                ackIntent = actionIntent(ReminderActionReceiver.ACTION_ACK, id, notificationId),
                dismissIntent = actionIntent(ReminderActionReceiver.ACTION_DISMISS, id, notificationId),
            ),
        )
    }

    private suspend fun shouldSkipFollowUps(planDay: String, times: AlarmTimes): Boolean {
        val events = AppGraph.reminderRepository.listByPlanDay(planDay)
        val acknowledged = events.any { it.type == ReminderType.BEDTIME.code && it.ackAt != null }
        val settings = AppGraph.settingsRepository.settings.first()
        return !com.bedtimeguardian.core.service.reminder.FollowUpPolicy.shouldSend(
            acknowledged = acknowledged,
            appendedFiredCount = AppGraph.reminderRepository.countAppendedFired(planDay),
            lastAppForegroundAt = settings.lastAppForegroundAt,
            bedtimeAtMillis = times.bedtimeAt.toEpochMilli(),
        )
    }

    private suspend fun suppressed(planDay: String, type: GuardAlarmType, plan: Plan) {
        val now = AppGraph.timeProvider.wallClockMillis()
        AppGraph.tamperRepository.record(
            type = "reminder_suppressed",
            detectedAt = now,
            detail = "${type.name} planDay=$planDay",
        )
        if (type == GuardAlarmType.BEDTIME && AppVisibility.isForeground) {
            val unlockAt = AlarmPlanCalculator.compute(
                plan,
                AppGraph.timeProvider.now(),
                AppGraph.timeProvider.zoneId(),
            )?.endAt?.toEpochMilli() ?: (now + 60 * 60_000L)
            context.startActivity(
                ReminderActivity.intent(context, reminderId = 0L, notificationId = 0, unlockAt = unlockAt),
            )
        }
    }

    private fun fullScreenIntent(reminderId: Long, unlockAt: Long): PendingIntent? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (manager?.canUseFullScreenIntent() == false) return null
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        return PendingIntent.getActivity(
            context,
            reminderId.toInt(),
            ReminderActivity.intent(context, reminderId, NOTIFICATION_BEDTIME, unlockAt),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun actionIntent(action: String, reminderId: Long, notificationId: Int): PendingIntent {
        val intent = Intent(context, ReminderActionReceiver::class.java).apply {
            this.action = action
            putExtra(ReminderActionReceiver.EXTRA_REMINDER_ID, reminderId)
            putExtra(ReminderActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        }
        return PendingIntent.getBroadcast(
            context,
            (reminderId.toInt() * 31) + notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun notify(id: Int, notification: android.app.Notification) {
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (e: SecurityException) {
            // 权限在检查后被撤销，保持静默不崩溃
        }
    }

    private fun canNotify(): Boolean {
        val enabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        return enabled && granted
    }

    private fun clock(minuteOfDay: Int): String =
        String.format(Locale.CHINA, "%02d:%02d", minuteOfDay / 60, minuteOfDay % 60)

    companion object {
        const val NOTIFICATION_PREVIEW = 2_003
        const val NOTIFICATION_BEDTIME = 2_001
        const val NOTIFICATION_FOLLOW_UP_BASE = 2_010
        const val NOTIFICATION_MORNING_REPORT = 2_020
        private const val BEFORE_BEDTIME_LOOKBACK_MS = 2 * 60 * 60_000L
        private const val DEDUP_WINDOW_MS = 10 * 60_000L
        private val TIME_FORMATTER = java.time.format.DateTimeFormatter.ofPattern("HH:mm")
    }
}

object AppVisibility {
    @Volatile
    var isForeground: Boolean = false
}
