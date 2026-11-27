package com.bedtimeguardian.core.block.detection

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import com.bedtimeguardian.core.time.TimeProvider

data class ForegroundEvent(
    val packageName: String,
    val timestampMillis: Long,
)

interface ForegroundEventSource {
    fun eventsSince(sinceMillis: Long, untilMillis: Long): List<ForegroundEvent>

    /** 当前前台包名；用于锁定开始时审计“已经在用受管应用”的场景。 */
    fun currentForeground(nowMillis: Long): String? = null
}

class UsageStatsForegroundEventSource(private val context: Context) : ForegroundEventSource {

    override fun eventsSince(sinceMillis: Long, untilMillis: Long): List<ForegroundEvent> {
        val manager = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return emptyList()
        val usageEvents = try {
            manager.queryEvents(sinceMillis, untilMillis)
        } catch (t: Throwable) {
            return emptyList()
        } ?: return emptyList()

        val event = UsageEvents.Event()
        val result = mutableListOf<ForegroundEvent>()
        while (usageEvents.hasNextEvent()) {
            usageEvents.getNextEvent(event)
            if (event.packageName.isNullOrEmpty()) continue
            if (isForegroundType(event.eventType)) {
                result.add(ForegroundEvent(event.packageName, event.timeStamp))
            }
        }
        return result
    }

    override fun currentForeground(nowMillis: Long): String? {
        val manager = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return null
        val usageEvents = try {
            manager.queryEvents(nowMillis - CURRENT_LOOKBACK_MS, nowMillis)
        } catch (t: Throwable) {
            return null
        } ?: return null

        val event = UsageEvents.Event()
        var last: String? = null
        while (usageEvents.hasNextEvent()) {
            usageEvents.getNextEvent(event)
            if (event.packageName.isNullOrEmpty()) continue
            if (isForegroundType(event.eventType)) {
                last = event.packageName
            }
        }
        return last
    }

    private fun isForegroundType(type: Int): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            type == UsageEvents.Event.ACTIVITY_RESUMED
        } else {
            @Suppress("DEPRECATION")
            type == UsageEvents.Event.MOVE_TO_FOREGROUND
        }

    private companion object {
        /**
         * 兜底查询窗口。用户可能已经在同一应用里停留数小时（没有新的前台事件），
         * 窗口太短会把“最近一次进入应用”漏掉，退回到桌面等更早的事件。
         */
        const val CURRENT_LOOKBACK_MS = 6 * 60 * 60_000L
    }
}

/**
 * 前台轮询器。亮屏 500ms、息屏 5000ms；只返回上次查询之后的新事件。
 */
class ForegroundPoller(
    private val source: ForegroundEventSource,
    private val timeProvider: TimeProvider,
    private val isScreenInteractive: () -> Boolean,
) {
    private var lastTimestampMillis: Long = 0L
    private var lastPollAtMillis: Long = 0L
    private var lastEventAtMillis: Long = 0L
    private var lastForegroundPackage: String? = null

    fun poll(): List<ForegroundEvent> {
        val now = timeProvider.wallClockMillis()
        val since = if (lastTimestampMillis == 0L) now - INITIAL_LOOKBACK_MS else lastTimestampMillis + 1
        lastPollAtMillis = now

        val events = source.eventsSince(since, now)
            .filter { it.timestampMillis > lastTimestampMillis }
            .sortedBy { it.timestampMillis }

        events.lastOrNull()?.let {
            lastTimestampMillis = it.timestampMillis
            lastEventAtMillis = it.timestampMillis
            lastForegroundPackage = it.packageName
        }
        return events
    }

    fun intervalMillis(): Long =
        if (isScreenInteractive()) ACTIVE_POLL_MS else IDLE_POLL_MS

    /** 最近一次真实前台事件里的包名；用于诊断“用的是缓存还是兜底查询”。 */
    fun cachedForeground(): String? = lastForegroundPackage

    /**
     * 当前前台包名。优先用持续轮询得到的缓存（最可靠）；
     * 缓存为空时才回源查询 UsageStats，用于进程刚启动就进入锁定的场景。
     */
    fun currentForeground(): String? =
        lastForegroundPackage ?: source.currentForeground(timeProvider.wallClockMillis())?.also {
            lastForegroundPackage = it
        }

    fun stalledForMillis(): Long {
        val reference = if (lastEventAtMillis == 0L) lastPollAtMillis else lastEventAtMillis
        if (reference == 0L) return 0L
        return timeProvider.wallClockMillis() - reference
    }

    fun reset() {
        lastTimestampMillis = 0L
        lastPollAtMillis = 0L
        lastEventAtMillis = 0L
        lastForegroundPackage = null
    }

    companion object {
        const val ACTIVE_POLL_MS = 500L
        const val IDLE_POLL_MS = 5_000L
        private const val INITIAL_LOOKBACK_MS = 10_000L
    }
}
