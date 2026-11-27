package com.bedtimeguardian.core.block

import com.bedtimeguardian.core.block.records.SessionSummaryCalculator
import com.bedtimeguardian.core.data.db.InterceptEventEntity
import com.bedtimeguardian.core.data.repository.InterceptAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionSummaryCalculatorTest {

    private val minute = 60_000L
    private val start = 0L
    private val end = 450 * minute

    private fun event(pkg: String, atMinute: Long, action: Int = InterceptAction.BLOCKED.code) =
        InterceptEventEntity(
            sessionId = 1,
            packageName = pkg,
            detectedAt = atMinute * minute,
            shownAt = atMinute * minute + 500,
            latencyMs = 500,
            action = action,
            degradedReason = null,
        )

    @Test
    fun `computes counts top apps and longest gap`() {
        val events = listOf(
            event("douyin", 25),
            event("douyin", 65),
            event("game", 75),
            event("douyin", 85),
            event("xiaohongshu", 95),
            event("game", 105),
            event("douyin", 115),
            event("douyin", 125),
            event("douyin", 135),
            event("game", 420),
        )

        val summary = SessionSummaryCalculator.compute(
            planDay = "2026-11-24",
            plannedStart = start,
            plannedEnd = end,
            actualStart = start,
            actualEnd = end,
            degraded = true,
            interruptMinutes = 0,
            events = events,
            tamperTypes = listOf("clock_tamper"),
            guardInterruptMinutes = 25,
        )

        assertTrue(summary.effective)
        assertEquals(10, summary.interceptCount)
        assertEquals("douyin", summary.topApps.first().packageName)
        assertEquals(6, summary.topApps.first().count)
        assertEquals(3, summary.topApps.size)
        // 从 135 分钟到最后一次 420 分钟之间最长
        assertEquals(285, summary.longestNoInterceptMinutes)
        assertTrue(summary.degraded)
        assertEquals(25, summary.interruptedMinutes)
        assertEquals(listOf("clock_tamper"), summary.tamperTypes)
    }

    @Test
    fun `zero attempts reports no apps and full window gap`() {
        val summary = SessionSummaryCalculator.compute(
            planDay = "2026-11-24",
            plannedStart = start,
            plannedEnd = end,
            actualStart = start,
            actualEnd = end,
            degraded = false,
            interruptMinutes = 0,
            events = emptyList(),
            tamperTypes = emptyList(),
        )

        assertEquals(0, summary.interceptCount)
        assertTrue(summary.topApps.isEmpty())
        assertEquals(450, summary.longestNoInterceptMinutes)
    }

    @Test
    fun `non blocked actions are not counted as attempts`() {
        val events = listOf(
            event("douyin", 10),
            event("douyin", 20, InterceptAction.DEGRADED_NOTIFICATION.code),
            event("douyin", 30, InterceptAction.GRACE.code),
        )
        val summary = SessionSummaryCalculator.compute(
            planDay = "2026-11-24",
            plannedStart = start,
            plannedEnd = end,
            actualStart = start,
            actualEnd = null,
            degraded = false,
            interruptMinutes = 0,
            events = events,
            tamperTypes = emptyList(),
        )

        assertEquals(1, summary.interceptCount)
        assertFalse(summary.effective && summary.interceptCount > 1)
    }
}
