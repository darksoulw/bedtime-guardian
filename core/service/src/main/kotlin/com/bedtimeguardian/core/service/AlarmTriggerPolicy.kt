package com.bedtimeguardian.core.service

import java.time.Instant

object AlarmTriggerPolicy {
    const val RECOVERY_GRACE_MS = 120_000L

    /**
     * 返回实际应注册的触发时刻；null 表示该闹钟应跳过。
     * 就寝与追加提醒在过期 2 分钟内允许补发一次，避免服务晚启动导致 T0 提醒丢失。
     */
    fun effectiveTrigger(
        type: GuardAlarmType,
        triggerAt: Instant,
        now: Instant,
        graceMs: Long = RECOVERY_GRACE_MS,
        /**
         * 是否允许补发刚过期的提醒。
         * 闹钟接收器里必须传 false：该提醒刚刚投递过，再按 now+1s 重排会形成
         * “投递→重排→再投递”的自激发循环（实测每 5 秒一次，持续 2 分钟）。
         */
        allowRecovery: Boolean = true,
    ): Instant? {
        if (triggerAt.isAfter(now)) return triggerAt
        val lateBy = now.toEpochMilli() - triggerAt.toEpochMilli()
        return if (allowRecovery && isRecoverable(type) && lateBy in 0..graceMs) {
            now.plusSeconds(1)
        } else {
            null
        }
    }

    fun isRecoverable(type: GuardAlarmType): Boolean =
        type == GuardAlarmType.BEDTIME ||
            type == GuardAlarmType.FOLLOW_UP_1 ||
            type == GuardAlarmType.FOLLOW_UP_2 ||
            type == GuardAlarmType.FOLLOW_UP_3
}
