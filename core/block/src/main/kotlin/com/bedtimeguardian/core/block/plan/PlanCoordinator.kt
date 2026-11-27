package com.bedtimeguardian.core.block.plan

import com.bedtimeguardian.core.block.health.GuardStatus
import com.bedtimeguardian.core.block.health.GuardStatusResolver
import com.bedtimeguardian.core.data.repository.PlanRepository
import com.bedtimeguardian.core.data.repository.SessionEndReason
import com.bedtimeguardian.core.data.repository.SessionRepository
import com.bedtimeguardian.core.data.repository.TamperRepository
import com.bedtimeguardian.core.data.snapshot.SnapshotManagedApp
import com.bedtimeguardian.core.data.snapshot.SnapshotPayload
import com.bedtimeguardian.core.data.snapshot.SnapshotRepository
import com.bedtimeguardian.core.model.CapabilityState
import com.bedtimeguardian.core.model.ManagedApp
import com.bedtimeguardian.core.model.Plan
import com.bedtimeguardian.core.model.PlanState
import com.bedtimeguardian.core.model.PlanStateMachine
import com.bedtimeguardian.core.model.RepeatMode
import com.bedtimeguardian.core.time.PlanTimeCalculator
import com.bedtimeguardian.core.time.TimeProvider
import com.bedtimeguardian.core.time.TimeWindow
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

sealed interface CreatePlanResult {
    data class Success(val plan: Plan) : CreatePlanResult
    data class Invalid(val message: String) : CreatePlanResult
    data object ExistingPlan : CreatePlanResult
}

sealed interface SavePlanResult {
    data class Success(val plan: Plan, val tightenOnly: Boolean) : SavePlanResult
    data class Invalid(val message: String) : SavePlanResult
}

sealed interface AddManagedAppsResult {
    data class Success(val plan: Plan) : AddManagedAppsResult
    data class Invalid(val message: String) : AddManagedAppsResult
}

/**
 * 计划生命周期的应用服务：创建、冷静期、冻结、降级、解锁与编辑。
 * 所有状态迁移以 PlanStateMachine 的纯逻辑结果为准，再由本类落库与写快照。
 */
