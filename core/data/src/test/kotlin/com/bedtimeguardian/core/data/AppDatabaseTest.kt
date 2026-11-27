package com.bedtimeguardian.core.data

import androidx.test.core.app.ApplicationProvider
import com.bedtimeguardian.core.data.db.AppDatabase
import com.bedtimeguardian.core.data.db.InterceptEventEntity
import com.bedtimeguardian.core.data.db.ManagedAppEntity
import com.bedtimeguardian.core.data.db.PlanEntity
import com.bedtimeguardian.core.model.PlanState
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AppDatabaseTest {

    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        db = AppDatabase.inMemory(ApplicationProvider.getApplicationContext())
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun planEntity() = PlanEntity(
        startMinuteOfDay = 23 * 60 + 30,
        endMinuteOfDay = 7 * 60,
        remindLeadMinutes = 30,
        graceMinutes = 0,
        state = PlanState.PENDING.ordinal,
        coolingEndAtMillis = null,
        createdAtMillis = 1_000L,
        updatedAtMillis = 1_000L,
    )

    @Test
    fun `plan and managed apps round trip and cascade on delete`() = runBlocking {
        val planDao = db.planDao()
        val appDao = db.managedAppDao()

        val planId = planDao.insert(planEntity())
        appDao.insertAll(
            listOf(
                ManagedAppEntity(planId, "com.douyin", "抖音", 1L),
                ManagedAppEntity(planId, "com.tencent.tmgp.sgame", "王者荣耀", 2L),
            ),
        )

        assertEquals(2, appDao.getByPlan(planId).size)
        assertNotNull(planDao.latest())

        planDao.updateState(planId, PlanState.LOCKED.ordinal, null, 2_000L)
        assertEquals(PlanState.LOCKED.ordinal, planDao.latest()!!.state)

        planDao.deleteById(planId)
        assertNull(planDao.latest())
        assertEquals(0, appDao.getByPlan(planId).size)
    }

    @Test
    fun `session and intercept events support high volume and aggregation`() = runBlocking {
        val sessionDao = db.sessionDao()
        val interceptDao = db.interceptDao()

        val sessionId = sessionDao.insert(
            com.bedtimeguardian.core.data.db.LockSessionEntity(
                planDay = "2026-11-24",
                plannedStart = 0L,
                plannedEnd = 60_000L,
                actualStart = 0L,
                actualEnd = null,
            ),
        )

        val events = (0 until 500).map { index ->
            InterceptEventEntity(
                sessionId = sessionId,
                packageName = if (index % 2 == 0) "com.douyin" else "com.other",
                detectedAt = index.toLong(),
                shownAt = index.toLong() + 500,
                latencyMs = 500,
                action = 0,
                degradedReason = null,
            )
        }
        interceptDao.insertAll(events)

        assertEquals(500, interceptDao.countBySession(sessionId))
        val top = interceptDao.topPackages(sessionId, 3)
        assertEquals("com.douyin", top.first().packageName)
        assertEquals(250, top.first().count)

        sessionDao.close(sessionId, actualEnd = 60_000L, endReason = 0, interruptMinutes = 0, degraded = false)
        assertEquals(60_000L, sessionDao.byId(sessionId)!!.actualEnd)
    }

    @Test
    fun `snapshot rows are keyed by plan day`() = runBlocking {
        val dao = db.snapshotDao()
        dao.upsert(
            com.bedtimeguardian.core.data.db.PlanDaySnapshotEntity(
                planDay = "2026-11-24",
                planJson = "{}",
                frozenAt = 1L,
                hmac = "sig",
                lateFreeze = false,
            ),
        )
        assertEquals("sig", dao.get("2026-11-24")!!.hmac)
        assertNull(dao.get("2026-11-25"))
    }
}
