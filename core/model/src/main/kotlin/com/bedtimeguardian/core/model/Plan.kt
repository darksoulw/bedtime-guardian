package com.bedtimeguardian.core.model

import com.bedtimeguardian.core.time.PlanTimeCalculator
import java.time.LocalDate

/** 重复方式：每天重复，或只生效一次。 */
enum class RepeatMode {
    DAILY,
    ONCE,
}

enum class PlanState {
    NONE,
    COOLING,
    PENDING,
    LOCKED,
    ENDED_EDITABLE,
    DEGRADED,
}

data class ManagedApp(
    val packageName: String,
    val label: String,
    val addedAtMillis: Long = 0L,
    /** 该应用单独的锁定时段；为空表示跟随整个计划时段。 */
    val startMinuteOfDay: Int? = null,
    val endMinuteOfDay: Int? = null,
) {
    val hasCustomWindow: Boolean
        get() = startMinuteOfDay != null && endMinuteOfDay != null
}

data class Plan(
    val id: Long = 0L,
    val startMinuteOfDay: Int,
    val endMinuteOfDay: Int,
    val remindLeadMinutes: Int = 30,
    val graceMinutes: Int = 0,
    val state: PlanState,
    val coolingEndAtMillis: Long? = null,
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L,
    val managedApps: List<ManagedApp> = emptyList(),
    /** 每天重复（默认）或仅生效一次。 */
    val repeatMode: RepeatMode = RepeatMode.DAILY,
    /** 单次计划的目标日期（计划日 yyyy-MM-dd）；每天重复时为 null。 */
    val singleDate: String? = null,
) {
    val isSingleRun: Boolean
        get() = repeatMode == RepeatMode.ONCE

    val singleDateValue: LocalDate?
        get() = singleDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    init {
        require(startMinuteOfDay in 0 until PlanTimeCalculator.MINUTES_PER_DAY) {
            "startMinuteOfDay out of range"
        }
        require(endMinuteOfDay in 0 until PlanTimeCalculator.MINUTES_PER_DAY) {
            "endMinuteOfDay out of range"
        }
        require(PlanTimeCalculator.isValidLockWindow(startMinuteOfDay, endMinuteOfDay)) {
            "lock window must not be zero minutes"
        }
        require(remindLeadMinutes in REMIND_LEAD_OPTIONS) { "invalid remind lead" }
        require(graceMinutes in GRACE_OPTIONS) { "invalid grace minutes" }
        require(managedApps.size <= MAX_MANAGED_APPS) { "too many managed apps" }
        if (state == PlanState.COOLING) {
            require(coolingEndAtMillis != null) { "cooling plan requires coolingEndAtMillis" }
        }
        if (repeatMode == RepeatMode.ONCE) {
            require(singleDate != null) { "single-run plan requires singleDate" }
        }
    }

    val durationMinutes: Int
        get() = PlanTimeCalculator.durationMinutes(startMinuteOfDay, endMinuteOfDay)

    val isActiveOrPending: Boolean
        get() = state == PlanState.COOLING ||
            state == PlanState.PENDING ||
            state == PlanState.LOCKED ||
            state == PlanState.DEGRADED

    companion object {
        val REMIND_LEAD_OPTIONS = setOf(0, 15, 30, 60)
        val GRACE_OPTIONS = setOf(0, 5, 10)
        const val MAX_MANAGED_APPS = 10
        const val MIN_MANAGED_APPS = 1
    }
}
