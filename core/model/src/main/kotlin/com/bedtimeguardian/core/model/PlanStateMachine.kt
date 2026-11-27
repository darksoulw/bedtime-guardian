package com.bedtimeguardian.core.model

import com.bedtimeguardian.core.time.PlanTimeCalculator
import com.bedtimeguardian.core.time.TimeProvider
import com.bedtimeguardian.core.time.TimeWindow
import java.time.Instant

/**
 * 计划状态机（纯逻辑）。只负责根据计划、当前时间与能力状态推导目标状态与下一迁移时刻，
 * 不读写数据库、不启动服务。落库由 PlanRepository 根据本类结果完成。
 */
class PlanStateMachine(private val timeProvider: TimeProvider) {

    fun nextState(plan: Plan, now: Instant, capabilities: CapabilityState): PlanState {
        if (plan.state == PlanState.NONE) return PlanState.NONE
        val window = windowContaining(plan, now)
        return when (plan.state) {
            PlanState.COOLING -> {
                val coolingEnd = plan.coolingEndAtMillis?.let(Instant::ofEpochMilli)
                when {
                    coolingEnd == null || now.isBefore(coolingEnd) -> PlanState.COOLING
                    window != null -> PlanState.LOCKED
                    else -> PlanState.PENDING
                }
            }

            PlanState.PENDING -> when {
                window != null -> PlanState.LOCKED
                // 单次计划的目标时段已经过去（例如没等到它生效），直接进入已结束。
                plan.isSingleRun && singleWindowEnded(plan, now) -> PlanState.ENDED_EDITABLE
                else -> PlanState.PENDING
            }

            PlanState.LOCKED -> when {
                window == null -> PlanState.ENDED_EDITABLE
                capabilities.hasCoreGap() -> PlanState.DEGRADED
                else -> PlanState.LOCKED
            }

            PlanState.DEGRADED -> when {
                window == null -> PlanState.ENDED_EDITABLE
                capabilities.hasCoreGap() -> PlanState.DEGRADED
                else -> PlanState.LOCKED
            }

            PlanState.ENDED_EDITABLE ->
                if (window != null) PlanState.LOCKED else PlanState.ENDED_EDITABLE

            PlanState.NONE -> PlanState.NONE
        }
    }

    /** 当前处于锁定中时返回包含 now 的窗口；其他状态返回 null。 */
    fun currentLockWindow(plan: Plan, now: Instant): TimeWindow? =
        windowContaining(plan, now)

    /** 当前生效的锁定时段所属计划日；不在窗口内返回 null。 */
    fun planDayKeyInEffect(plan: Plan, now: Instant): String? =
        PlanTimeCalculator.planDayKeyContaining(
            now = now,
            startMinuteOfDay = plan.startMinuteOfDay,
            endMinuteOfDay = plan.endMinuteOfDay,
            zone = timeProvider.zoneId(),
            singleDate = plan.singleDateValue,
        )

    /** 下一次需要重新计算状态的时刻。返回 now 表示应立即重新评估。 */
    fun nextTransitionAt(plan: Plan, now: Instant): Instant? = when (plan.state) {
        PlanState.NONE -> null
        PlanState.COOLING ->
            plan.coolingEndAtMillis
                ?.let(Instant::ofEpochMilli)
                ?.takeIf { it.isAfter(now) }
                ?: now

        PlanState.PENDING -> PlanTimeCalculator.nextWindowStartOrNull(
            now = now,
            startMinuteOfDay = plan.startMinuteOfDay,
            endMinuteOfDay = plan.endMinuteOfDay,
            zone = timeProvider.zoneId(),
            singleDate = plan.singleDateValue,
        )

        PlanState.LOCKED, PlanState.DEGRADED ->
            windowContaining(plan, now)?.end ?: now

        PlanState.ENDED_EDITABLE ->
            // 单次计划结束后不会再自动开始，也就不需要下一次迁移。
            if (plan.isSingleRun) {
                null
            } else {
                PlanTimeCalculator.nextWindowStart(
                    now = now,
                    startMinuteOfDay = plan.startMinuteOfDay,
                    endMinuteOfDay = plan.endMinuteOfDay,
                    zone = timeProvider.zoneId(),
                )
            }
    }

    private fun windowContaining(plan: Plan, now: Instant): TimeWindow? =
        PlanTimeCalculator.windowContaining(
            now = now,
            startMinuteOfDay = plan.startMinuteOfDay,
            endMinuteOfDay = plan.endMinuteOfDay,
            zone = timeProvider.zoneId(),
            singleDate = plan.singleDateValue,
        )

    /** 单次计划的目标窗口是否已经结束（不再生效）。 */
    private fun singleWindowEnded(plan: Plan, now: Instant): Boolean =
        PlanTimeCalculator.singleWindow(
            singleDate = plan.singleDateValue,
            startMinuteOfDay = plan.startMinuteOfDay,
            endMinuteOfDay = plan.endMinuteOfDay,
            zone = timeProvider.zoneId(),
        )?.let { !now.isBefore(it.end) } ?: false
}
