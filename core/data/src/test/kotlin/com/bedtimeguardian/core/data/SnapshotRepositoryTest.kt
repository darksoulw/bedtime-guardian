package com.bedtimeguardian.core.data

import com.bedtimeguardian.core.data.db.PlanDaySnapshotEntity
import com.bedtimeguardian.core.data.db.SnapshotDao
import com.bedtimeguardian.core.data.snapshot.SnapshotJson
import com.bedtimeguardian.core.data.snapshot.SnapshotManagedApp
import com.bedtimeguardian.core.data.snapshot.SnapshotPayload
import com.bedtimeguardian.core.data.snapshot.SnapshotRepository
import com.bedtimeguardian.core.data.snapshot.SnapshotSigner
import com.bedtimeguardian.core.data.snapshot.SnapshotSigningUnavailableException
import com.bedtimeguardian.core.data.snapshot.SnapshotTamperedException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapshotRepositoryTest {

    private class FakeSnapshotDao : SnapshotDao {
        var stored: PlanDaySnapshotEntity? = null
        var upsertCount: Int = 0

        override suspend fun get(planDay: String): PlanDaySnapshotEntity? =
            stored?.takeIf { it.planDay == planDay }

        override suspend fun upsert(snapshot: PlanDaySnapshotEntity) {
            stored = snapshot
            upsertCount += 1
        }

        override suspend fun deleteAll() {
            stored = null
        }
    }

    private class FakeSigner(private val working: Boolean = true) : SnapshotSigner {
        override fun sign(payload: String): String {
            if (!working) throw SnapshotSigningUnavailableException()
            return "sig-" + payload.length + "-" + payload.hashCode()
        }

        override fun verify(payload: String, signature: String): Boolean = sign(payload) == signature
    }

    private fun payload(planDay: String = "2026-11-24") = SnapshotPayload(
        planDay = planDay,
        planId = 1L,
        startMinuteOfDay = 23 * 60 + 30,
        endMinuteOfDay = 7 * 60,
        remindLeadMinutes = 30,
        graceMinutes = 5,
        managedApps = listOf(SnapshotManagedApp("com.douyin", "抖音")),
        frozenAtMillis = 1_000L,
        lateFreeze = false,
    )

    @Test
    fun `snapshot json keeps per app windows`() {
        val original = payload().copy(
            managedApps = listOf(
                SnapshotManagedApp("com.douyin", "抖音", 23 * 60 + 35, 23 * 60 + 45),
                SnapshotManagedApp("com.game", "游戏"),
            ),
        )
        val decoded = SnapshotJson.decode(SnapshotJson.encode(original))

        assertEquals(23 * 60 + 35, decoded.managedApps[0].startMinuteOfDay)
        assertEquals(23 * 60 + 45, decoded.managedApps[0].endMinuteOfDay)
        assertNull(decoded.managedApps[1].startMinuteOfDay)
        assertNull(decoded.managedApps[1].endMinuteOfDay)
    }

    @Test
    fun `freeze writes once and later calls return existing snapshot`() = runBlocking {
        val dao = FakeSnapshotDao()
        val repo = SnapshotRepository(dao, FakeSigner())

        val first = repo.freeze(payload())
        val second = repo.freeze(payload().copy(graceMinutes = 10, frozenAtMillis = 9_999L))

        assertEquals(1, dao.upsertCount)
        assertEquals(5, second.graceMinutes)
        assertEquals(1_000L, second.frozenAtMillis)
        assertEquals(first.planDay, second.planDay)
    }

    @Test
    fun `load verifies signature`() = runBlocking {
        val dao = FakeSnapshotDao()
        val repo = SnapshotRepository(dao, FakeSigner())
        repo.freeze(payload())

        val loaded = repo.load("2026-11-24")
        assertEquals("抖音", loaded!!.managedApps.first().label)
        assertTrue(loaded.isManaged("com.douyin"))
        assertNull(repo.load("2026-11-25"))
    }

    @Test
    fun `tampered snapshot is rejected`() {
        runBlocking {
            val dao = FakeSnapshotDao()
            val repo = SnapshotRepository(dao, FakeSigner())
            repo.freeze(payload())

            val tampered = SnapshotJson.encode(payload().copy(graceMinutes = 10))
            dao.stored = dao.stored!!.copy(planJson = tampered)
            repo.invalidate("2026-11-24")

            assertThrows(SnapshotTamperedException::class.java) {
                runBlocking { repo.load("2026-11-24") }
            }
        }
    }

    @Test
    fun `signing key unavailable fails closed`() {
        runBlocking {
            val dao = FakeSnapshotDao()
            val repo = SnapshotRepository(dao, FakeSigner(working = false))

            assertThrows(SnapshotSigningUnavailableException::class.java) {
                runBlocking { repo.freeze(payload()) }
            }
            assertEquals(0, dao.upsertCount)
            assertFalse(repo.exists("2026-11-24"))
        }
    }

    @Test
    fun `late freeze marks snapshot`() = runBlocking {
        val dao = FakeSnapshotDao()
        val repo = SnapshotRepository(dao, FakeSigner())

        val late = repo.freezeLate(payload())
        assertTrue(late.lateFreeze)
        assertTrue(dao.stored!!.lateFreeze)
    }
}
