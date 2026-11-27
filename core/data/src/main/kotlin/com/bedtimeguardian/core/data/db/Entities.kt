package com.bedtimeguardian.core.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "plan")
data class PlanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val startMinuteOfDay: Int,
    val endMinuteOfDay: Int,
    val remindLeadMinutes: Int,
    val graceMinutes: Int,
    /** 与 PlanState.ordinal 对应。 */
    val state: Int,
    val coolingEndAtMillis: Long?,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    /** RepeatMode.ordinal：0 每天重复 / 1 仅一次。 */
    val repeatMode: Int = 0,
    /** 单次计划的目标日期（yyyy-MM-dd）；每天重复时为 null。 */
    val singleDate: String? = null,
)

@Entity(
    tableName = "managed_app",
    primaryKeys = ["planId", "packageName"],
    foreignKeys = [
        ForeignKey(
            entity = PlanEntity::class,
            parentColumns = ["id"],
            childColumns = ["planId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("planId")],
)
data class ManagedAppEntity(
    val planId: Long,
    val packageName: String,
    val label: String,
    val addedAtMillis: Long,
    /** 该应用单独的锁定时段；null 表示跟随计划时段。 */
    val startMinuteOfDay: Int? = null,
    val endMinuteOfDay: Int? = null,
)

@Entity(tableName = "plan_day_snapshot")
data class PlanDaySnapshotEntity(
    @PrimaryKey val planDay: String,
    val planJson: String,
    val frozenAt: Long,
    val hmac: String,
    val lateFreeze: Boolean,
)

@Entity(
    tableName = "lock_session",
    indices = [Index("planDay")],
)
data class LockSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val planDay: String,
    val plannedStart: Long,
    val plannedEnd: Long,
    val actualStart: Long?,
    val actualEnd: Long?,
    /** 0 自然结束 / 1 恢复补写 / 2 中断。 */
    val endReason: Int = 0,
    val interruptMinutes: Int = 0,
    val degraded: Boolean = false,
    val graceUsedMinutes: Int = 0,
)

@Entity(
    tableName = "intercept_event",
    foreignKeys = [
        ForeignKey(
            entity = LockSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("sessionId"), Index("detectedAt")],
)
data class InterceptEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val sessionId: Long,
    val packageName: String,
    val detectedAt: Long,
    val shownAt: Long?,
    val latencyMs: Int,
    /** 0 覆盖成功 / 1 降级通知 / 3 宽限期。 */
    val action: Int,
    val degradedReason: String?,
    val splitScreen: Boolean = false,
)

@Entity(tableName = "reminder_event")
data class ReminderEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val planDay: String,
    /** 0 预告 / 1 就寝 / 2 追加。 */
    val type: Int,
    val scheduledAt: Long,
    val firedAt: Long?,
    val ackAt: Long?,
    val fullscreen: Boolean = false,
)

@Entity(tableName = "health_check", indices = [Index("checkedAt")])
data class HealthCheckEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val checkedAt: Long,
    val missingItemsCsv: String,
)

@Entity(tableName = "tamper_event", indices = [Index("detectedAt")])
data class TamperEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    /** clock_tamper / timezone / perm_revoked / a11y_lost / snapshot_tamper。 */
    val type: String,
    val detectedAt: Long,
    val detail: String,
)

@Entity(tableName = "heartbeat", indices = [Index("ts")])
data class HeartbeatEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val ts: Long,
    val state: String,
)
