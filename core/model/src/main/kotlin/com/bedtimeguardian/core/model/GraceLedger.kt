package com.bedtimeguardian.core.model

/**
 * 宽限期账本：按计划日累计已用分钟，每日上限 10 分钟。
 * 账本本身不持久化，由仓库在启动时用当日已用的 `allow_event` 重建。
 */
class GraceLedger(
    private var currentPlanDay: String? = null,
    private var usedMinutes: Int = 0,
) {
    fun usedMinutes(planDay: String): Int =
        if (currentPlanDay == planDay) usedMinutes else 0

    fun remainingMinutes(planDay: String, dailyLimitMinutes: Int): Int {
        val limit = dailyLimitMinutes.coerceIn(0, DAILY_MAX_MINUTES)
        return (limit - usedMinutes(planDay)).coerceAtLeast(0)
    }

    /**
     * 申请使用宽限。返回实际授予的分钟数，0 表示当日已用尽或计划不允许宽限。
     */
    fun consume(planDay: String, requestedMinutes: Int, dailyLimitMinutes: Int): Int {
        if (currentPlanDay != planDay) {
            currentPlanDay = planDay
            usedMinutes = 0
        }
        val limit = dailyLimitMinutes.coerceIn(0, DAILY_MAX_MINUTES)
        val remaining = (limit - usedMinutes).coerceAtLeast(0)
        val granted = requestedMinutes.coerceIn(0, remaining)
        usedMinutes += granted
        return granted
    }

    fun reset() {
        currentPlanDay = null
        usedMinutes = 0
    }

    companion object {
        const val DAILY_MAX_MINUTES = 10
    }
}
