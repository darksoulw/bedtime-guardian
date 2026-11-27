package com.bedtimeguardian.core.data.repository

import androidx.room.withTransaction
import com.bedtimeguardian.core.data.db.AppDatabase
import com.bedtimeguardian.core.data.db.ManagedAppEntity
import com.bedtimeguardian.core.data.db.PlanEntity
import com.bedtimeguardian.core.model.ManagedApp
import com.bedtimeguardian.core.model.Plan
import com.bedtimeguardian.core.model.PlanState
import com.bedtimeguardian.core.model.RepeatMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

class PlanRepository(private val db: AppDatabase) {

    private val planDao = db.planDao()
    private val managedAppDao = db.managedAppDao()

    fun observePlan(): Flow<Plan?> =
        planDao.observeLatest().flatMapLatest { entity ->
            if (entity == null) {
                flowOf(null)
            } else {
                managedAppDao.observeByPlan(entity.id).map { apps ->
                    entity.toDomain(apps)
                }
            }
        }

    suspend fun getPlan(): Plan? {
        val entity = planDao.latest() ?: return null
        return entity.toDomain(managedAppDao.getByPlan(entity.id))
    }

    /** V1.0 单计划：保存新计划时先清空旧计划。 */
    suspend fun saveNewPlan(plan: Plan, apps: List<ManagedApp>): Long = db.withTransaction {
        planDao.deleteAll()
        val planId = planDao.insert(plan.copy(id = 0L).toEntity())
        managedAppDao.insertAll(apps.map { it.toEntity(planId) })
        planId
    }

    suspend fun updatePlan(plan: Plan, apps: List<ManagedApp>) = db.withTransaction {
        planDao.update(plan.toEntity())
        managedAppDao.deleteByPlan(plan.id)
        managedAppDao.insertAll(apps.map { it.toEntity(plan.id) })
    }

    /**
     * 锁定期追加受管应用：只增不减。
     * 已存在的包名会被忽略，返回真正写入的数量。
     */
    suspend fun addManagedApps(
        planId: Long,
        apps: List<ManagedApp>,
        nowMillis: Long,
    ): Int = db.withTransaction {
        val existing = managedAppDao.getByPlan(planId).map { it.packageName }.toSet()
        val toInsert = apps
            .filter { it.packageName !in existing }
            .distinctBy { it.packageName }
        if (toInsert.isNotEmpty()) {
            managedAppDao.insertAll(toInsert.map { it.toEntity(planId) })
            planDao.touch(planId, nowMillis)
        }
        toInsert.size
    }

    /** 修改某个受管应用的自定义时段；null 表示恢复为跟随计划时段。 */
    suspend fun setManagedAppWindow(
        planId: Long,
        packageName: String,
        startMinuteOfDay: Int?,
        endMinuteOfDay: Int?,
        nowMillis: Long,
    ) {
        db.withTransaction {
            managedAppDao.updateWindow(planId, packageName, startMinuteOfDay, endMinuteOfDay)
            planDao.touch(planId, nowMillis)
        }
    }

    /** 锁定中追加应用导致时段延长时，只更新计划的起止分钟。 */
    suspend fun updateWindow(
        planId: Long,
        startMinuteOfDay: Int,
        endMinuteOfDay: Int,
        nowMillis: Long,
    ) {
        planDao.updateWindow(planId, startMinuteOfDay, endMinuteOfDay, nowMillis)
    }

    suspend fun updateState(
        planId: Long,
        state: PlanState,
        coolingEndAtMillis: Long?,
        nowMillis: Long,
    ) {
        planDao.updateState(planId, state.ordinal, coolingEndAtMillis, nowMillis)
    }

    suspend fun deletePlan() {
        planDao.deleteAll()
    }
}

private fun PlanEntity.toDomain(apps: List<ManagedAppEntity>): Plan = Plan(
    id = id,
    startMinuteOfDay = startMinuteOfDay,
    endMinuteOfDay = endMinuteOfDay,
    remindLeadMinutes = remindLeadMinutes,
    graceMinutes = graceMinutes,
    state = PlanState.entries.getOrElse(state) { PlanState.PENDING },
    coolingEndAtMillis = coolingEndAtMillis,
    createdAtMillis = createdAtMillis,
    updatedAtMillis = updatedAtMillis,
    repeatMode = RepeatMode.entries.getOrElse(repeatMode) { RepeatMode.DAILY },
    singleDate = singleDate,
    managedApps = apps.map {
        ManagedApp(
            packageName = it.packageName,
            label = it.label,
            addedAtMillis = it.addedAtMillis,
            startMinuteOfDay = it.startMinuteOfDay,
            endMinuteOfDay = it.endMinuteOfDay,
        )
    },
)

private fun Plan.toEntity(): PlanEntity = PlanEntity(
    id = id,
    startMinuteOfDay = startMinuteOfDay,
    endMinuteOfDay = endMinuteOfDay,
    remindLeadMinutes = remindLeadMinutes,
    graceMinutes = graceMinutes,
    state = state.ordinal,
    coolingEndAtMillis = coolingEndAtMillis,
    createdAtMillis = createdAtMillis,
    updatedAtMillis = updatedAtMillis,
    repeatMode = repeatMode.ordinal,
    singleDate = singleDate,
)

private fun ManagedApp.toEntity(planId: Long): ManagedAppEntity = ManagedAppEntity(
    planId = planId,
    packageName = packageName,
    label = label,
    addedAtMillis = addedAtMillis,
    startMinuteOfDay = startMinuteOfDay,
    endMinuteOfDay = endMinuteOfDay,
)
