package com.bedtimeguardian.core.block

import androidx.test.core.app.ApplicationProvider
import com.bedtimeguardian.core.block.detection.ForegroundEvent
import com.bedtimeguardian.core.block.interception.InterceptDecider
import com.bedtimeguardian.core.block.interception.InterceptDecision
import com.bedtimeguardian.core.data.db.AppDatabase
import com.bedtimeguardian.core.data.repository.InterceptRepository
import com.bedtimeguardian.core.data.repository.SessionRepository
import com.bedtimeguardian.core.data.snapshot.SnapshotManagedApp
import com.bedtimeguardian.core.data.snapshot.SnapshotPayload
import com.bedtimeguardian.core.data.snapshot.SnapshotRepository
import com.bedtimeguardian.core.data.snapshot.SnapshotSigner
import com.bedtimeguardian.core.model.CapabilityState
import com.bedtimeguardian.core.model.CapabilityValue
import com.bedtimeguardian.core.model.InterceptDedupe
import com.bedtimeguardian.core.model.ManagedApp
import com.bedtimeguardian.core.time.ManualTimeProvider
import com.bedtimeguardian.core.time.PlanTimeCalculator
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class InterceptDeciderTest {

    private class FakeSigner : SnapshotSigner {
        override fun sign(payload: String): String = "sig-" + payload.hashCode()
        override fun verify(payload: String, signature: String): Boolean = sign(payload) == signature
    }

    private val planDay = "2026-11-24"
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private lateinit var db: AppDatabase
    private lateinit var snapshotRepository: SnapshotRepository
    private lateinit var sessionRepository: SessionRepository
    private lateinit var interceptRepository: InterceptRepository
    private lateinit var decider: InterceptDecider
    private lateinit var time: ManualTimeProvider

    private fun healthy() = CapabilityState(
        usageAccess = CapabilityValue.OK,
        overlay = CapabilityValue.OK,
        notifications = CapabilityValue.OK,
        exactAlarm = CapabilityValue.OK,
        batteryOptimization = CapabilityValue.OK,
        accessibility = CapabilityValue.OK,
    )

    private suspend fun seedSnapshot(grace: Int = 0) {
        snapshotRepository.freeze(
            SnapshotPayload(
                planDay = planDay,
                planId = 1,
                startMinuteOfDay = 23 * 60 + 30,
                endMinuteOfDay = 7 * 60,
                remindLeadMinutes = 30,
                graceMinutes = grace,
                managedApps = listOf(
                    SnapshotManagedApp("com.douyin", "抖音"),
                    SnapshotManagedApp("com.game", "游戏"),
                    SnapshotManagedApp("com.android.dialer", "电话"),
                ),
                frozenAtMillis = time.wallMillis,
                lateFreeze = false,
            ),
        )
        sessionRepository.openSession(
            planDay = planDay,
            plannedStart = window().start.toEpochMilli(),
            plannedEnd = window().end.toEpochMilli(),
            nowMillis = time.wallMillis,
        )
    }

    private fun window() = PlanTimeCalculator.windowForDate(
        date = LocalDate.parse(planDay),
        startMinuteOfDay = 23 * 60 + 30,
        endMinuteOfDay = 7 * 60,
        zone = zone,
    )

    @Before
    fun setUp() {
        db = AppDatabase.inMemory(ApplicationProvider.getApplicationContext())
        time = ManualTimeProvider(wallMillis = window().start.toEpochMilli() + 10 * 60_000L, zone = zone)
        snapshotRepository = SnapshotRepository(db.snapshotDao(), FakeSigner())
        sessionRepository = SessionRepository(db)
        interceptRepository = InterceptRepository(db)
        decider = InterceptDecider(
            snapshotRepository = snapshotRepository,
            sessionRepository = sessionRepository,
            interceptRepository = interceptRepository,
            dedupe = InterceptDedupe(),
            timeProvider = time,
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun event(pkg: String) = ForegroundEvent(pkg, time.wallMillis)

    @Test
    fun `managed app is blocked`() = runBlocking {
        seedSnapshot()
        val decision = decider.decide(event("com.douyin"), planDay, window(), healthy())
        assertTrue(decision is InterceptDecision.Show)
    }

    @Test
    fun `unmanaged app is ignored and hides overlay`() = runBlocking {
        seedSnapshot()
        val decision = decider.decide(event("com.calculator"), planDay, window(), healthy())
        assertEquals(
            InterceptDecision.Ignore(event("com.calculator"), hideOverlay = true),
            decision,
        )
    }

    @Test
    fun `formerly whitelisted app is blocked once managed`() = runBlocking {
        seedSnapshot()
        // 白名单已下线：只要在受管列表里，就没有任何放行通道。
        val decision = decider.decide(event("com.android.dialer"), planDay, window(), healthy())
        assertTrue(decision is InterceptDecision.Show)
    }

    @Test
    fun `missing overlay degrades instead of blocking`() = runBlocking {
        seedSnapshot()
        val caps = healthy().copy(overlay = CapabilityValue.MISSING)
        val decision = decider.decide(event("com.douyin"), planDay, window(), caps)

        assertTrue(decision is InterceptDecision.Degraded)
        assertEquals("悬浮窗权限缺失", (decision as InterceptDecision.Degraded).reason)
    }

    @Test
    fun `grace period allows use then blocks with exit countdown`() = runBlocking {
        time.wallMillis = window().start.toEpochMilli() + 2 * 60_000L
        seedSnapshot(grace = 5)

        assertTrue(decider.decide(event("com.douyin"), planDay, window(), healthy()) is InterceptDecision.Ignore)

        time.wallMillis = window().start.toEpochMilli() + 6 * 60_000L
        val decision = decider.decide(event("com.douyin"), planDay, window(), healthy())
        assertTrue(decision is InterceptDecision.Show)
        assertTrue((decision as InterceptDecision.Show).showExitCountdown)
    }

    @Test
    fun `tampered snapshot degrades`() = runBlocking {
        seedSnapshot()
        val row = db.snapshotDao().get(planDay)!!
        db.snapshotDao().upsert(row.copy(planJson = row.planJson + "x"))
        snapshotRepository.invalidate(planDay)

        val decision = decider.decide(event("com.douyin"), planDay, window(), healthy())
        assertTrue(decision is InterceptDecision.Degraded)
        assertEquals("快照校验失败", (decision as InterceptDecision.Degraded).reason)
    }

    @Test
    fun `apps added during lock are blocked even though snapshot is frozen`() = runBlocking {
        seedSnapshot()
        val added = listOf(ManagedApp("com.calculator", "计算器"))

        assertTrue(
            decider.decide(event("com.calculator"), planDay, window(), healthy())
                is InterceptDecision.Ignore,
        )
        assertTrue(
            decider.decide(event("com.calculator"), planDay, window(), healthy(), added)
                is InterceptDecision.Show,
        )
    }

    @Test
    fun `app custom window only blocks inside its own time range`() = runBlocking {
        seedSnapshot()
        val outside = listOf(
            ManagedApp(
                "com.calculator",
                "计算器",
                startMinuteOfDay = 18 * 60,
                endMinuteOfDay = 19 * 60,
            ),
        )
        val inside = listOf(
            ManagedApp(
                "com.calculator",
                "计算器",
                startMinuteOfDay = 23 * 60 + 35,
                endMinuteOfDay = 23 * 60 + 45,
            ),
        )

        assertTrue(
            decider.decide(event("com.calculator"), planDay, window(), healthy(), outside)
                is InterceptDecision.Ignore,
        )
        assertTrue(
            decider.decide(event("com.calculator"), planDay, window(), healthy(), inside)
                is InterceptDecision.Show,
        )
    }

    @Test
    fun `missing snapshot degrades`() = runBlocking {
        val decision = decider.decide(event("com.douyin"), planDay, window(), healthy())
        assertTrue(decision is InterceptDecision.Degraded)
    }
}
