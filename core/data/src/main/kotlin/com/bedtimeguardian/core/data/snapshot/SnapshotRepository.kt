package com.bedtimeguardian.core.data.snapshot

import com.bedtimeguardian.core.data.db.PlanDaySnapshotEntity
import com.bedtimeguardian.core.data.db.SnapshotDao
import java.util.concurrent.ConcurrentHashMap

class SnapshotRepository(
    private val dao: SnapshotDao,
    private val signer: SnapshotSigner,
) {
    private val verifiedCache = ConcurrentHashMap<String, SnapshotPayload>()

    /**
     * 冻结当日快照。同一 planDay 只写一次：已存在则校验并返回已有快照。
     */
    suspend fun freeze(payload: SnapshotPayload): SnapshotPayload {
        val existing = dao.get(payload.planDay)
        if (existing != null) {
            return verified(existing)
        }
        write(payload)
        return payload
    }

    /** 补冻结：进程错过冻结时刻时写入，并标记 lateFreeze。 */
    suspend fun freezeLate(payload: SnapshotPayload): SnapshotPayload {
        val existing = dao.get(payload.planDay)
        if (existing != null) return verified(existing)
        val late = payload.copy(lateFreeze = true)
        write(late)
        return late
    }

    suspend fun load(planDay: String): SnapshotPayload? {
        verifiedCache[planDay]?.let { return it }
        val payload = dao.get(planDay)?.let(::verified) ?: return null
        verifiedCache[planDay] = payload
        return payload
    }

    /** 外部修改数据库（测试或调试）后必须清缓存，强制重新校验签名。 */
    fun invalidate(planDay: String) {
        verifiedCache.remove(planDay)
    }

    fun invalidateAll() {
        verifiedCache.clear()
    }

    suspend fun exists(planDay: String): Boolean = dao.get(planDay) != null

    private suspend fun write(payload: SnapshotPayload) {
        val text = SnapshotJson.encode(payload)
        val hmac = try {
            signer.sign(text)
        } catch (t: SnapshotSigningUnavailableException) {
            throw t
        } catch (t: Throwable) {
            throw SnapshotSigningUnavailableException(t)
        }
        dao.upsert(
            PlanDaySnapshotEntity(
                planDay = payload.planDay,
                planJson = text,
                frozenAt = payload.frozenAtMillis,
                hmac = hmac,
                lateFreeze = payload.lateFreeze,
            ),
        )
        verifiedCache[payload.planDay] = payload
    }

    private fun verified(entity: PlanDaySnapshotEntity): SnapshotPayload {
        val valid = try {
            signer.verify(entity.planJson, entity.hmac)
        } catch (t: Throwable) {
            throw SnapshotSigningUnavailableException(t)
        }
        if (!valid) throw SnapshotTamperedException(entity.planDay)
        return SnapshotJson.decode(entity.planJson)
    }
}
