package com.bedtimeguardian.core.service.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.bedtimeguardian.core.data.di.AppGraph
import java.util.concurrent.TimeUnit

data class HeartbeatGap(
    val fromMillis: Long,
    val toMillis: Long,
) {
    val minutes: Long
        get() = (toMillis - fromMillis) / 60_000L
}

object HeartbeatAnalyzer {
    const val DEFAULT_THRESHOLD_MINUTES = 20

    fun findGaps(
        timestamps: List<Long>,
        thresholdMinutes: Int = DEFAULT_THRESHOLD_MINUTES,
    ): List<HeartbeatGap> {
        if (timestamps.size < 2) return emptyList()
        val thresholdMillis = thresholdMinutes * 60_000L
        return timestamps
            .sorted()
            .zipWithNext { previous, next ->
                if (next - previous > thresholdMillis) HeartbeatGap(previous, next) else null
            }
            .filterNotNull()
    }
}

class HeartbeatWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = try {
        val now = AppGraph.timeProvider.wallClockMillis()
        val previous = AppGraph.heartbeatRepository.latest()?.ts
        AppGraph.heartbeatRepository.record(now, "worker")

        if (previous != null) {
            val gapMinutes = (now - previous) / 60_000L
            if (gapMinutes > HeartbeatAnalyzer.DEFAULT_THRESHOLD_MINUTES) {
                val alreadyRecorded = AppGraph.tamperRepository
                    .listBetween(previous, now)
                    .any { it.type == "guard_interrupted" }
                if (!alreadyRecorded) {
                    AppGraph.tamperRepository.record(
                        type = "guard_interrupted",
                        detectedAt = now,
                        detail = "gap=${gapMinutes}min",
                    )
                }
            }
        }
        Result.success()
    } catch (t: Throwable) {
        Result.retry()
    }
}

object HeartbeatScheduler {
    private const val WORK_NAME = "guard_heartbeat"

    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<HeartbeatWorker>(15, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }
}
