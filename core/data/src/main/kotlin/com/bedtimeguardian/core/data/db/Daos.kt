package com.bedtimeguardian.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface PlanDao {
    @Query("SELECT * FROM plan ORDER BY id DESC LIMIT 1")
    suspend fun latest(): PlanEntity?

    @Query("SELECT * FROM plan ORDER BY id DESC LIMIT 1")
    fun observeLatest(): Flow<PlanEntity?>

    @Insert
    suspend fun insert(plan: PlanEntity): Long

    @Update
    suspend fun update(plan: PlanEntity)

    @Query(
        "UPDATE plan SET state = :state, coolingEndAtMillis = :coolingEnd, updatedAtMillis = :updatedAt WHERE id = :id",
    )
    suspend fun updateState(
        id: Long,
        state: Int,
        coolingEnd: Long?,
        updatedAt: Long,
    )

    @Query("UPDATE plan SET updatedAtMillis = :updatedAt WHERE id = :id")
    suspend fun touch(id: Long, updatedAt: Long)

    @Query(
        "UPDATE plan SET startMinuteOfDay = :start, endMinuteOfDay = :end, updatedAtMillis = :updatedAt WHERE id = :id",
    )
    suspend fun updateWindow(
        id: Long,
        start: Int,
        end: Int,
        updatedAt: Long,
    )

    @Query("DELETE FROM plan WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM plan")
    suspend fun deleteAll()
}

@Dao
interface ManagedAppDao {
    @Query("SELECT * FROM managed_app WHERE planId = :planId ORDER BY addedAtMillis ASC")
    suspend fun getByPlan(planId: Long): List<ManagedAppEntity>

    @Query("SELECT * FROM managed_app WHERE planId = :planId ORDER BY addedAtMillis ASC")
    fun observeByPlan(planId: Long): Flow<List<ManagedAppEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(apps: List<ManagedAppEntity>)

    @Query("DELETE FROM managed_app WHERE planId = :planId")
    suspend fun deleteByPlan(planId: Long)

    @Query(
        "UPDATE managed_app SET startMinuteOfDay = :start, endMinuteOfDay = :end " +
            "WHERE planId = :planId AND packageName = :packageName",
    )
    suspend fun updateWindow(
        planId: Long,
        packageName: String,
        start: Int?,
        end: Int?,
    )
}

@Dao
interface SnapshotDao {
    @Query("SELECT * FROM plan_day_snapshot WHERE planDay = :planDay")
    suspend fun get(planDay: String): PlanDaySnapshotEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(snapshot: PlanDaySnapshotEntity)

    @Query("DELETE FROM plan_day_snapshot")
    suspend fun deleteAll()
}

@Dao
interface SessionDao {
    @Query("SELECT * FROM lock_session WHERE planDay = :planDay ORDER BY id DESC LIMIT 1")
    suspend fun latestByPlanDay(planDay: String): LockSessionEntity?

    @Query("SELECT * FROM lock_session WHERE planDay = :planDay ORDER BY id DESC LIMIT 1")
    fun observeByPlanDay(planDay: String): Flow<LockSessionEntity?>

    @Query("SELECT * FROM lock_session ORDER BY plannedStart DESC")
    fun observeAll(): Flow<List<LockSessionEntity>>

    @Query("SELECT * FROM lock_session ORDER BY plannedStart DESC")
    suspend fun getAll(): List<LockSessionEntity>

    @Query("SELECT * FROM lock_session WHERE id = :id")
    suspend fun byId(id: Long): LockSessionEntity?

    @Insert
    suspend fun insert(session: LockSessionEntity): Long

    @Query(
        "UPDATE lock_session SET actualEnd = :actualEnd, endReason = :endReason, interruptMinutes = :interruptMinutes, degraded = :degraded WHERE id = :id",
    )
    suspend fun close(
        id: Long,
        actualEnd: Long,
        endReason: Int,
        interruptMinutes: Int,
        degraded: Boolean,
    )

    @Query("UPDATE lock_session SET actualStart = :actualStart WHERE id = :id")
    suspend fun markStarted(id: Long, actualStart: Long)

    @Query("UPDATE lock_session SET degraded = 1 WHERE id = :id")
    suspend fun markDegraded(id: Long)

    @Query("UPDATE lock_session SET graceUsedMinutes = :minutes WHERE id = :id")
    suspend fun updateGraceUsed(id: Long, minutes: Int)

