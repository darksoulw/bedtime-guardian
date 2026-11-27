package com.bedtimeguardian.core.service

import android.content.Intent
import com.bedtimeguardian.core.service.receivers.AlarmTypeParser
import com.bedtimeguardian.core.service.receivers.SystemEventRouter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemEventRouterTest {

    @Test
    fun `all system actions are routed`() {
        listOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_USER_PRESENT,
            Intent.ACTION_SCREEN_ON,
        ).forEach { action ->
            assertTrue("expected handled: $action", SystemEventRouter.shouldHandle(action))
        }
    }

    @Test
    fun `unknown and null actions are ignored`() {
        assertFalse(SystemEventRouter.shouldHandle("com.example.UNKNOWN"))
        assertFalse(SystemEventRouter.shouldHandle(null))
    }

    @Test
    fun `time changes map to tamper types`() {
        assertEquals("time_set", SystemEventRouter.tamperTypeFor(Intent.ACTION_TIME_CHANGED))
        assertEquals("timezone", SystemEventRouter.tamperTypeFor(Intent.ACTION_TIMEZONE_CHANGED))
        assertNull(SystemEventRouter.tamperTypeFor(Intent.ACTION_SCREEN_ON))
        assertNull(SystemEventRouter.tamperTypeFor(null))
    }

    @Test
    fun `alarm type parser accepts valid names only`() {
        assertEquals(GuardAlarmType.BEDTIME, AlarmTypeParser.parse("BEDTIME"))
        assertEquals(GuardAlarmType.FOLLOW_UP_3, AlarmTypeParser.parse("FOLLOW_UP_3"))
        assertNull(AlarmTypeParser.parse("NOT_A_TYPE"))
        assertNull(AlarmTypeParser.parse(null))
    }
}
