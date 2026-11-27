package com.bedtimeguardian.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class GraceLedgerTest {

    @Test
    fun `consumes up to daily limit`() {
        val ledger = GraceLedger()
        assertEquals(5, ledger.consume("2026-11-24", 5, 10))
        assertEquals(5, ledger.consume("2026-11-24", 5, 10))
        assertEquals(0, ledger.consume("2026-11-24", 5, 10))
        assertEquals(10, ledger.usedMinutes("2026-11-24"))
    }

    @Test
    fun `limit is capped at ten minutes`() {
        val ledger = GraceLedger()
        assertEquals(10, ledger.consume("2026-11-24", 20, 30))
        assertEquals(0, ledger.remainingMinutes("2026-11-24", 30))
    }

    @Test
    fun `plan grace of five minutes stops at five`() {
        val ledger = GraceLedger()
        assertEquals(5, ledger.consume("2026-11-24", 10, 5))
        assertEquals(0, ledger.consume("2026-11-24", 1, 5))
    }

    @Test
    fun `new day resets usage`() {
        val ledger = GraceLedger()
        ledger.consume("2026-11-24", 10, 10)
        assertEquals(10, ledger.remainingMinutes("2026-11-25", 10))
        assertEquals(10, ledger.consume("2026-11-25", 10, 10))
    }

    @Test
    fun `zero grace grants nothing`() {
        val ledger = GraceLedger()
        assertEquals(0, ledger.consume("2026-11-24", 5, 0))
    }

    @Test
    fun `negative request grants nothing`() {
        val ledger = GraceLedger()
        assertEquals(0, ledger.consume("2026-11-24", -5, 10))
        assertEquals(0, ledger.usedMinutes("2026-11-24"))
    }
}
