package com.bedtimeguardian.core.model

/**
 * 冲关计数去重：同一次冲关在 30 秒窗口内只计 1 次。
 * 窗口锚定在“计数发生时刻”，而不是最后一次事件，避免持续切换导致永远不再计数。
 * 两个受管应用互相跳转也落在同一窗口内，因此只计 1 次。
 */
class InterceptDedupe(
    private val windowMillis: Long = DEFAULT_WINDOW_MILLIS,
) {
    private var lastCountedAtMillis: Long? = null
    private var lastCountedPackage: String? = null

    fun shouldCount(packageName: String, eventAtMillis: Long): Boolean {
        val last = lastCountedAtMillis
        if (last != null && eventAtMillis - last < windowMillis) {
            return false
        }
        lastCountedAtMillis = eventAtMillis
        lastCountedPackage = packageName
        return true
    }

    fun lastCountedPackageName(): String? = lastCountedPackage

    fun reset() {
        lastCountedAtMillis = null
        lastCountedPackage = null
    }

    companion object {
        const val DEFAULT_WINDOW_MILLIS = 30_000L
    }
}