class PlanCoordinator(
    private val planRepository: PlanRepository,
    private val snapshotRepository: SnapshotRepository,
    private val sessionRepository: SessionRepository,
    private val tamperRepository: TamperRepository,
    private val stateMachine: PlanStateMachine,
    private val timeProvider: TimeProvider,
    private val coolingPeriodMillis: Long,
) {
    private val statusResolver = GuardStatusResolver(stateMachine, timeProvider)
    private val zone: ZoneId get() = timeProvider.zoneId()

    suspend fun createPlan(
        startMinuteOfDay: Int,
        endMinuteOfDay: Int,
        remindLeadMinutes: Int,
        graceMinutes: Int,
        apps: List<ManagedApp>,
        repeatMode: RepeatMode = RepeatMode.DAILY,
    ): CreatePlanResult {
        if (!PlanTimeCalculator.isValidLockWindow(startMinuteOfDay, endMinuteOfDay)) {
            return CreatePlanResult.Invalid("开始与结束时间不能相同（最短 1 分钟）")
        }
        if (apps.size !in Plan.MIN_MANAGED_APPS..Plan.MAX_MANAGED_APPS) {
            return CreatePlanResult.Invalid("受管应用需在 1–10 个之间")
        }
        val existing = planRepository.getPlan()
        if (existing != null && existing.state in ACTIVE_STATES) {
            return CreatePlanResult.ExistingPlan
        }

        val now = timeProvider.wallClockMillis()
        val plan = Plan(
            startMinuteOfDay = startMinuteOfDay,
            endMinuteOfDay = endMinuteOfDay,
            remindLeadMinutes = remindLeadMinutes,
            graceMinutes = graceMinutes,
            state = PlanState.COOLING,
            coolingEndAtMillis = now + coolingPeriodMillis,
            createdAtMillis = now,
            updatedAtMillis = now,
            managedApps = apps,
            repeatMode = repeatMode,
            singleDate = singleDateFor(repeatMode, startMinuteOfDay, endMinuteOfDay, now),
        )
        val id = planRepository.saveNewPlan(plan, apps)
        return CreatePlanResult.Success(plan.copy(id = id))
    }

    /**
     * 单次计划的目标日期：开始时刻还没到就算今天，否则算明天（与闹钟的“下一次响铃”一致）。
     * 每天重复返回 null。
     */
    private fun singleDateFor(
        repeatMode: RepeatMode,
        startMinuteOfDay: Int,
        endMinuteOfDay: Int,
        nowMillis: Long,
    ): String? {
        if (repeatMode != RepeatMode.ONCE) return null
        val now = Instant.ofEpochMilli(nowMillis)
        val today = ZonedDateTime.ofInstant(now, zone).toLocalDate()
        val window = PlanTimeCalculator.windowForDate(today, startMinuteOfDay, endMinuteOfDay, zone)
        return (if (window.start.isAfter(now)) today else today.plusDays(1)).toString()
    }

    suspend fun revokeCooling(): Boolean {
        val plan = planRepository.getPlan() ?: return false
        if (plan.state != PlanState.COOLING) return false
        planRepository.deletePlan()
        return true
    }

    suspend fun confirmCoolingEarly(capabilities: CapabilityState): GuardStatus {
        val plan = planRepository.getPlan()
        if (plan != null && plan.state == PlanState.COOLING) {
            planRepository.updateState(
                planId = plan.id,
                state = PlanState.COOLING,
                coolingEndAtMillis = timeProvider.wallClockMillis(),
                nowMillis = timeProvider.wallClockMillis(),
            )
        }
        return refresh(capabilities)
    }

    suspend fun deletePlan(capabilities: CapabilityState): Boolean {
        val plan = planRepository.getPlan() ?: return false
        val effective = stateMachine.nextState(plan, timeProvider.now(), capabilities)
        if (effective != PlanState.ENDED_EDITABLE && effective != PlanState.NONE) return false
        planRepository.deletePlan()
        return true
    }

    /**
     * 锁定期追加受管应用：只允许增加，不允许移除受管应用或修改时段。
     * 当日快照保持冻结不变，拦截判定使用「快照 ∪ 实时计划」，因此追加只会更严。
     */
    suspend fun addManagedAppsDuringLock(
        newApps: List<ManagedApp>,
        capabilities: CapabilityState,
    ): AddManagedAppsResult {
        val plan = planRepository.getPlan()
            ?: return AddManagedAppsResult.Invalid("当前没有计划")
        val effective = stateMachine.nextState(plan, timeProvider.now(), capabilities)
        if (effective != PlanState.LOCKED && effective != PlanState.DEGRADED) {
            return AddManagedAppsResult.Invalid("仅锁定期可以追加受管应用")
        }

        val existing = plan.managedApps.map { it.packageName }.toSet()
        val toAdd = newApps
            .filter { it.packageName !in existing }
            .distinctBy { it.packageName }
        if (toAdd.isEmpty()) return AddManagedAppsResult.Invalid("请选择尚未受管的应用")
        if (existing.size + toAdd.size > Plan.MAX_MANAGED_APPS) {
            return AddManagedAppsResult.Invalid("受管应用最多 ${Plan.MAX_MANAGED_APPS} 个")
        }

        val now = timeProvider.wallClockMillis()
        val stamped = toAdd.map { it.copy(addedAtMillis = now) }
        val inserted = planRepository.addManagedApps(plan.id, stamped, now)
        if (inserted == 0) return AddManagedAppsResult.Invalid("追加失败，请重试")

        // 追加的应用允许超出计划时段：锁定时间以最晚结束时间为准，必要时延长计划结束时刻。
        val end = extendedEndMinute(plan, stamped)
        if (end != plan.endMinuteOfDay) {
            planRepository.updateWindow(plan.id, plan.startMinuteOfDay, end, now)
        }

        return AddManagedAppsResult.Success(
            plan.copy(
                endMinuteOfDay = end,
                managedApps = plan.managedApps + stamped,
            ),
        )
    }

    /**
     * 计算“计划时段 ∪ 新追加应用时段”的最晚结束分钟。
     * 以当前锁定时段所属计划日为基准，跨天时段也能正确比较；开始时间保持不变
     * （锁定已经开始，向过去扩展没有意义，还会让未来几天提前锁定）。
     */
    private fun extendedEndMinute(plan: Plan, apps: List<ManagedApp>): Int {
        val bounded = apps.filter { it.startMinuteOfDay != null && it.endMinuteOfDay != null }
        if (bounded.isEmpty()) return plan.endMinuteOfDay
        val now = timeProvider.now()
        val zone = timeProvider.zoneId()
        val dayKey = PlanTimeCalculator.planDayKeyContaining(
            now = now,
            startMinuteOfDay = plan.startMinuteOfDay,
            endMinuteOfDay = plan.endMinuteOfDay,
            zone = zone,
        ) ?: return plan.endMinuteOfDay
        val date = runCatching { java.time.LocalDate.parse(dayKey) }.getOrNull()
            ?: return plan.endMinuteOfDay

        var end = PlanTimeCalculator.windowForDate(
            date = date,
            startMinuteOfDay = plan.startMinuteOfDay,
            endMinuteOfDay = plan.endMinuteOfDay,
            zone = zone,
        ).end
        bounded.forEach { app ->
            val window = PlanTimeCalculator.windowForDate(
                date = date,
                startMinuteOfDay = app.startMinuteOfDay!!,
                endMinuteOfDay = app.endMinuteOfDay!!,
                zone = zone,
            )
            if (window.end.isAfter(end)) end = window.end
        }
        val endMinute = end.atZone(zone).toLocalTime().let { it.hour * 60 + it.minute }
        // 结束恰好等于开始（24 小时窗口）时保持原时段，避免生成非法窗口。
        return if (endMinute == plan.startMinuteOfDay) plan.endMinuteOfDay else endMinute
    }

    /**
     * 修改某个受管应用的自定义时段（锁定期可用）。
     * 传入 null 表示恢复为跟随整个计划时段。
     */
    suspend fun setAppWindowDuringLock(
        packageName: String,
        startMinuteOfDay: Int?,
        endMinuteOfDay: Int?,
        capabilities: CapabilityState,
    ): AddManagedAppsResult {
        val plan = planRepository.getPlan()
            ?: return AddManagedAppsResult.Invalid("当前没有计划")
        val effective = stateMachine.nextState(plan, timeProvider.now(), capabilities)
        if (effective != PlanState.LOCKED && effective != PlanState.DEGRADED) {
            return AddManagedAppsResult.Invalid("仅锁定期可以修改应用时段")
        }
        if (plan.managedApps.none { it.packageName == packageName }) {
            return AddManagedAppsResult.Invalid("该应用不在受管列表中")
        }
        if ((startMinuteOfDay == null) != (endMinuteOfDay == null)) {
            return AddManagedAppsResult.Invalid("开始与结束时间必须同时设置")
        }
        val candidate = ManagedApp(
            packageName = packageName,
            label = plan.managedApps.first { it.packageName == packageName }.label,
            startMinuteOfDay = startMinuteOfDay,
            endMinuteOfDay = endMinuteOfDay,
        )
        if (!candidate.windowFits(plan)) {
            return AddManagedAppsResult.Invalid("应用时段必须完整包含在计划时段内")
        }
        val now = timeProvider.wallClockMillis()
        planRepository.setManagedAppWindow(
            planId = plan.id,
            packageName = packageName,
            startMinuteOfDay = startMinuteOfDay,
            endMinuteOfDay = endMinuteOfDay,
            nowMillis = now,
        )
        val updated = plan.copy(
            managedApps = plan.managedApps.map {
                if (it.packageName == packageName) {
                    it.copy(startMinuteOfDay = startMinuteOfDay, endMinuteOfDay = endMinuteOfDay)
                } else {
                    it
                }
            },
        )
        return AddManagedAppsResult.Success(updated)
    }

    private fun ManagedApp.windowFits(plan: Plan): Boolean {
        val start = startMinuteOfDay ?: return true
        val end = endMinuteOfDay ?: return true
        return PlanTimeCalculator.isWindowWithin(start, end, plan.startMinuteOfDay, plan.endMinuteOfDay)
    }

    suspend fun saveEditedPlan(
        draft: PlanEditPolicy.Draft,
        capabilities: CapabilityState,
    ): SavePlanResult {
        val plan = planRepository.getPlan() ?: return SavePlanResult.Invalid("没有可编辑的计划")
        if (!PlanTimeCalculator.isValidLockWindow(draft.startMinuteOfDay, draft.endMinuteOfDay)) {
            return SavePlanResult.Invalid("开始与结束时间不能相同（最短 1 分钟）")
        }
        if (draft.managedApps.size !in Plan.MIN_MANAGED_APPS..Plan.MAX_MANAGED_APPS) {
            return SavePlanResult.Invalid("受管应用需在 1–10 个之间")
        }
        val decision = PlanEditPolicy.canEdit(plan, timeProvider.now(), draft, zone)
        when (decision) {
            is EditDecision.Denied -> return SavePlanResult.Invalid(decision.reason)
            else -> Unit
        }

        val now = timeProvider.wallClockMillis()
        val updated = plan.copy(
            startMinuteOfDay = draft.startMinuteOfDay,
            endMinuteOfDay = draft.endMinuteOfDay,
            remindLeadMinutes = draft.remindLeadMinutes,
            graceMinutes = draft.graceMinutes,
            state = PlanState.PENDING,
            coolingEndAtMillis = null,
            updatedAtMillis = now,
            managedApps = draft.managedApps,
            repeatMode = draft.repeatMode,
            singleDate = singleDateFor(
                repeatMode = draft.repeatMode,
                startMinuteOfDay = draft.startMinuteOfDay,
                endMinuteOfDay = draft.endMinuteOfDay,
                nowMillis = now,
            ),
        )
        planRepository.updatePlan(updated, draft.managedApps)
        val status = refresh(capabilities)
        return SavePlanResult.Success(
            plan = status.plan ?: updated,
            tightenOnly = decision == EditDecision.TightenOnly,
        )
    }

    /**
     * 重新计算并落库状态、写快照、开会话、关会话。应在前台打开、闹钟触发、广播与服务周期检查时调用。
     */
    suspend fun refresh(capabilities: CapabilityState): GuardStatus {
        var plan = planRepository.getPlan()
            ?: return statusResolver.resolve(null, capabilities)

        val now = timeProvider.now()
        val nextState = stateMachine.nextState(plan, now, capabilities)
        val window = stateMachine.currentLockWindow(plan, now)
        val planDay = stateMachine.planDayKeyInEffect(plan, now)

        if ((nextState == PlanState.LOCKED || nextState == PlanState.DEGRADED) &&
            planDay != null && window != null
        ) {
            ensureSnapshot(plan, planDay, window, now)
            sessionRepository.openSession(
                planDay = planDay,
                plannedStart = window.start.toEpochMilli(),
                plannedEnd = window.end.toEpochMilli(),
                nowMillis = now.toEpochMilli(),
            )
            if (nextState == PlanState.DEGRADED) {
                sessionRepository.markDegraded(planDay)
            }
        }

        if (nextState == PlanState.ENDED_EDITABLE &&
            (plan.state == PlanState.LOCKED || plan.state == PlanState.DEGRADED)
        ) {
            closeSession(plan, now)
        }

        if (nextState != plan.state) {
            val coolingEnd = if (nextState == PlanState.COOLING) plan.coolingEndAtMillis else null
            planRepository.updateState(
                planId = plan.id,
                state = nextState,
                coolingEndAtMillis = coolingEnd,
                nowMillis = now.toEpochMilli(),
            )
            plan = plan.copy(state = nextState, coolingEndAtMillis = coolingEnd)
        }

        return statusResolver.resolve(plan, capabilities)
    }

    suspend fun nextTransitionAt(): Instant? {
        val plan = planRepository.getPlan() ?: return null
        return stateMachine.nextTransitionAt(plan, timeProvider.now())
    }

    private suspend fun ensureSnapshot(
        plan: Plan,
        planDay: String,
        window: TimeWindow,
        now: Instant,
    ) {
        if (snapshotRepository.exists(planDay)) return
        val payload = SnapshotPayload(
            planDay = planDay,
            planId = plan.id,
            startMinuteOfDay = plan.startMinuteOfDay,
            endMinuteOfDay = plan.endMinuteOfDay,
            remindLeadMinutes = plan.remindLeadMinutes,
            graceMinutes = plan.graceMinutes,
            managedApps = plan.managedApps.map {
                SnapshotManagedApp(
                    packageName = it.packageName,
                    label = it.label,
                    startMinuteOfDay = it.startMinuteOfDay,
                    endMinuteOfDay = it.endMinuteOfDay,
                )
            },
            frozenAtMillis = now.toEpochMilli(),
            lateFreeze = false,
        )
        try {
            val late = now.isAfter(window.start.plusSeconds(60))
            if (late) snapshotRepository.freezeLate(payload) else snapshotRepository.freeze(payload)
        } catch (t: Throwable) {
            // 快照不可用时保持封锁，记录事件供次日查看；不静默放行。
            tamperRepository.record(
                type = "snapshot_signing_unavailable",
                detectedAt = now.toEpochMilli(),
                detail = t.message ?: t::class.java.simpleName,
            )
        }
    }

    private suspend fun closeSession(plan: Plan, now: Instant) {
        val window = mostRecentWindowBefore(plan, now) ?: return
        val planDay = PlanTimeCalculator.planDayKey(window.start, zone)
        val endedMinutesAgo = (now.toEpochMilli() - window.end.toEpochMilli()) / 60_000L
        val reason = if (endedMinutesAgo > 2) SessionEndReason.RECOVERED else SessionEndReason.NATURAL
        val session = sessionRepository.latest(planDay)
        sessionRepository.closeSession(
            planDay = planDay,
            actualEnd = window.end.toEpochMilli(),
            reason = reason,
            interruptMinutes = 0,
            degraded = session?.degraded ?: false,
        )
    }

    private fun mostRecentWindowBefore(plan: Plan, now: Instant): TimeWindow? {
        val single = PlanTimeCalculator.singleWindow(
            singleDate = plan.singleDateValue,
            startMinuteOfDay = plan.startMinuteOfDay,
            endMinuteOfDay = plan.endMinuteOfDay,
            zone = zone,
        )
        if (single != null) {
            return single.takeIf { !it.end.isAfter(now) }
        }
        val today = ZonedDateTime.ofInstant(now, zone).toLocalDate()
        return listOf(today, today.minusDays(1))
            .map {
                PlanTimeCalculator.windowForDate(
                    date = it,
                    startMinuteOfDay = plan.startMinuteOfDay,
                    endMinuteOfDay = plan.endMinuteOfDay,
                    zone = zone,
                )
            }
            .filter { !it.end.isAfter(now) }
            .maxByOrNull { it.end }
    }

    private companion object {
        val ACTIVE_STATES = setOf(
            PlanState.COOLING,
            PlanState.PENDING,
            PlanState.LOCKED,
            PlanState.DEGRADED,
        )
    }
}
