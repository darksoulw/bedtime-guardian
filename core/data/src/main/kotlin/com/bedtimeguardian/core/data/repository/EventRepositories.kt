package com.bedtimeguardian.core.data.repository

import com.bedtimeguardian.core.data.db.AppDatabase
import com.bedtimeguardian.core.data.db.HealthCheckEntity
import com.bedtimeguardian.core.data.db.HeartbeatEntity
import com.bedtimeguardian.core.data.db.InterceptEventEntity
import com.bedtimeguardian.core.data.db.PackageCount
import com.bedtimeguardian.core.data.db.ReminderEventEntity
import com.bedtimeguardian.core.data.db.TamperEventEntity

enum class InterceptAction(val code: Int) {
    BLOCKED(0),
    DEGRADED_NOTIFICATION(1),
    GRACE(3),
}

enum class ReminderType(val code: Int) {
    PREVIEW(0),
    BEDTIME(1),
    FOLLOW_UP(2),
}

class InterceptRepository(private val db: AppDatabase) {
    private val dao = db.interceptDao()

    suspend fun record(
        sessionId: Long,
        packageName: String,
        detectedAt: Long,
        shownAt: Long?,
        latencyMs: Int,
        action: InterceptAction,
        degradedReason: String? = null,
        splitScreen: Boolean = false,
    ): Long = dao.insert(
        InterceptEventEntity(
            sessionId = sessionId,
            packageName = packageName,
            detectedAt = detectedAt,
            shownAt = shownAt,
            latencyMs = latencyMs,
            action = action.code,
            degradedReason = degradedReason,
            splitScreen = splitScreen,
        ),
    )

    suspend fun listBySession(sessionId: Long): List<InterceptEventEntity> =
        dao.listBySession(sessionId)

    suspend fun countBySession(sessionId: Long): Int = dao.countBySession(sessionId)

    suspend fun countBlockedBySession(sessionId: Long): Int = dao.countBlockedBySession(sessionId)

    suspend fun topPackages(sessionId: Long, limit: Int = 3): List<PackageCount> =
        dao.topPackages(sessionId, limit)

    suspend fun lastSuccessful(sessionId: Long): InterceptEventEntity? =
        dao.lastSuccessfulBySession(sessionId)

    suspend fun deleteAll() = dao.deleteAll()
}

class ReminderRepository(private val db: AppDatabase) {
    private val dao = db.reminderDao()

    suspend fun record(
        planDay: String,
        type: ReminderType,
        scheduledAt: Long,
    ): Long = dao.insert(
        ReminderEventEntity(
            planDay = planDay,
            type = type.code,
            scheduledAt = scheduledAt,
            firedAt = null,
            ackAt = null,
        ),
    )

    suspend fun markFired(id: Long, firedAt: Long, fullscreen: Boolean) =
        dao.updateFired(id, firedAt, fullscreen)

    suspend fun markAck(id: Long, ackAt: Long) = dao.updateAck(id, ackAt)

    suspend fun countAppendedFired(planDay: String): Int = dao.countAppendedFired(planDay)

    suspend fun listByPlanDay(planDay: String): List<ReminderEventEntity> = dao.listByPlanDay(planDay)

    suspend fun deleteAll() = dao.deleteAll()
}

class HealthRepository(private val db: AppDatabase) {
    private val dao = db.healthCheckDao()

    suspend fun record(checkedAt: Long, missingItems: List<String>): Long =
        dao.insert(HealthCheckEntity(checkedAt = checkedAt, missingItemsCsv = missingItems.joinToString(",")))

    suspend fun latest(): HealthCheckEntity? = dao.latest()

    suspend fun listBetween(from: Long, to: Long): List<HealthCheckEntity> = dao.listBetween(from, to)

    suspend fun deleteAll() = dao.deleteAll()
}

class TamperRepository(private val db: AppDatabase) {
    private val dao = db.tamperEventDao()

    suspend fun record(type: String, detectedAt: Long, detail: String): Long =
        dao.insert(TamperEventEntity(type = type, detectedAt = detectedAt, detail = detail))

    suspend fun listBetween(from: Long, to: Long): List<TamperEventEntity> =
        dao.listBetween(from, to)

    suspend fun deleteAll() = dao.deleteAll()
}

class HeartbeatRepository(private val db: AppDatabase) {
    private val dao = db.heartbeatDao()

    suspend fun record(ts: Long, state: String): Long =
        dao.insert(HeartbeatEntity(ts = ts, state = state))

    suspend fun latest(): HeartbeatEntity? = dao.latest()

    suspend fun listBetween(from: Long, to: Long): List<HeartbeatEntity> = dao.listBetween(from, to)

    suspend fun deleteAll() = dao.deleteAll()
}