    @Query("DELETE FROM lock_session")
    suspend fun deleteAll()
}

data class PackageCount(
    val packageName: String,
    val count: Int,
)

@Dao
interface InterceptDao {
    @Insert
    suspend fun insert(event: InterceptEventEntity): Long

    @Insert
    suspend fun insertAll(events: List<InterceptEventEntity>)

    @Query("SELECT * FROM intercept_event WHERE sessionId = :sessionId ORDER BY detectedAt ASC")
    suspend fun listBySession(sessionId: Long): List<InterceptEventEntity>

    @Query("SELECT COUNT(*) FROM intercept_event WHERE sessionId = :sessionId")
    suspend fun countBySession(sessionId: Long): Int

    @Query("SELECT COUNT(*) FROM intercept_event WHERE sessionId = :sessionId AND action = 0")
    suspend fun countBlockedBySession(sessionId: Long): Int

    @Query(
        "SELECT packageName, COUNT(*) AS count FROM intercept_event WHERE sessionId = :sessionId GROUP BY packageName ORDER BY count DESC LIMIT :limit",
    )
    suspend fun topPackages(sessionId: Long, limit: Int): List<PackageCount>

    @Query("SELECT * FROM intercept_event WHERE sessionId = :sessionId AND action = 0 ORDER BY detectedAt DESC LIMIT 1")
    suspend fun lastSuccessfulBySession(sessionId: Long): InterceptEventEntity?

    @Query("DELETE FROM intercept_event")
    suspend fun deleteAll()
}

@Dao
interface ReminderDao {
    @Insert
    suspend fun insert(event: ReminderEventEntity): Long

    @Query("UPDATE reminder_event SET ackAt = :ackAt WHERE id = :id")
    suspend fun updateAck(id: Long, ackAt: Long)

    @Query("UPDATE reminder_event SET firedAt = :firedAt, fullscreen = :fullscreen WHERE id = :id")
    suspend fun updateFired(id: Long, firedAt: Long, fullscreen: Boolean)

    @Query("SELECT * FROM reminder_event WHERE planDay = :planDay AND type = :type ORDER BY id ASC")
    suspend fun listByPlanDayType(planDay: String, type: Int): List<ReminderEventEntity>

    @Query("SELECT COUNT(*) FROM reminder_event WHERE planDay = :planDay AND type = 2 AND firedAt IS NOT NULL")
    suspend fun countAppendedFired(planDay: String): Int

    @Query("SELECT * FROM reminder_event WHERE planDay = :planDay ORDER BY id ASC")
    suspend fun listByPlanDay(planDay: String): List<ReminderEventEntity>

    @Query("DELETE FROM reminder_event")
    suspend fun deleteAll()
}

@Dao
interface HealthCheckDao {
    @Insert
    suspend fun insert(check: HealthCheckEntity): Long

    @Query("SELECT * FROM health_check ORDER BY checkedAt DESC LIMIT 1")
    suspend fun latest(): HealthCheckEntity?

    @Query("SELECT * FROM health_check WHERE checkedAt BETWEEN :from AND :to ORDER BY checkedAt ASC")
    suspend fun listBetween(from: Long, to: Long): List<HealthCheckEntity>

    @Query("DELETE FROM health_check")
    suspend fun deleteAll()
}

@Dao
interface TamperEventDao {
    @Insert
    suspend fun insert(event: TamperEventEntity): Long

    @Query("SELECT * FROM tamper_event WHERE detectedAt BETWEEN :from AND :to ORDER BY detectedAt ASC")
    suspend fun listBetween(from: Long, to: Long): List<TamperEventEntity>

    @Query("DELETE FROM tamper_event")
    suspend fun deleteAll()
}

@Dao
interface HeartbeatDao {
    @Insert
    suspend fun insert(heartbeat: HeartbeatEntity): Long

    @Query("SELECT * FROM heartbeat ORDER BY ts DESC LIMIT 1")
    suspend fun latest(): HeartbeatEntity?

    @Query("SELECT * FROM heartbeat WHERE ts BETWEEN :from AND :to ORDER BY ts ASC")
    suspend fun listBetween(from: Long, to: Long): List<HeartbeatEntity>

    @Query("DELETE FROM heartbeat")
    suspend fun deleteAll()
}
