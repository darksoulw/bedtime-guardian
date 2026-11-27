package com.bedtimeguardian.core.model

import com.bedtimeguardian.core.time.ManualTimeProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class PlanStateMachineTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val timeProvider = ManualTimeProvider(zone = zone)
    private val machine = PlanStateMachine(timeProvider)

    private fun at(date: String, hour: Int, minute: Int, second: Int = 0): Instant =
        LocalDateTime.of(LocalDate.parse(date), LocalTime.of(hour, minute, second))
            .atZone(zone)
            .toInstant()

    private fun millis(instant: Instant): Long = instant.toEpochMilli()

    private fun plan(
        state: PlanState,
        coolingEnd: Instant? = null,
        start: Int = 23 * 60 + 30,
        end: Int = 7 * 60,
    ) = Plan(
        id = 1,
        startMinuteOfDay = start,
        endMinuteOfDay = end,
        state = state,
        coolingEndAtMillis = coolingEnd?.let(::millis),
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
    fun `none stays none`() {
        assertEquals(
            PlanState.NONE,
            machine.nextState(plan(PlanState.NONE), at("2026-11-24", 12, 0), healthy()),
        )
    }

    @Test
    fun `cooling before end stays cooling`() {
        val p = plan(PlanState.COOLING, coolingEnd = at("2026-11-24", 22, 10))
        assertEquals(
            PlanState.COOLING,
            machine.nextState(p, at("2026-11-24", 22, 0), healthy()),
        )
    }

    @Test
    fun `cooling end outside window becomes pending`() {
        val p = plan(PlanState.COOLING, coolingEnd = at("2026-11-24", 22, 10))
        assertEquals(
            PlanState.PENDING,
            machine.nextState(p, at("2026-11-24", 22, 10), healthy()),
        )
    }

    @Test
    fun `cooling end inside window becomes locked`() {
        val p = plan(PlanState.COOLING, coolingEnd = at("2026-11-24", 23, 31))
        assertEquals(
            PlanState.LOCKED,
            machine.nextState(p, at("2026-11-24", 23, 31), healthy()),
        )
    }

    @Test
    fun `pending becomes locked at start`() {
        val p = plan(PlanState.PENDING)
        assertEquals(
            PlanState.LOCKED,
            machine.nextState(p, at("2026-11-24", 23, 30), healthy()),
        )
        assertEquals(
            PlanState.PENDING,
            machine.nextState(p, at("2026-11-24", 23, 29, 59), healthy()),
        )
    }

    @Test
    fun `locked survives midnight and ends at window end`() {
        val p = plan(PlanState.LOCKED)
        assertEquals(
            PlanState.LOCKED,
            machine.nextState(p, at("2026-11-25", 0, 30), healthy()),
        )
        assertEquals(
            PlanState.LOCKED,
            machine.nextState(p, at("2026-11-25", 6, 59, 59), healthy()),
        )
        assertEquals(
            PlanState.ENDED_EDITABLE,
            machine.nextState(p, at("2026-11-25", 7, 0), healthy()),
        )
    }

    @Test
    fun `locked degrades when a core capability is missing and restores`() {
        val p = plan(PlanState.LOCKED)
        val missingUsage = healthy().copy(usageAccess = CapabilityValue.MISSING)
        assertEquals(
            PlanState.DEGRADED,
            machine.nextState(p, at("2026-11-25", 0, 30), missingUsage),
        )

        val degraded = plan(PlanState.DEGRADED)
        assertEquals(
            PlanState.LOCKED,
            machine.nextState(degraded, at("2026-11-25", 0, 30), healthy()),
        )
    }

    @Test
    fun `degraded ends at window end`() {
        val p = plan(PlanState.DEGRADED)
        assertEquals(
            PlanState.ENDED_EDITABLE,
            machine.nextState(p, at("2026-11-25", 7, 0), healthy()),
        )
    }

    @Test
    fun `ended becomes locked again at next start`() {
        val p = plan(PlanState.ENDED_EDITABLE)
        assertEquals(
            PlanState.ENDED_EDITABLE,
            machine.nextState(p, at("2026-11-25", 22, 0), healthy()),
        )
        assertEquals(
            PlanState.LOCKED,
            machine.nextState(p, at("2026-11-25", 23, 30), healthy()),
        )
    }

    @Test
    fun `invalid transitions are impossible`() {
        val locked = plan(PlanState.LOCKED)
        val results = listOf(
            at("2026-11-24", 22, 0),
            at("2026-11-25", 0, 30),
            at("2026-11-25", 7, 0),
        ).map { machine.nextState(locked, it, healthy()) }

        assertEquals(listOf(PlanState.ENDED_EDITABLE, PlanState.LOCKED, PlanState.ENDED_EDITABLE), results)
        assertEquals(false, results.any { it == PlanState.PENDING || it == PlanState.NONE || it == PlanState.COOLING })
    }

    @Test
    fun `next transition times`() {
        assertEquals(
            at("2026-11-24", 23, 30),
            machine.nextTransitionAt(plan(PlanState.PENDING), at("2026-11-24", 22, 0)),
        )
        assertEquals(
            at("2026-11-25", 7, 0),
            machine.nextTransitionAt(plan(PlanState.LOCKED), at("2026-11-25", 0, 30)),
        )
        assertEquals(
            at("2026-11-24", 22, 10),
            machine.nextTransitionAt(
                plan(PlanState.COOLING, coolingEnd = at("2026-11-24", 22, 10)),
                at("2026-11-24", 22, 0),
            ),
        )
        assertEquals(
            at("2026-11-25", 23, 30),
            machine.nextTransitionAt(plan(PlanState.ENDED_EDITABLE), at("2026-11-25", 8, 0)),
        )
    }

    @Test
    fun `plan day in effect follows window start day`() {
        val p = plan(PlanState.LOCKED)
        assertEquals("2026-11-24", machine.planDayKeyInEffect(p, at("2026-11-25", 0, 30)))
        assertEquals("2026-11-24", machine.planDayKeyInEffect(p, at("2026-11-24", 23, 30)))
        assertEquals(null, machine.planDayKeyInEffect(p, at("2026-11-25", 8, 0)))
    }
}
