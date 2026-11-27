package com.bedtimeguardian.core.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class AlarmTriggerPolicyTest {

    private val now = Instant.parse("2026-11-25T05:08:00Z")

    @Test
    fun `future alarm is unchanged`() {
        val at = now.plusSeconds(300)
        assertEquals(
            at,
            AlarmTriggerPolicy.effectiveTrigger(GuardAlarmType.BEDTIME, at, now),
        )
    }

    @Test
    fun `bedtime within two minutes is recovered`() {
        val at = now.minusSeconds(90)
        assertEquals(
            now.plusSeconds(1),
            AlarmTriggerPolicy.effectiveTrigger(GuardAlarmType.BEDTIME, at, now),
        )
    }

    @Test
    fun `delivery context never recovers a just-fired alarm`() {
        // 闹钟投递后重排：刚过期也不能再排 now+1s，否则会自激发成每 5 秒循环。
        assertNull(
            AlarmTriggerPolicy.effectiveTrigger(
                GuardAlarmType.BEDTIME,
                now.minusSeconds(1),
                now,
                allowRecovery = false,
            ),
        )
        assertNull(
            AlarmTriggerPolicy.effectiveTrigger(
                GuardAlarmType.FOLLOW_UP_1,
                now.minusSeconds(1),
                now,
                allowRecovery = false,
            ),
        )
    }

    @Test
    fun `bedtime older than two minutes is skipped`() {
        assertNull(
            AlarmTriggerPolicy.effectiveTrigger(
                GuardAlarmType.BEDTIME,
                now.minusSeconds(300),
                now,
            ),
        )
    }

    @Test
    fun `follow up within grace is recovered`() {
        assertEquals(
            now.plusSeconds(1),
            AlarmTriggerPolicy.effectiveTrigger(
                GuardAlarmType.FOLLOW_UP_2,
                now.minusSeconds(30),
                now,
            ),
        )
    }

    @Test
    fun `preview is not recovered when late`() {
        assertNull(
            AlarmTriggerPolicy.effectiveTrigger(
                GuardAlarmType.PREVIEW,
                now.minusSeconds(30),
                now,
            ),
        )
    }

    @Test
    fun `end alarm is not recovered`() {
        assertNull(
            AlarmTriggerPolicy.effectiveTrigger(
                GuardAlarmType.END,
                now.minusSeconds(10),
                now,
            ),
        )
    }
}
