package com.bedtimeguardian.core.time

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class PlanTimeCalculatorTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun at(date: String, hour: Int, minute: Int, second: Int = 0): Instant =
        LocalDateTime.of(LocalDate.parse(date), java.time.LocalTime.of(hour, minute, second))
            .atZone(zone)
            .toInstant()

    @Test
    fun `duration handles cross day and equal times`() {
        assertEquals(450, PlanTimeCalculator.durationMinutes(23 * 60 + 30, 7 * 60))
        assertEquals(450, PlanTimeCalculator.durationMinutes(0, 7 * 60 + 30))
        assertEquals(60, PlanTimeCalculator.durationMinutes(23 * 60 + 30, 30))
        assertEquals(0, PlanTimeCalculator.durationMinutes(23 * 60 + 30, 23 * 60 + 30))
        assertTrue(PlanTimeCalculator.isValidLockWindow(23 * 60 + 30, 30))
        assertTrue(PlanTimeCalculator.isValidLockWindow(18 * 60, 18 * 60 + 5))
        assertFalse(PlanTimeCalculator.isValidLockWindow(23 * 60 + 30, 23 * 60 + 30))
    }

    @Test
    fun `minute in window handles normal and cross day ranges`() {
        assertTrue(PlanTimeCalculator.minuteInWindow(10 * 60, 9 * 60, 11 * 60))
        assertFalse(PlanTimeCalculator.minuteInWindow(12 * 60, 9 * 60, 11 * 60))
        assertTrue(PlanTimeCalculator.minuteInWindow(23 * 60 + 30, 23 * 60, 1 * 60))
        assertFalse(PlanTimeCalculator.minuteInWindow(2 * 60, 23 * 60, 1 * 60))
        assertTrue(PlanTimeCalculator.isWindowWithin(10 * 60, 11 * 60, 9 * 60, 12 * 60))
        assertFalse(PlanTimeCalculator.isWindowWithin(8 * 60, 10 * 60, 9 * 60, 12 * 60))
    }

    @Test
    fun `window spans into next day`() {
        val window = PlanTimeCalculator.windowForDate(
            date = LocalDate.parse("2026-11-24"),
            startMinuteOfDay = 23 * 60 + 30,
            endMinuteOfDay = 7 * 60,
            zone = zone,
        )
        assertEquals(at("2026-11-24", 23, 30), window.start)
        assertEquals(at("2026-11-25", 7, 0), window.end)
        assertEquals(450, window.durationMinutes)
    }

    @Test
    fun `boundaries are start inclusive and end exclusive`() {
        val start = 23 * 60 + 30
        val end = 7 * 60

        assertNull(PlanTimeCalculator.windowContaining(at("2026-11-24", 23, 29, 59), start, end, zone))
        assertTrue(PlanTimeCalculator.windowContaining(at("2026-11-24", 23, 30), start, end, zone) != null)
        assertTrue(PlanTimeCalculator.windowContaining(at("2026-11-25", 6, 59, 59), start, end, zone) != null)
        assertNull(PlanTimeCalculator.windowContaining(at("2026-11-25", 7, 0), start, end, zone))
    }

    @Test
    fun `plan day for after midnight window comes from previous day`() {
        val start = 23 * 60 + 30
        val end = 7 * 60

        assertEquals(
            "2026-11-24",
            PlanTimeCalculator.planDayKeyContaining(at("2026-11-25", 0, 30), start, end, zone),
        )
        assertEquals(
            "2026-11-24",
            PlanTimeCalculator.planDayKeyContaining(at("2026-11-24", 23, 35), start, end, zone),
        )
        assertNull(PlanTimeCalculator.planDayKeyContaining(at("2026-11-24", 22, 0), start, end, zone))
    }

    @Test
    fun `next window start picks today before start and tomorrow after start`() {
        val start = 23 * 60 + 30
        val end = 7 * 60

        assertEquals(
            at("2026-11-24", 23, 30),
            PlanTimeCalculator.nextWindowStart(at("2026-11-24", 22, 0), start, end, zone),
        )
        assertEquals(
            at("2026-11-25", 23, 30),
            PlanTimeCalculator.nextWindowStart(at("2026-11-25", 0, 30), start, end, zone),
        )
        assertEquals(
            at("2026-11-25", 23, 30),
            PlanTimeCalculator.nextWindowStart(at("2026-11-24", 23, 40), start, end, zone),
        )
    }

    @Test
    fun `same day window is handled`() {
        val window = PlanTimeCalculator.windowForDate(
            date = LocalDate.parse("2026-11-24"),
            startMinuteOfDay = 13 * 60,
            endMinuteOfDay = 14 * 60,
            zone = zone,
        )
        assertEquals(at("2026-11-24", 13, 0), window.start)
        assertEquals(at("2026-11-24", 14, 0), window.end)
        assertTrue(window.contains(at("2026-11-24", 13, 30)))
        assertFalse(window.contains(at("2026-11-24", 14, 0)))
    }
}
