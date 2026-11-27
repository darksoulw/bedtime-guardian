package com.bedtimeguardian.core.block

import com.bedtimeguardian.core.block.health.GuardStatusResolver
import com.bedtimeguardian.core.model.CapabilityState
import com.bedtimeguardian.core.model.CapabilityValue
import com.bedtimeguardian.core.model.Plan
import com.bedtimeguardian.core.model.PlanState
import com.bedtimeguardian.core.model.PlanStateMachine
import com.bedtimeguardian.core.time.ManualTimeProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class GuardStatusResolverTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val timeProvider = ManualTimeProvider(zone = zone)
    private val resolver = GuardStatusResolver(PlanStateMachine(timeProvider), timeProvider)

    private fun at(date: String, hour: Int, minute: Int): Instant =
        LocalDateTime.of(LocalDate.parse(date), LocalTime.of(hour, minute)).atZone(zone).toInstant()

    private fun setNow(date: String, hour: Int, minute: Int) {
        timeProvider.wallMillis = at(date, hour, minute).toEpochMilli()
    }

    private fun plan(state: PlanState = PlanState.PENDING) = Plan(
        id = 1,
        startMinuteOfDay = 23 * 60 + 30,
        endMinuteOfDay = 7 * 60,
        state = state,
    )

    private fun healthy() = CapabilityState(
        usageAccess = CapabilityValue.OK,
        overlay = CapabilityValue.OK,
        notifications = CapabilityValue.OK,
        exactAlarm = CapabilityValue.OK,
        batteryOptimization = CapabilityValue.OK,
        accessibility = CapabilityValue.OK,
    )

    @Test
    fun `locked plan with all capabilities has no banner`() {
        setNow("2026-11-24", 23, 40)
        val status = resolver.resolve(plan(), healthy())

        assertEquals(PlanState.LOCKED, status.effectiveState)
        assertTrue(status.isLocked)
        assertEquals(emptyList<String>(), status.missingCoreCapabilities)
        assertNull(status.lockBannerText)
    }

    @Test
    fun `missing usage access degrades and exposes banner`() {
        setNow("2026-11-25", 0, 30)
        val caps = healthy().copy(usageAccess = CapabilityValue.MISSING)
        val status = resolver.resolve(plan(PlanState.LOCKED), caps)

        assertEquals(PlanState.DEGRADED, status.effectiveState)
        assertTrue(status.isDegraded)
        assertEquals(listOf("使用情况访问"), status.missingCoreCapabilities)
        assertEquals("当前拦截能力下降：缺少使用情况访问", status.lockBannerText)
    }

    @Test
    fun `restoring capability returns to locked`() {
        setNow("2026-11-25", 0, 30)
        val status = resolver.resolve(plan(PlanState.DEGRADED), healthy())

        assertEquals(PlanState.LOCKED, status.effectiveState)
        assertNull(status.lockBannerText)
    }

    @Test
    fun `advisory capability does not degrade`() {
        setNow("2026-11-25", 0, 30)
        val caps = healthy().copy(accessibility = CapabilityValue.MISSING)
        val status = resolver.resolve(plan(PlanState.LOCKED), caps)

        assertEquals(PlanState.LOCKED, status.effectiveState)
        assertNull(status.lockBannerText)
    }

    @Test
    fun `no plan yields none state`() {
        setNow("2026-11-25", 0, 30)
        val status = resolver.resolve(null, healthy())

        assertEquals(PlanState.NONE, status.effectiveState)
        assertNull(status.lockWindow)
        assertNull(status.planDayKey)
    }
}
