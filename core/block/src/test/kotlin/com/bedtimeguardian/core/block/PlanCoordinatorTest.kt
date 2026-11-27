package com.bedtimeguardian.core.block

import androidx.test.core.app.ApplicationProvider
import com.bedtimeguardian.core.block.plan.AddManagedAppsResult
import com.bedtimeguardian.core.block.plan.CreatePlanResult
import com.bedtimeguardian.core.block.plan.PlanCoordinator
import com.bedtimeguardian.core.block.plan.SavePlanResult
import com.bedtimeguardian.core.data.db.AppDatabase
import com.bedtimeguardian.core.data.repository.InterceptRepository
import com.bedtimeguardian.core.data.repository.PlanRepository
import com.bedtimeguardian.core.data.repository.SessionRepository
import com.bedtimeguardian.core.data.repository.TamperRepository
import com.bedtimeguardian.core.data.snapshot.SnapshotManagedApp
import com.bedtimeguardian.core.data.snapshot.SnapshotPayload
import com.bedtimeguardian.core.data.snapshot.SnapshotRepository
import com.bedtimeguardian.core.data.snapshot.SnapshotSigner
import com.bedtimeguardian.core.model.CapabilityState
import com.bedtimeguardian.core.model.CapabilityValue
import com.bedtimeguardian.core.model.ManagedApp
import com.bedtimeguardian.core.model.Plan
import com.bedtimeguardian.core.model.PlanState
import com.bedtimeguardian.core.model.PlanStateMachine
import com.bedtimeguardian.core.model.RepeatMode
import com.bedtimeguardian.core.time.ManualTimeProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PlanCoordinatorTest {

    private class FakeSigner : SnapshotSigner {
        override fun sign(payload: String): String = "sig-" + payload.hashCode()
        override fun verify(payload: String, signature: String): Boolean = sign(payload) == signature
    }

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private lateinit var db: AppDatabase
    private lateinit var time: ManualTimeProvider
    private lateinit var planRepository: PlanRepository
    private lateinit var sessionRepository: SessionRepository
    private lateinit var snapshotRepository: SnapshotRepository
    private lateinit var coordinator: PlanCoordinator

    private fun at(date: String, hour: Int, minute: Int): Instant =
        LocalDateTime.of(LocalDate.parse(date), LocalTime.of(hour, minute)).atZone(zone).toInstant()

    private fun moveTo(date: String, hour: Int, minute: Int) {
        time.wallMillis = at(date, hour, minute).toEpochMilli()
        time.elapsedMillis = time.wallMillis
    }

    private fun healthy() = CapabilityState(
        usageAccess = CapabilityValue.OK,
        overlay = CapabilityValue.OK,
        notifications = CapabilityValue.OK,
        exactAlarm = CapabilityValue.OK,
        batteryOptimization = CapabilityValue.OK,
        accessibility = CapabilityValue.OK,
    )

    private fun apps() = listOf(
        ManagedApp("com.douyin", "抖音"),
        ManagedApp("com.tencent.tmgp.sgame", "王者荣耀"),
    )

    @Before
    fun setUp() {
        db = AppDatabase.inMemory(ApplicationProvider.getApplicationContext())
        time = ManualTimeProvider(zone = zone)
        planRepository = PlanRepository(db)
        sessionRepository = SessionRepository(db)
        snapshotRepository = SnapshotRepository(db.snapshotDao(), FakeSigner())
        coordinator = PlanCoordinator(
            planRepository = planRepository,
            snapshotRepository = snapshotRepository,
            sessionRepository = sessionRepository,
            tamperRepository = TamperRepository(db),
            stateMachine = PlanStateMachine(time),
            timeProvider = time,
            coolingPeriodMillis = 60_000L,
        )
        InterceptRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `cooling pending locked degraded and ended lifecycle`() = runBlocking {
        moveTo("2026-11-24", 22, 0)
        val created = coordinator.createPlan(23 * 60 + 30, 7 * 60, 30, 5, apps())
        assertTrue(created is CreatePlanResult.Success)
        assertEquals(PlanState.COOLING, planRepository.getPlan()!!.state)

        assertEquals(PlanState.COOLING, coordinator.refresh(healthy()).effectiveState)

        moveTo("2026-11-24", 22, 1)
        assertEquals(PlanState.PENDING, coordinator.refresh(healthy()).effectiveState)

        val duplicate = coordinator.createPlan(23 * 60 + 30, 7 * 60, 30, 5, apps())
        assertEquals(CreatePlanResult.ExistingPlan, duplicate)

        moveTo("2026-11-24", 23, 31)
        val locked = coordinator.refresh(healthy())
        assertEquals(PlanState.LOCKED, locked.effectiveState)
        assertNotNull(snapshotRepository.load("2026-11-24"))
        val session = sessionRepository.latest("2026-11-24")
        assertNotNull(session)

        moveTo("2026-11-25", 0, 30)
        val degraded = coordinator.refresh(healthy().copy(usageAccess = CapabilityValue.MISSING))
        assertEquals(PlanState.DEGRADED, degraded.effectiveState)
        assertEquals(true, sessionRepository.latest("2026-11-24")!!.degraded)

        moveTo("2026-11-25", 0, 40)
        assertEquals(PlanState.LOCKED, coordinator.refresh(healthy()).effectiveState)

        moveTo("2026-11-25", 7, 1)
        val ended = coordinator.refresh(healthy())
        assertEquals(PlanState.ENDED_EDITABLE, ended.effectiveState)
        assertNotNull(sessionRepository.latest("2026-11-24")!!.actualEnd)

        assertEquals(true, coordinator.deletePlan(healthy()))
        assertEquals(null, planRepository.getPlan())
    }

    @Test
    fun `revoke cooling removes plan without lock records`() = runBlocking {
        moveTo("2026-11-24", 22, 0)
        coordinator.createPlan(23 * 60 + 30, 7 * 60, 30, 0, apps())

        assertTrue(coordinator.revokeCooling())
        assertEquals(null, planRepository.getPlan())
        assertEquals(0, sessionRepository.getAll().size)
    }

    @Test
    fun `late start writes late snapshot`() = runBlocking {
        moveTo("2026-11-24", 22, 0)
        coordinator.createPlan(23 * 60 + 30, 7 * 60, 30, 0, apps())
        moveTo("2026-11-25", 0, 30)

        val status = coordinator.refresh(healthy())
        assertEquals(PlanState.LOCKED, status.effectiveState)
        assertEquals(true, db.snapshotDao().get("2026-11-24")!!.lateFreeze)
    }

    @Test
    fun `edited plan after end becomes pending again`() = runBlocking {
        moveTo("2026-11-24", 22, 0)
        coordinator.createPlan(23 * 60 + 30, 7 * 60, 30, 0, apps())
        // 先进入锁定，再跨过结束时刻：只有“已结束可编辑”状态才允许修改。
        moveTo("2026-11-24", 23, 31)
        coordinator.refresh(healthy())
        moveTo("2026-11-25", 8, 0)
        coordinator.refresh(healthy())

        val result = coordinator.saveEditedPlan(
            com.bedtimeguardian.core.block.plan.PlanEditPolicy.Draft(
                startMinuteOfDay = 0,
                endMinuteOfDay = 7 * 60 + 30,
                remindLeadMinutes = 30,
                graceMinutes = 0,
                managedApps = apps(),
            ),
            healthy(),
        )

        assertTrue(result is SavePlanResult.Success)
        assertEquals(0, planRepository.getPlan()!!.startMinuteOfDay)
        assertEquals(7 * 60 + 30, planRepository.getPlan()!!.endMinuteOfDay)
        assertEquals(PlanState.PENDING, planRepository.getPlan()!!.state)
    }

    @Test
    fun `snapshot contains managed apps`() = runBlocking {
        moveTo("2026-11-24", 22, 0)
        coordinator.createPlan(23 * 60 + 30, 7 * 60, 30, 0, apps())
        moveTo("2026-11-24", 23, 31)
        coordinator.refresh(healthy())

        val snapshot = snapshotRepository.load("2026-11-24")!!
        assertTrue(snapshot.managedApps.any { it.packageName == "com.douyin" })
        assertEquals(SnapshotManagedApp("com.tencent.tmgp.sgame", "王者荣耀"), snapshot.managedApps[1])
    }

    @Test
    fun `locked plan can add managed apps and keeps snapshot unchanged`() = runBlocking {
        moveTo("2026-11-24", 22, 0)
        coordinator.createPlan(23 * 60 + 30, 7 * 60, 30, 0, apps())
        moveTo("2026-11-24", 23, 31)
        coordinator.refresh(healthy())

        val before = snapshotRepository.load("2026-11-24")!!
        val result = coordinator.addManagedAppsDuringLock(
            listOf(ManagedApp("com.zhihu", "知乎")),
            healthy(),
        )

        assertTrue(result is AddManagedAppsResult.Success)
        val plan = planRepository.getPlan()!!
        assertEquals(3, plan.managedApps.size)
        assertTrue(plan.managedApps.any { it.packageName == "com.zhihu" })

        // 追加不重写当日快照：拦截时由快照 ∪ 实时计划合并。
        val after = snapshotRepository.load("2026-11-24")!!
        assertEquals(before, after)
        assertEquals(2, after.managedApps.size)
    }

    @Test
    fun `adding an already managed app is rejected`() = runBlocking {
        moveTo("2026-11-24", 22, 0)
        coordinator.createPlan(23 * 60 + 30, 7 * 60, 30, 0, apps())
        moveTo("2026-11-24", 23, 31)
        coordinator.refresh(healthy())

        val result = coordinator.addManagedAppsDuringLock(
            listOf(ManagedApp("com.douyin", "抖音")),
            healthy(),
        )
        assertTrue(result is AddManagedAppsResult.Invalid)
    }

    @Test
    fun `adding apps outside lock is rejected`() = runBlocking {
        moveTo("2026-11-24", 22, 0)
        coordinator.createPlan(23 * 60 + 30, 7 * 60, 30, 0, apps())

        val inCooling = coordinator.addManagedAppsDuringLock(
            listOf(ManagedApp("com.zhihu", "知乎")),
            healthy(),
        )
        assertTrue(inCooling is AddManagedAppsResult.Invalid)

        moveTo("2026-11-25", 8, 0)
        coordinator.refresh(healthy())
        val afterEnd = coordinator.addManagedAppsDuringLock(
            listOf(ManagedApp("com.zhihu", "知乎")),
            healthy(),
        )
        assertTrue(afterEnd is AddManagedAppsResult.Invalid)
    }

    @Test
    fun `adding apps cannot exceed the ten app limit`() = runBlocking {
        val nine = (1..9).map { ManagedApp("com.app$it", "应用$it") }
        moveTo("2026-11-24", 22, 0)
        coordinator.createPlan(23 * 60 + 30, 7 * 60, 30, 0, nine)
        moveTo("2026-11-24", 23, 31)
        coordinator.refresh(healthy())

        val result = coordinator.addManagedAppsDuringLock(
            listOf(
                ManagedApp("com.extra1", "额外1"),
                ManagedApp("com.extra2", "额外2"),
            ),
            healthy(),
        )
        assertTrue(result is AddManagedAppsResult.Invalid)
        assertEquals(9, planRepository.getPlan()!!.managedApps.size)
    }

    @Test
    fun `locked plan can set a per app window`() = runBlocking {
        moveTo("2026-11-24", 22, 0)
        coordinator.createPlan(23 * 60 + 30, 7 * 60, 30, 0, apps())
        moveTo("2026-11-24", 23, 31)
        coordinator.refresh(healthy())

        val result = coordinator.setAppWindowDuringLock(
            packageName = "com.douyin",
            startMinuteOfDay = 23 * 60 + 35,
            endMinuteOfDay = 23 * 60 + 45,
            capabilities = healthy(),
        )

        assertTrue(result is AddManagedAppsResult.Success)
        val app = planRepository.getPlan()!!.managedApps.first { it.packageName == "com.douyin" }
        assertEquals(23 * 60 + 35, app.startMinuteOfDay)
        assertEquals(23 * 60 + 45, app.endMinuteOfDay)
    }

    @Test
    fun `per app window outside plan is rejected`() = runBlocking {
        moveTo("2026-11-24", 22, 0)
        coordinator.createPlan(23 * 60 + 30, 7 * 60, 30, 0, apps())
        moveTo("2026-11-24", 23, 31)
        coordinator.refresh(healthy())

        val result = coordinator.setAppWindowDuringLock(
            packageName = "com.douyin",
            startMinuteOfDay = 18 * 60,
            endMinuteOfDay = 19 * 60,
            capabilities = healthy(),
        )
        assertTrue(result is AddManagedAppsResult.Invalid)
    }

    @Test
    fun `adding apps with a later window extends plan end`() = runBlocking {
        moveTo("2026-11-24", 22, 0)
        coordinator.createPlan(23 * 60 + 30, 7 * 60, 30, 0, apps())
        moveTo("2026-11-24", 23, 31)
        coordinator.refresh(healthy())

        val ok = coordinator.addManagedAppsDuringLock(
            listOf(
                ManagedApp(
                    "com.zhihu",
                    "知乎",
                    startMinuteOfDay = 23 * 60 + 35,
                    endMinuteOfDay = 23 * 60 + 45,
                ),
            ),
            healthy(),
        )
        assertTrue(ok is AddManagedAppsResult.Success)
        // 时段仍在计划内，不应改变计划起止。
        assertEquals(23 * 60 + 30, planRepository.getPlan()!!.startMinuteOfDay)
        assertEquals(7 * 60, planRepository.getPlan()!!.endMinuteOfDay)

        // 追加的应用时段超出计划：允许，锁定结束时间以最晚的为准。
        val extended = coordinator.addManagedAppsDuringLock(
            listOf(
                ManagedApp(
                    "com.extra",
                    "额外",
                    startMinuteOfDay = 23 * 60,
                    endMinuteOfDay = 8 * 60,
                ),
            ),
            healthy(),
        )
        assertTrue(extended is AddManagedAppsResult.Success)
        val plan = planRepository.getPlan()!!
        assertEquals(23 * 60 + 30, plan.startMinuteOfDay)
        assertEquals(8 * 60, plan.endMinuteOfDay)
    }

    @Test
    fun `single run plan only locks on its target date`() = runBlocking {
        moveTo("2026-11-24", 22, 0)
        coordinator.createPlan(23 * 60 + 30, 7 * 60, 30, 0, apps(), RepeatMode.ONCE)

        val created = planRepository.getPlan()!!
        assertEquals(RepeatMode.ONCE, created.repeatMode)
        assertEquals("2026-11-24", created.singleDate)

        moveTo("2026-11-24", 23, 31)
        assertEquals(PlanState.LOCKED, coordinator.refresh(healthy()).effectiveState)

        // 第二天同一时段不再锁定，计划停在“已结束可编辑”。
        moveTo("2026-11-25", 23, 31)
        assertEquals(PlanState.ENDED_EDITABLE, coordinator.refresh(healthy()).effectiveState)
    }

    @Test
    fun `single run created after todays start targets tomorrow`() = runBlocking {
        moveTo("2026-11-24", 23, 40)
        coordinator.createPlan(23 * 60 + 30, 7 * 60, 30, 0, apps(), RepeatMode.ONCE)
        // 今天的开始时刻已过，单次计划顺延到明天。
        assertEquals("2026-11-25", planRepository.getPlan()!!.singleDate)
    }
}
