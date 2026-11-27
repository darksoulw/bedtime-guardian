package com.bedtimeguardian.core.block

import com.bedtimeguardian.core.block.plan.EditDecision
import com.bedtimeguardian.core.block.plan.PlanEditPolicy
import com.bedtimeguardian.core.model.ManagedApp
import com.bedtimeguardian.core.model.Plan
import com.bedtimeguardian.core.model.PlanState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class PlanEditPolicyTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun at(date: String, hour: Int, minute: Int): Instant =
        LocalDateTime.of(LocalDate.parse(date), LocalTime.of(hour, minute)).atZone(zone).toInstant()

    private fun plan(state: PlanState, apps: List<String> = listOf("a", "b")) = Plan(
        id = 1,
        startMinuteOfDay = 23 * 60 + 30,
        endMinuteOfDay = 7 * 60,
        remindLeadMinutes = 30,
        graceMinutes = 5,
        state = state,
        coolingEndAtMillis = if (state == PlanState.COOLING) 1_000L else null,
        managedApps = apps.map { ManagedApp(it, it) },
    )

    private fun draft(
        start: Int = 23 * 60 + 30,
        end: Int = 7 * 60,
        lead: Int = 30,
        grace: Int = 5,
        apps: List<String> = listOf("a", "b"),
    ) = PlanEditPolicy.Draft(
        startMinuteOfDay = start,
        endMinuteOfDay = end,
        remindLeadMinutes = lead,
        graceMinutes = grace,
        managedApps = apps.map { ManagedApp(it, it) },
    )

    @Test
    fun `cooling locked and degraded plans cannot be edited`() {
        listOf(PlanState.COOLING, PlanState.LOCKED, PlanState.DEGRADED).forEach { state ->
            assertTrue(
                PlanEditPolicy.canEdit(plan(state), at("2026-11-24", 22, 0), draft(), zone)
                    is EditDecision.Denied,
            )
        }
    }

    @Test
    fun `pending plan is frozen after cooling`() {
        assertTrue(
            PlanEditPolicy.canEdit(
                plan(PlanState.PENDING),
                at("2026-11-24", 22, 0),
                draft(apps = listOf("a")),
                zone,
            ) is EditDecision.Denied,
        )
        assertTrue(
            PlanEditPolicy.canEdit(
                plan(PlanState.PENDING),
                at("2026-11-24", 23, 25),
                draft(end = 7 * 60 + 30),
                zone,
            ) is EditDecision.Denied,
        )
    }

    @Test
    fun `ended plan can be edited freely`() {
        assertEquals(
            EditDecision.Allowed,
            PlanEditPolicy.canEdit(plan(PlanState.ENDED_EDITABLE), at("2026-11-25", 8, 0), draft(), zone),
        )
    }
}
