package com.bedtimeguardian.core.block

import com.bedtimeguardian.core.block.tamper.ClockCheck
import com.bedtimeguardian.core.block.tamper.ClockSample
import com.bedtimeguardian.core.block.tamper.ClockTamperDetector
import com.bedtimeguardian.core.block.tamper.TamperAwareTimeProvider
import com.bedtimeguardian.core.time.ManualTimeProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockTamperDetectorTest {

    private val minute = 60_000L

    @Test
    fun `normal progression is not tampering`() {
        val detector = ClockTamperDetector()
        detector.check(ClockSample(0, 0, 1), checkIntervalMillis = 0)
        val result = detector.check(ClockSample(5 * minute, 5 * minute, 1), checkIntervalMillis = 0)
        assertEquals(ClockCheck.Ok, result)
    }

    @Test
    fun `large wall clock jump is tampering`() {
        val detector = ClockTamperDetector()
        detector.check(ClockSample(0, 0, 1), checkIntervalMillis = 0)
        val result = detector.check(ClockSample(4 * 60 * minute, 5 * minute, 1), checkIntervalMillis = 0)
        assertTrue(result is ClockCheck.Tampered)
        assertEquals(235 * 60L, (result as ClockCheck.Tampered).deviationSeconds)
    }

    @Test
    fun `check interval suppresses early comparisons`() {
        val detector = ClockTamperDetector()
        detector.check(ClockSample(0, 0, 1))
        val result = detector.check(
            ClockSample(60 * minute, 30_000L, 1),
            checkIntervalMillis = 60_000L,
        )
        assertEquals(ClockCheck.Ok, result)
    }

    @Test
    fun `reboot resets baseline`() {
        val detector = ClockTamperDetector()
        detector.check(ClockSample(0, 0, 1), checkIntervalMillis = 0)
        detector.check(ClockSample(4 * 60 * minute, 5 * minute, 1), checkIntervalMillis = 0)
        val result = detector.check(ClockSample(0, 0, 2), checkIntervalMillis = 0)
        assertEquals(ClockCheck.RebootDetected, result)
    }

    @Test
    fun `tamper aware provider keeps trusted time after wall clock jump`() {
        val manual = ManualTimeProvider(wallMillis = 1_000_000L, elapsedMillis = 0L)
        val provider = TamperAwareTimeProvider(manual, ClockTamperDetector())

        assertEquals(1_000_000L, provider.wallClockMillis())

        manual.advanceMillis(5 * minute)
        provider.wallClockMillis()
        assertFalse(provider.isTampered())

        // 用户把墙钟改到 08:00；下一次检查在 1 分钟后发生
        manual.setWallClock(1_000_000L + 8 * 60 * minute)
        manual.advanceMillis(minute)
        val trusted = provider.wallClockMillis()

        assertTrue(provider.isTampered())
        assertTrue(trusted < 1_000_000L + 8 * 60 * minute)
        assertTrue(provider.tamperSignal.value != null)
    }

    @Test
    fun `tamper aware provider recovers on reboot`() {
        val manual = ManualTimeProvider(wallMillis = 1_000_000L)
        val provider = TamperAwareTimeProvider(manual, ClockTamperDetector())

        provider.wallClockMillis()
        manual.advanceMillis(5 * minute)
        provider.wallClockMillis()
        manual.setWallClock(1_000_000L + 60 * 60 * minute)
        manual.advanceMillis(minute)
        provider.wallClockMillis()
        assertTrue(provider.isTampered())

        manual.simulateReboot(wallMillis = 2_000_000L)
        provider.wallClockMillis()

        assertFalse(provider.isTampered())
    }
}
