package com.bedtimeguardian.core.service

import com.bedtimeguardian.core.model.Plan
import com.bedtimeguardian.core.time.PlanTimeCalculator
import java.time.Instant
import java.time.ZoneId

data class AlarmTimes(
    val previewAt: Instant?,
    val preStartAt: Instant,
    val bedtimeAt: Instant,
    val endAt: Instant,
    val followUpAt: List<Instant>,
)

object AlarmPlanCalculator {
    /**
     * END 触发时窗口已经结束（结束时刻为右开），不能再用 windowContaining。
     * 取“最近一个已结束且结束时间在容差内的窗口”所属计划日。
     */
    fun planDayForEnd(
        plan: Plan,
        now: Instant,
        zone: ZoneId,
        toleranceMs: Long = 10 * 60_000L,
    ): String? {
        val today = now.atZone(zone).toLocalDate()
        return listOf(today, today.minusDays(1))
            .map {
                PlanTimeCalculator.windowForDate(
                    date = it,
                    startMinuteOfDay = plan.startMinuteOfDay,
                    endMinuteOfDay = plan.endMinuteOfDay,
                    zone = zone,
                )
            }
            .filter { window ->
                val endedAgo = now.toEpochMilli() - window.end.toEpochMilli()
                endedAgo in 0..toleranceMs
            }
            .maxByOrNull { it.end }
            ?.let { PlanTimeCalculator.planDayKey(it.start, zone) }
    }

    /** 返回本次需要注册的闹钟；单次计划已结束后返回 null（不需要再排闹钟）。 */
    fun compute(plan: Plan, now: Instant, zone: ZoneId): AlarmTimes? {
        val singleDate = plan.singleDateValue
        val currentWindow = PlanTimeCalculator.windowContaining(
            now = now,
            startMinuteOfDay = plan.startMinuteOfDay,
            endMinuteOfDay = plan.endMinuteOfDay,
            zone = zone,
            singleDate = singleDate,
        )
        val start = currentWindow?.start ?: PlanTimeCalculator.nextWindowStartOrNull(
            now = now,
            startMinuteOfDay = plan.startMinuteOfDay,
            endMinuteOfDay = plan.endMinuteOfDay,
            zone = zone,
            singleDate = singleDate,
        ) ?: return null
        val window = currentWindow ?: PlanTimeCalculator.windowForDate(
            date = PlanTimeCalculator.planDayForStart(start, zone),
            startMinuteOfDay = plan.startMinuteOfDay,
            endMinuteOfDay = plan.endMinuteOfDay,
            zone = zone,
        )
        return AlarmTimes(
            previewAt = if (plan.remindLeadMinutes > 0) {
                start.minusSeconds(plan.remindLeadMinutes * 60L)
            } else {
                null
            },
            preStartAt = start.minusSeconds(60L),
            bedtimeAt = start,
            endAt = window.end,
            // 跟进提醒只安排在锁定时段内；短时段（如 5 分钟）不会在解锁后继续打扰。
            followUpAt = listOf(15L, 30L, 45L)
                .map { start.plusSeconds(it * 60L) }
                .filter { it.isBefore(window.end) },
        )
    }
}
