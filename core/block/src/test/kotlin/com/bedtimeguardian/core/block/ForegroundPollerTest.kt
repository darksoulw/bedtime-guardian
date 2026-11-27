package com.bedtimeguardian.core.block

import com.bedtimeguardian.core.block.detection.ForegroundEvent
import com.bedtimeguardian.core.block.detection.ForegroundEventSource
import com.bedtimeguardian.core.block.detection.ForegroundPoller
import com.bedtimeguardian.core.time.ManualTimeProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ForegroundPollerTest {

    private class FakeSource : ForegroundEventSource {
        val events = mutableListOf<ForegroundEvent>()
        var lastSince: Long = -1
        var lastUntil: Long = -1

        override fun eventsSince(sinceMillis: Long, untilMillis: Long): List<ForegroundEvent> {
            lastSince = sinceMillis
            lastUntil = untilMillis
            return events.filter { it.timestampMillis in sinceMillis..untilMillis }
        }
    }

    private val source = FakeSource()
    private val time = ManualTimeProvider(wallMillis = 1_000_000L)
    private var screenOn = true
    private val poller = ForegroundPoller(source, time) { screenOn }

    @Test
    fun `interval switches with screen state`() {
        screenOn = true
        assertEquals(500L, poller.intervalMillis())
        screenOn = false
        assertEquals(5_000L, poller.intervalMillis())
    }

    @Test
    fun `returns only new events`() {
        source.events += ForegroundEvent("com.a", 995_000L)
        source.events += ForegroundEvent("com.b", 999_000L)

        val first = poller.poll()
        assertEquals(listOf("com.a", "com.b"), first.map { it.packageName })

        source.events += ForegroundEvent("com.c", 1_000_500L)
        time.wallMillis = 1_001_000L
        val second = poller.poll()
        assertEquals(listOf("com.c"), second.map { it.packageName })
    }

    @Test
    fun `initial lookback is ten seconds`() {
        poller.poll()
        assertEquals(990_000L, source.lastSince)
        assertEquals(1_000_000L, source.lastUntil)
    }

    @Test
    fun `stalled for grows when events stop and resets on event`() {
        source.events += ForegroundEvent("com.a", 999_000L)
        poller.poll()
        time.wallMillis = 1_130_000L
        assertEquals(131_000L, poller.stalledForMillis())

        source.events += ForegroundEvent("com.b", 1_130_000L)
        poller.poll()
        assertEquals(0L, poller.stalledForMillis())
    }

    @Test
    fun `reset clears timestamps`() {
        source.events += ForegroundEvent("com.a", 999_000L)
        poller.poll()
        poller.reset()
        poller.poll()
        assertTrue(source.lastSince == 990_000L)
    }
}
