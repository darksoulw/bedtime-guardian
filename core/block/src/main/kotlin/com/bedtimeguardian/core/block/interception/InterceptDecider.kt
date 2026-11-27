package com.bedtimeguardian.core.block.interception

import com.bedtimeguardian.core.block.detection.ForegroundEvent
import com.bedtimeguardian.core.data.repository.InterceptAction
import com.bedtimeguardian.core.data.repository.InterceptRepository
import com.bedtimeguardian.core.data.repository.SessionRepository
import com.bedtimeguardian.core.data.snapshot.SnapshotManagedApp
import com.bedtimeguardian.core.data.snapshot.SnapshotPayload
import com.bedtimeguardian.core.data.snapshot.SnapshotRepository
import com.bedtimeguardian.core.data.snapshot.SnapshotSigningUnavailableException
import com.bedtimeguardian.core.data.snapshot.SnapshotTamperedException
import com.bedtimeguardian.core.model.CapabilityState
import com.bedtimeguardian.core.model.InterceptDedupe
import com.bedtimeguardian.core.model.ManagedApp
import com.bedtimeguardian.core.time.PlanTimeCalculator
import com.bedtimeguardian.core.time.TimeProvider
import com.bedtimeguardian.core.time.TimeWindow
import java.time.Instant

sealed interface InterceptDecision {
    data class Show(
        val event: ForegroundEvent,
        val showExitCountdown: Boolean,
        val countAttempt: Boolean,
        val graceMinutes: Int,
        val snapshot: SnapshotPayload,
    ) : InterceptDecision

    data class Degraded(
        val event: ForegroundEvent,
        val reason: String,
    ) : InterceptDecision

    data class Ignore(
        val event: ForegroundEvent,
        val hideOverlay: Boolean,
    ) : InterceptDecision
}

/**
 * 拦截裁决：读当日快照，依次判断受管（含锁定期追加）、宽限期与覆盖能力。
 * 产品调整后不再有白名单与临时放行，受管应用没有任何应用级出口。
 * 快照校验失败时 fail-closed，返回降级而不是放行。
 */
class InterceptDecider(
    private val snapshotRepository: SnapshotRepository,
    private val sessionRepository: SessionRepository,
    private val interceptRepository: InterceptRepository,
    private val dedupe: InterceptDedupe,
    private val timeProvider: TimeProvider,
) {
    suspend fun decide(
        event: ForegroundEvent,
        planDay: String,
        lockWindow: TimeWindow?,
        capabilities: CapabilityState,
        /**
         * 锁定期追加/修改的受管应用（来自实时计划）。
         * 快照冻结后不再改写，判定时以实时计划的配置覆盖快照，保证窗口调整立即生效。
         */
        extraManagedApps: List<ManagedApp> = emptyList(),
    ): InterceptDecision {
        val snapshot = try {
            snapshotRepository.load(planDay)
        } catch (e: SnapshotTamperedException) {
            return InterceptDecision.Degraded(event, "快照校验失败")
        } catch (e: SnapshotSigningUnavailableException) {
            return InterceptDecision.Degraded(event, "签名密钥不可用")
        } ?: return InterceptDecision.Degraded(event, "当日快照缺失")

        val snapshotApp = snapshot.appFor(event.packageName)
        val liveApp = extraManagedApps.firstOrNull { it.packageName == event.packageName }
        if (snapshotApp == null && liveApp == null) {
            return InterceptDecision.Ignore(event, hideOverlay = true)
        }

        // 应用可以配置自己的子时段；实时计划中的配置优先于当日快照。
        val minuteOfDay = Instant.ofEpochMilli(event.timestampMillis)
            .atZone(timeProvider.zoneId())
            .let { it.hour * 60 + it.minute }
        val activeNow = when {
            liveApp != null -> liveApp.isActiveAt(minuteOfDay)
            snapshotApp != null -> snapshotApp.isActiveAt(minuteOfDay)
            else -> false
        }
        if (!activeNow) {
            return InterceptDecision.Ignore(event, hideOverlay = true)
        }

        // 锁定时段开始后的宽限期：期间不遮挡，到期后进入正常拦截。
        val now = timeProvider.wallClockMillis()
        val windowStart = lockWindow?.start?.toEpochMilli()
        if (windowStart != null && snapshot.graceMinutes > 0) {
            val graceEnd = windowStart + snapshot.graceMinutes.coerceAtMost(10) * 60_000L
            if (now < graceEnd) {
                return InterceptDecision.Ignore(event, hideOverlay = true)
            }
        }

        if (!capabilities.canCover) {
            return InterceptDecision.Degraded(event, "悬浮窗权限缺失")
        }

        val session = sessionRepository.latest(planDay)
        val priorBlocked = session?.let { s ->
            interceptRepository.listBySession(s.id).any { it.action == InterceptAction.BLOCKED.code }
        } ?: false

        return InterceptDecision.Show(
            event = event,
            showExitCountdown = snapshot.graceMinutes > 0 && !priorBlocked,
            countAttempt = dedupe.shouldCount(event.packageName, event.timestampMillis),
            graceMinutes = snapshot.graceMinutes,
            snapshot = snapshot,
        )
    }
}

private fun ManagedApp.isActiveAt(minuteOfDay: Int): Boolean {
    val start = startMinuteOfDay ?: return true
    val end = endMinuteOfDay ?: return true
    return PlanTimeCalculator.minuteInWindow(minuteOfDay, start, end)
}

private fun SnapshotManagedApp.isActiveAt(minuteOfDay: Int): Boolean {
    val start = startMinuteOfDay ?: return true
    val end = endMinuteOfDay ?: return true
    return PlanTimeCalculator.minuteInWindow(minuteOfDay, start, end)
}
