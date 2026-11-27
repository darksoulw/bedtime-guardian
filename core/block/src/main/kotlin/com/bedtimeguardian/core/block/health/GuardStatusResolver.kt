package com.bedtimeguardian.core.block.health

import com.bedtimeguardian.core.model.CapabilityState
import com.bedtimeguardian.core.model.Plan
import com.bedtimeguardian.core.model.PlanState
import com.bedtimeguardian.core.model.PlanStateMachine
import com.bedtimeguardian.core.time.TimeProvider
import com.bedtimeguardian.core.time.TimeWindow

data class GuardStatus(
    val plan: Plan?,
    val capabilities: CapabilityState,
    val effectiveState: PlanState,
    val lockWindow: TimeWindow?,
    val planDayKey: String?,
    val missingCoreCapabilities: List<String>,
) {
    val isLocked: Boolean
        get() = effectiveState == PlanState.LOCKED || effectiveState == PlanState.DEGRADED

    val isDegraded: Boolean
        get() = effectiveState == PlanState.DEGRADED

    val lockBannerText: String?
        get() = if (isDegraded) {
            "当前拦截能力下降：缺少${missingCoreCapabilities.joinToString("、")}"
        } else {
            null
        }
}

/**
 * 把计划、时间与能力状态合成为 UI / 锁定页可消费的统一状态。
 * 锁定页顶部降级提示直接读取 lockBannerText。
 */
class GuardStatusResolver(
    private val stateMachine: PlanStateMachine,
    private val timeProvider: TimeProvider,
) {
    fun resolve(plan: Plan?, capabilities: CapabilityState): GuardStatus {
        val now = timeProvider.now()
        val effectiveState = plan?.let { stateMachine.nextState(it, now, capabilities) }
            ?: PlanState.NONE
        val window = plan?.let { stateMachine.currentLockWindow(it, now) }
        val planDay = plan?.let { stateMachine.planDayKeyInEffect(it, now) }
        val locked = effectiveState == PlanState.LOCKED || effectiveState == PlanState.DEGRADED
        val missing = if (locked) capabilities.coreGaps() else emptyList()

        return GuardStatus(
            plan = plan,
            capabilities = capabilities,
            effectiveState = effectiveState,
            lockWindow = window,
            planDayKey = planDay,
            missingCoreCapabilities = missing,
        )
    }
}
