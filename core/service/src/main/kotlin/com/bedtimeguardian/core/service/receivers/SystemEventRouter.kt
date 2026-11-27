package com.bedtimeguardian.core.service.receivers

import android.content.Intent

/** 系统广播路由：纯逻辑，便于单测覆盖所有 action。 */
object SystemEventRouter {
    private val HANDLED_ACTIONS = setOf(
        Intent.ACTION_BOOT_COMPLETED,
        Intent.ACTION_LOCKED_BOOT_COMPLETED,
        Intent.ACTION_MY_PACKAGE_REPLACED,
        Intent.ACTION_TIME_CHANGED,
        Intent.ACTION_TIMEZONE_CHANGED,
        Intent.ACTION_USER_PRESENT,
        Intent.ACTION_SCREEN_ON,
    )

    fun shouldHandle(action: String?): Boolean = action in HANDLED_ACTIONS

    fun tamperTypeFor(action: String?): String? = when (action) {
        Intent.ACTION_TIME_CHANGED -> "time_set"
        Intent.ACTION_TIMEZONE_CHANGED -> "timezone"
        else -> null
    }
}

/** 闹钟类型解析，非法值返回 null。 */
object AlarmTypeParser {
    fun parse(name: String?): com.bedtimeguardian.core.service.GuardAlarmType? =
        name?.let { value ->
            runCatching { com.bedtimeguardian.core.service.GuardAlarmType.valueOf(value) }.getOrNull()
        }
}
