package com.bedtimeguardian.core.block.plan

import com.bedtimeguardian.core.model.ManagedApp
import com.bedtimeguardian.core.model.Plan
import com.bedtimeguardian.core.model.PlanState
import com.bedtimeguardian.core.model.RepeatMode
import java.time.Instant
import java.time.ZoneId

sealed interface EditDecision {
    data object Allowed : EditDecision
    data object TightenOnly : EditDecision
    data class Denied(val reason: String) : EditDecision
}

/**
 * 计划编辑规则：
 * - 冷静期内只能撤销，或单击「确定」提前结束冷静期；
 * - 冷静期结束后（待生效/锁定中/降级）计划冻结，不可再调整；
 * - 只有“已结束可编辑”状态允许修改。
 *
 * 锁定中仍可“追加受管应用”（只增不减，见 PlanCoordinator.addManagedAppsDuringLock），
 * 那是加严操作，不属于编辑。
 */
object PlanEditPolicy {

    data class Draft(
        val startMinuteOfDay: Int,
        val endMinuteOfDay: Int,
        val remindLeadMinutes: Int,
        val graceMinutes: Int,
        val managedApps: List<ManagedApp>,
        val repeatMode: RepeatMode = RepeatMode.DAILY,
    )

    @Suppress("UNUSED_PARAMETER")
    fun canEdit(
        plan: Plan,
        now: Instant,
        draft: Draft,
        zone: ZoneId,
    ): EditDecision = when (plan.state) {
        PlanState.COOLING ->
            EditDecision.Denied("冷静期中不可调整：可撤销承诺，或点「确定」提前结束冷静期")
        PlanState.PENDING ->
            EditDecision.Denied("冷静期已结束，本次计划不可再调整")
        PlanState.LOCKED, PlanState.DEGRADED ->
            EditDecision.Denied("承诺执行中，本次锁定结束后可调整")
        PlanState.ENDED_EDITABLE, PlanState.NONE ->
            EditDecision.Allowed
    }
}
