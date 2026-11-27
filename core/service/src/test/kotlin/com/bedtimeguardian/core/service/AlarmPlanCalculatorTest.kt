package com.bedtimeguardian.core.service

import com.bedtimeguardian.core.model.Plan
import com.bedtimeguardian.core.model.PlanState
import com.bedtimeguardian.core.model.RepeatMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class AlarmPlanCalculatorTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun at(date: String, hour: Int, minute: Int): Instant =
        LocalDateTime.of(LocalDate.parse(date), LocalTime.of(hour, minute)).atZone(zone).toInstant()

    private fun plan(lead: Int = 30) = Plan(
        id = 1,
        startMinuteOfDay = 23 * 60 + 30,
        endMinuteOfDay = 7 * 60,
        remindLeadMinutes = lead,
        state = PlanState.PENDING,
    )

    private fun compute(plan: Plan, now: Instant): AlarmTimes =
        requireNotNull(AlarmPlanCalculator.compute(plan, now, zone))

    @Test
    fun `plan day for end uses the window that just ended`() {
        assertEquals(
            "2026-11-24",
            AlarmPlanCalculator.planDayForEnd(plan(), at("2026-11-25", 7, 0), zone),
        )
        assertEquals(
            "2026-11-24",
            AlarmPlanCalculator.planDayForEnd(plan(), at("2026-11-25", 7, 5), zone),
        )
        assertNull(AlarmPlanCalculator.planDayForEnd(plan(), at("2026-11-25", 7, 30), zone))
        assertNull(AlarmPlanCalculator.planDayForEnd(plan(), at("2026-11-25", 6, 30), zone))
    }

    @Test
    fun `plan day for end before midnight`() {
        val dayPlan = plan().copy(startMinuteOfDay = 13 * 60, endMinuteOfDay = 14 * 60)
        assertEquals(
            "2026-11-25",
            AlarmPlanCalculator.planDayForEnd(dayPlan, at("2026-11-25", 14, 0), zone),
        )
        assertNull(AlarmPlanCalculator.planDayForEnd(dayPlan, at("2026-11-25", 12, 0), zone))
    }

    @Test
    fun `schedules preview prestart bedtime end and follow ups`() {
        val times = compute(plan(), at("2026-11-24", 22, 0))

        assertEquals(at("2026-11-24", 23, 0), times.previewAt)
        assertEquals(at("2026-11-24", 23, 29), times.preStartAt)
        assertEquals(at("2026-11-24", 23, 30), times.bedtimeAt)
        assertEquals(at("2026-11-25", 7, 0), times.endAt)
        assertEquals(
            listOf(
                at("2026-11-24", 23, 45),
                at("2026-11-25", 0, 0),
                at("2026-11-25", 0, 15),
            ),
            times.followUpAt,
        )
    }

    @Test
    fun `short window schedules no follow ups beyond end`() {
        val shortPlan = Plan(
            startMinuteOfDay = 18 * 60 + 28,
            endMinuteOfDay = 18 * 60 + 33,
            remindLeadMinutes = 0,
            graceMinutes = 0,
            state = PlanState.PENDING,
        )
        val times = compute(shortPlan, at("2026-11-24", 17, 0))

        assertEquals(at("2026-11-24", 18, 33), times.endAt)
        assertTrue(times.followUpAt.none { !it.isBefore(times.endAt) })
    }

    @Test
    fun `no preview when lead is zero`() {
        val times = compute(plan(lead = 0), at("2026-11-24", 22, 0))
        assertNull(times.previewAt)
    }

    @Test
    fun `inside window keeps current window alarms`() {
        val times = compute(plan(), at("2026-11-24", 23, 40))

        assertEquals(at("2026-11-24", 23, 30), times.bedtimeAt)
        assertEquals(at("2026-11-25", 7, 0), times.endAt)
        assertEquals(at("2026-11-25", 0, 15), times.followUpAt.last())
    }

    @Test
    fun `after midnight before end keeps current window`() {
        val times = compute(plan(), at("2026-11-25", 0, 30))

        assertEquals(at("2026-11-24", 23, 30), times.bedtimeAt)
        assertEquals(at("2026-11-25", 7, 0), times.endAt)
    }

    @Test
    fun `single run plan schedules only its own date`() {
        val once = plan().copy(repeatMode = RepeatMode.ONCE, singleDate = "2026-11-24")

        val times = compute(once, at("2026-11-24", 22, 0))
        assertEquals(at("2026-11-24", 23, 30), times.bedtimeAt)
        assertEquals(at("2026-11-25", 7, 0), times.endAt)

        // 目标日结束后不再排下一次闹钟。
        assertNull(AlarmPlanCalculator.compute(once, at("2026-11-25", 8, 0), zone))
    }

    @Test
    fun `after end schedules next day`() {
        val times = compute(plan(), at("2026-11-25", 8, 0))

        assertEquals(at("2026-11-25", 23, 30), times.bedtimeAt)
        assertEquals(at("2026-11-26", 7, 0), times.endAt)
    }
}
