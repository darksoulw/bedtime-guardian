package com.bedtimeguardian.core.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.bedtimeguardian.core.model.Plan
import com.bedtimeguardian.core.service.receivers.GuardAlarmReceiver
import com.bedtimeguardian.core.time.PlanTimeCalculator
import com.bedtimeguardian.core.time.TimeProvider
import java.time.Instant
import java.time.ZoneId

enum class GuardAlarmType {
    PRE_START,
    BEDTIME,
    END,
    PREVIEW,
    FOLLOW_UP_1,
    FOLLOW_UP_2,
    FOLLOW_UP_3,
    NEXT_TRANSITION,
}

/**
 * 依据计划注册精确闹钟。精确闹钟不可用时退化为 setAndAllowWhileIdle，
 * 由前台服务内的循环兜底。
 */
class GuardScheduler(
    private val context: Context,
    private val timeProvider: TimeProvider,
) {
    private val alarmManager = context.getSystemService(AlarmManager::class.java)

    /**
     * @param allowRecovery 是否补发 2 分钟内刚过期的提醒。
     * 闹钟投递后的重排必须传 false，否则会自激发（见 AlarmTriggerPolicy）。
     */
    fun scheduleFor(plan: Plan, allowRecovery: Boolean = true) {
        val times = AlarmPlanCalculator.compute(plan, timeProvider.now(), timeProvider.zoneId())

        cancelAll()
        // 单次计划已经结束：只取消旧闹钟，不再排新的。
        if (times == null) return
        schedule(GuardAlarmType.PRE_START, times.preStartAt, allowRecovery)
        schedule(GuardAlarmType.BEDTIME, times.bedtimeAt, allowRecovery)
        schedule(GuardAlarmType.END, times.endAt, allowRecovery)
        times.previewAt?.let { schedule(GuardAlarmType.PREVIEW, it, allowRecovery) }
        val followUpTypes = listOf(
            GuardAlarmType.FOLLOW_UP_1,
            GuardAlarmType.FOLLOW_UP_2,
            GuardAlarmType.FOLLOW_UP_3,
        )
        times.followUpAt.zip(followUpTypes).forEach { (at, type) -> schedule(type, at, allowRecovery) }
    }

    fun scheduleNextTransition(at: Instant?) {
        at ?: return
        schedule(GuardAlarmType.NEXT_TRANSITION, at, allowRecovery = true)
    }

    fun cancelAll() {
        GuardAlarmType.entries.forEach { type ->
            alarmManager?.cancel(pendingIntent(type))
        }
    }

    /**
     * 任务从最近任务划掉后立即补一次唤醒：进程被杀时由该闹钟拉起服务，
     * 把“划掉应用 = 解除拦截”的窗口压到几秒。无类型 extra，接收器只负责启动服务。
     */
    fun scheduleQuickRestart(delayMillis: Long = 3_000L) {
        val am = alarmManager ?: return
        val triggerAt = timeProvider.wallClockMillis() + delayMillis
        val intent = Intent(context, GuardAlarmReceiver::class.java).apply {
            action = GuardAlarmReceiver.ACTION_ALARM
        }
        val pi = PendingIntent.getBroadcast(
            context,
            QUICK_RESTART_REQUEST,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (canScheduleExactAlarms()) {
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                Log.d("GuardAlarm", "quick restart scheduled at $triggerAt")
                return
            } catch (e: SecurityException) {
                Log.e("GuardAlarm", "exact quick restart denied", e)
            }
        }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
    }

    fun canScheduleExactAlarms(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager?.canScheduleExactAlarms() == true
        } else {
            true
        }

    private fun schedule(type: GuardAlarmType, triggerAt: Instant, allowRecovery: Boolean) {
        val now = timeProvider.now()
        val effective =
            AlarmTriggerPolicy.effectiveTrigger(type, triggerAt, now, allowRecovery = allowRecovery)
                ?: return
        val millis = effective.toEpochMilli()
        val intent = pendingIntent(type)
        if (alarmManager == null) return

        if (canScheduleExactAlarms()) {
            try {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, intent)
                Log.d("GuardAlarm", "exact $type at $millis")
                return
            } catch (e: SecurityException) {
                Log.e("GuardAlarm", "exact denied for $type", e)
            }
        }
        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, millis, intent)
        Log.d("GuardAlarm", "inexact $type at $millis")
    }

    /**
     * 服务在 T0 之后才启动时，闹钟重排会把刚过期的就寝/追加提醒直接丢掉。
     * 对 2 分钟内刚过期的提醒补发一次，避免“到点没有提醒”。
     */
    private fun isRecoverable(type: GuardAlarmType): Boolean =
        AlarmTriggerPolicy.isRecoverable(type)

    private fun pendingIntent(type: GuardAlarmType): PendingIntent {
        val intent = Intent(context, GuardAlarmReceiver::class.java).apply {
            action = GuardAlarmReceiver.ACTION_ALARM
            putExtra(GuardAlarmReceiver.EXTRA_ALARM_TYPE, type.name)
        }
        return PendingIntent.getBroadcast(
            context,
            type.ordinal + REQUEST_CODE_BASE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        private const val REQUEST_CODE_BASE = 2_100
        private const val QUICK_RESTART_REQUEST = 2_099
        private const val RECOVERY_GRACE_MS = 120_000L
    }
}
