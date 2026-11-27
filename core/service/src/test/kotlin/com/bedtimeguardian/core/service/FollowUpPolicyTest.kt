package com.bedtimeguardian.core.service

import com.bedtimeguardian.core.service.reminder.FollowUpPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FollowUpPolicyTest {

    private val bedtime = 1_800_000_000_000L
    private val twoHours = 2 * 60 * 60_000L

    @Test
    fun `sends when not acknowledged and under limit`() {
        assertTrue(
            FollowUpPolicy.shouldSend(
                acknowledged = false,
                appendedFiredCount = 0,
                lastAppForegroundAt = 0L,
                bedtimeAtMillis = bedtime,
            ),
        )
    }

    @Test
    fun `acknowledged stops follow ups`() {
        assertFalse(
            FollowUpPolicy.shouldSend(
                acknowledged = true,
                appendedFiredCount = 0,
                lastAppForegroundAt = 0L,
                bedtimeAtMillis = bedtime,
            ),
        )
    }

    @Test
    fun `three fired follow ups stop further reminders`() {
        assertFalse(
            FollowUpPolicy.shouldSend(
                acknowledged = false,
                appendedFiredCount = 3,
                lastAppForegroundAt = 0L,
                bedtimeAtMillis = bedtime,
            ),
        )
    }

    @Test
    fun `opened app shortly before bedtime skips follow ups`() {
        assertFalse(
            FollowUpPolicy.shouldSend(
                acknowledged = false,
                appendedFiredCount = 0,
                lastAppForegroundAt = bedtime - 30 * 60_000L,
                bedtimeAtMillis = bedtime,
            ),
        )
    }

    @Test
    fun `opened app long before bedtime does not skip`() {
        assertTrue(
            FollowUpPolicy.shouldSend(
                acknowledged = false,
                appendedFiredCount = 0,
                lastAppForegroundAt = bedtime - twoHours - 1,
                bedtimeAtMillis = bedtime,
            ),
        )
    }

    @Test
    fun `opened app after bedtime does not skip`() {
        assertTrue(
            FollowUpPolicy.shouldSend(
                acknowledged = false,
                appendedFiredCount = 0,
                lastAppForegroundAt = bedtime + 60_000L,
                bedtimeAtMillis = bedtime,
            ),
        )
    }
}
