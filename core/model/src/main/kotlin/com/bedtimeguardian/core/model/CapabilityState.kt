package com.bedtimeguardian.core.model

enum class CapabilityValue {
    OK,
    MISSING,
    UNKNOWN,
}

/**
 * 六项能力的聚合状态。核心拦截能力缺失时计划进入降级；电池优化与无障碍只作提示，
 * 不改变锁定主状态（与 PRD 11.2 “无障碍被关闭不改变主状态”一致）。
 */
data class CapabilityState(
    val usageAccess: CapabilityValue = CapabilityValue.UNKNOWN,
    val overlay: CapabilityValue = CapabilityValue.UNKNOWN,
    val notifications: CapabilityValue = CapabilityValue.UNKNOWN,
    val exactAlarm: CapabilityValue = CapabilityValue.UNKNOWN,
    val batteryOptimization: CapabilityValue = CapabilityValue.UNKNOWN,
    val accessibility: CapabilityValue = CapabilityValue.UNKNOWN,
) {
    fun coreGaps(): List<String> = buildList {
        if (usageAccess != CapabilityValue.OK) add("使用情况访问")
        if (overlay != CapabilityValue.OK) add("悬浮窗")
        if (notifications != CapabilityValue.OK) add("通知")
        if (exactAlarm != CapabilityValue.OK) add("精确闹钟")
    }

    fun advisoryGaps(): List<String> = buildList {
        if (batteryOptimization != CapabilityValue.OK) add("电池优化")
        if (accessibility != CapabilityValue.OK) add("无障碍")
    }

    fun hasCoreGap(): Boolean = coreGaps().isNotEmpty()

    fun allKnownOk(): Boolean = listOf(
        usageAccess,
        overlay,
        notifications,
        exactAlarm,
        batteryOptimization,
        accessibility,
    ).all { it == CapabilityValue.OK }

    val canDetect: Boolean
        get() = usageAccess == CapabilityValue.OK

    val canCover: Boolean
        get() = overlay == CapabilityValue.OK
}
