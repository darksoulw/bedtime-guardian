package com.bedtimeguardian.core.block.records

import com.bedtimeguardian.core.data.db.InterceptEventEntity
import com.bedtimeguardian.core.data.repository.InterceptAction
import kotlin.math.max

data class AppAttemptCount(
    val packageName: String,
    val count: Int,
)

data class SessionSummary(
    val planDay: String,
    val effective: Boolean,
    val interceptCount: Int,
    val topApps: List<AppAttemptCount>,
    val longestNoInterceptMinutes: Int,
    val degraded: Boolean,
    val interruptedMinutes: Int,
    val tamperTypes: List<String>,
)

object SessionSummaryCalculator {

    fun compute(
        planDay: String,
        plannedStart: Long,
        plannedEnd: Long,
        actualStart: Long?,
        actualEnd: Long?,
        degraded: Boolean,
        interruptMinutes: Int,
        events: List<InterceptEventEntity>,
        tamperTypes: List<String>,
        guardInterruptMinutes: Int = 0,
    ): SessionSummary {
        val blocked = events.filter { it.action == InterceptAction.BLOCKED.code }
        val sortedTimes = blocked.map { it.detectedAt }.sorted()

        val topApps = blocked
            .groupingBy { it.packageName }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .take(3)
            .map { AppAttemptCount(it.key, it.value) }

        val points = buildList {
            add(plannedStart)
            addAll(sortedTimes)
            add(actualEnd ?: plannedEnd)
        }
        val longestGap = points.zipWithNext { a, b -> max(0L, b - a) }.maxOrNull() ?: 0L

        return SessionSummary(
            planDay = planDay,
            effective = actualStart != null,
            interceptCount = blocked.size,
            topApps = topApps,
            longestNoInterceptMinutes = (longestGap / 60_000L).toInt(),
            degraded = degraded,
            interruptedMinutes = max(interruptMinutes, guardInterruptMinutes),
            tamperTypes = tamperTypes,
        )
    }
}
