package com.bedtimeguardian.core.block.health

import com.bedtimeguardian.core.data.repository.HealthRepository
import com.bedtimeguardian.core.data.repository.TamperRepository
import com.bedtimeguardian.core.model.CapabilityState
import com.bedtimeguardian.core.model.CapabilityValue
import com.bedtimeguardian.core.time.TimeProvider

data class HealthSnapshot(
    val items: List<CapabilityItem>,
    val capabilities: CapabilityState,
    /** 所有非 OK 项，用于健康历史。 */
    val missingItems: List<String>,
    /** 核心能力缺失项，用于首页红条与锁定页降级提示。 */
    val missingCoreLabels: List<String>,
    val checkedAt: Long,
)

class HealthMonitor(
    private val checker: CapabilityChecker,
    private val healthRepository: HealthRepository,
    private val tamperRepository: TamperRepository,
    private val timeProvider: TimeProvider,
) {
    suspend fun checkAndRecord(): HealthSnapshot {
        val items = checker.checkAll()
        val capabilities = checker.capabilityState(items)
        val now = timeProvider.wallClockMillis()

        val missingItems = items
            .filter { it.value != CapabilityValue.OK }
            .map { "${it.title}(${it.value})" }
        val missingCoreLabels = items
            .filter { it.value != CapabilityValue.OK && it.id in CORE_ABILITY_IDS }
            .map { it.title }

        val previous = healthRepository.latest()
        healthRepository.record(now, missingItems)

        if (previous != null) {
            val previousTitles = previous.missingItemsCsv
                .split(',')
                .map { it.substringBefore('(').trim() }
                .filter { it.isNotEmpty() }
                .toSet()
            items
                .filter { it.value != CapabilityValue.OK && it.title !in previousTitles }
                .forEach { item ->
                    if (item.id in CORE_ABILITY_IDS) {
                        tamperRepository.record(
                            type = "perm_revoked",
                            detectedAt = now,
                            detail = "${item.title} -> ${item.value}",
                        )
                    }
                }
        }

        return HealthSnapshot(
            items = items,
            capabilities = capabilities,
            missingItems = missingItems,
            missingCoreLabels = missingCoreLabels,
            checkedAt = now,
        )
    }

    companion object {
        private val CORE_ABILITY_IDS = setOf(
            CapabilityId.USAGE_ACCESS,
            CapabilityId.OVERLAY,
            CapabilityId.NOTIFICATIONS,
            CapabilityId.EXACT_ALARM,
        )
    }
}
