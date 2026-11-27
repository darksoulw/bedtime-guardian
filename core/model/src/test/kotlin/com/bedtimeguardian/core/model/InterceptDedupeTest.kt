package com.bedtimeguardian.core.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InterceptDedupeTest {

    @Test
    fun `rapid reopened app counts once within thirty seconds`() {
        val dedupe = InterceptDedupe()
        val events = listOf(0L, 5_000L, 10_000L, 20_000L, 29_999L)
        val results = events.map { dedupe.shouldCount("com.douyin", it) }
        assertTrue(results.first())
        assertTrue(results.drop(1).none { it })
    }

    @Test
    fun `counts again after window expires`() {
        val dedupe = InterceptDedupe()
        assertTrue(dedupe.shouldCount("com.douyin", 0))
        assertTrue(dedupe.shouldCount("com.douyin", 30_000))
        assertTrue(dedupe.shouldCount("com.douyin", 60_000))
    }

    @Test
    fun `switching between managed apps inside window counts once`() {
        val dedupe = InterceptDedupe()
        assertTrue(dedupe.shouldCount("com.douyin", 0))
        assertFalse(dedupe.shouldCount("com.tencent.tmgp.sgame", 10_000))
        assertFalse(dedupe.shouldCount("com.douyin", 20_000))
        assertTrue(dedupe.shouldCount("com.tencent.tmgp.sgame", 30_000))
    }

    @Test
    fun `reset clears window`() {
        val dedupe = InterceptDedupe()
        assertTrue(dedupe.shouldCount("com.douyin", 0))
        dedupe.reset()
        assertTrue(dedupe.shouldCount("com.douyin", 1_000))
    }
}
