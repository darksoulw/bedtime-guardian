package com.bedtimeguardian.core.data.repository

import com.bedtimeguardian.core.data.db.AppDatabase
import com.bedtimeguardian.core.data.db.LockSessionEntity
import kotlinx.coroutines.flow.Flow

enum class SessionEndReason(val code: Int) {
    NATURAL(0),
    RECOVERED(1),
    INTERRUPTED(2),
}

class SessionRepository(private val db: AppDatabase) {

    private val dao = db.sessionDao()

    suspend fun openSession(
        planDay: String,
        plannedStart: Long,
        plannedEnd: Long,
        nowMillis: Long,
    ): LockSessionEntity {
        val existing = dao.latestByPlanDay(planDay)
        if (existing != null && existing.actualEnd == null) return existing

        val id = dao.insert(
            LockSessionEntity(
                planDay = planDay,
                plannedStart = plannedStart,
                plannedEnd = plannedEnd,
                actualStart = nowMillis,
                actualEnd = null,
            ),
        )
        return requireNotNull(dao.byId(id))
    }

    suspend fun markStarted(planDay: String, actualStart: Long) {
        dao.latestByPlanDay(planDay)?.let { dao.markStarted(it.id, actualStart) }
    }

    suspend fun closeSession(
        planDay: String,
        actualEnd: Long,
        reason: SessionEndReason,
        interruptMinutes: Int,
        degraded: Boolean,
    ) {
        val session = dao.latestByPlanDay(planDay) ?: return
        dao.close(session.id, actualEnd, reason.code, interruptMinutes, degraded)
    }

    suspend fun markDegraded(planDay: String) {
        dao.latestByPlanDay(planDay)?.let { dao.markDegraded(it.id) }
    }

    suspend fun addGraceUsed(planDay: String, minutes: Int) {
        val session = dao.latestByPlanDay(planDay) ?: return
        dao.updateGraceUsed(session.id, (session.graceUsedMinutes + minutes).coerceAtLeast(0))
    }

    suspend fun graceUsed(planDay: String): Int =
        dao.latestByPlanDay(planDay)?.graceUsedMinutes ?: 0

    suspend fun latest(planDay: String): LockSessionEntity? = dao.latestByPlanDay(planDay)

    fun observeAll(): Flow<List<LockSessionEntity>> = dao.observeAll()

    suspend fun getAll(): List<LockSessionEntity> = dao.getAll()

    suspend fun deleteAll() = dao.deleteAll()
}
