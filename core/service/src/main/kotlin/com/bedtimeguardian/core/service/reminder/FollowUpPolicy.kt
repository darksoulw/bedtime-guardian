package com.bedtimeguardian.core.service.reminder

object FollowUpPolicy {
    const val MAX_FOLLOW_UPS = 3
    private const val BEFORE_BEDTIME_LOOKBACK_MS = 2 * 60 * 60_000L

    /**
     * 追加提醒规则：
     * 1. 已确认（我去睡了）后不再追加；
     * 2. 已发送 3 次后不再追加；
     * 3. T0 前 2 小时内打开过本应用，视为已感知，跳过追加；
     * 4. 其余情况发送。
     */
    fun shouldSend(
        acknowledged: Boolean,
        appendedFiredCount: Int,
        lastAppForegroundAt: Long,
        bedtimeAtMillis: Long,
    ): Boolean {
        if (acknowledged) return false
        if (appendedFiredCount >= MAX_FOLLOW_UPS) return false
        if (lastAppForegroundAt in (bedtimeAtMillis - BEFORE_BEDTIME_LOOKBACK_MS) until bedtimeAtMillis) {
            return false
        }
        return true
    }
}
