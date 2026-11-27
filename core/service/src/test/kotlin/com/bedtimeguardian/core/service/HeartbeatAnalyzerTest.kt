package com.bedtimeguardian.core.service

import com.bedtimeguardian.core.service.worker.HeartbeatAnalyzer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HeartbeatAnalyzerTest {

    private val minute = 60_000L

    @Test
    fun `finds gaps longer than twenty minutes`() {
        val gaps = HeartbeatAnalyzer.findGaps(
            listOf(0L, 5 * minute, 26 * minute, 30 * minute),
        )

        assertEquals(1, gaps.size)
        assertEquals(5 * minute, gaps.first().fromMillis)
        assertEquals(26 * minute, gaps.first().toMillis)
        assertEquals(21, gaps.first().minutes)
    }

    @Test
    fun `exactly twenty minutes is not a gap`() {
        assertTrue(HeartbeatAnalyzer.findGaps(listOf(0L, 20 * minute)).isEmpty())
    }

    @Test
    fun `multiple gaps are returned in order`() {
        val gaps = HeartbeatAnalyzer.findGaps(
            listOf(0L, 30 * minute, 60 * minute, 100 * minute),
        )
        assertEquals(3, gaps.size)
        assertEquals(30, gaps[0].minutes)
        assertEquals(30, gaps[1].minutes)
        assertEquals(40, gaps[2].minutes)
    }

    @Test
    fun `empty and single heartbeat have no gaps`() {
        assertTrue(HeartbeatAnalyzer.findGaps(emptyList()).isEmpty())
        assertTrue(HeartbeatAnalyzer.findGaps(listOf(1_000L)).isEmpty())
    }
}
