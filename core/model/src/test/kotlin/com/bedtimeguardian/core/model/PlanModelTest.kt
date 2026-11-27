package com.bedtimeguardian.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanModelTest {

    @Test
    fun `short window of five minutes is allowed`() {
        val plan = Plan(
            startMinuteOfDay = 18 * 60 + 20,
            endMinuteOfDay = 18 * 60 + 25,
            state = PlanState.PENDING,
        )
        assertEquals(5, plan.durationMinutes)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `equal start and end is rejected`() {
        Plan(
            startMinuteOfDay = 23 * 60 + 30,
            endMinuteOfDay = 23 * 60 + 30,
            state = PlanState.PENDING,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `invalid remind lead is rejected`() {
        Plan(
            startMinuteOfDay = 23 * 60 + 30,
            endMinuteOfDay = 7 * 60,
            remindLeadMinutes = 45,
            state = PlanState.PENDING,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `more than ten managed apps is rejected`() {
        Plan(
            startMinuteOfDay = 23 * 60 + 30,
            endMinuteOfDay = 7 * 60,
            state = PlanState.PENDING,
            managedApps = (1..11).map { ManagedApp("pkg.$it", "app$it") },
        )
    }

    @Test
    fun `cross day duration is computed`() {
        val plan = Plan(
            startMinuteOfDay = 23 * 60 + 30,
            endMinuteOfDay = 7 * 60,
            state = PlanState.PENDING,
        )
        assertEquals(450, plan.durationMinutes)
        assertTrue(plan.isActiveOrPending)
    }

    @Test
    fun `capabilities report core gaps and unknowns`() {
        val allOk = CapabilityState(
            usageAccess = CapabilityValue.OK,
            overlay = CapabilityValue.OK,
            notifications = CapabilityValue.OK,
            exactAlarm = CapabilityValue.OK,
            batteryOptimization = CapabilityValue.OK,
            accessibility = CapabilityValue.OK,
        )
        assertFalse(allOk.hasCoreGap())
        assertTrue(allOk.allKnownOk())

        assertTrue(CapabilityState().hasCoreGap())
        assertFalse(allOk.copy(accessibility = CapabilityValue.MISSING).hasCoreGap())
        assertEquals(1, allOk.copy(notifications = CapabilityValue.MISSING).coreGaps().size)
        assertEquals(4, CapabilityState().coreGaps().size)
    }
}
