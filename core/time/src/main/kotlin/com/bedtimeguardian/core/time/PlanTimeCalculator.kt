package com.bedtimeguardian.core.time

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** 时间区间，约定为左闭右开 [start, end)。 */
data class TimeWindow(val start: Instant, val end: Instant) {
    init {
        require(!end.isBefore(start)) { "end must not be before start" }
    }

    val durationMinutes: Int
        get() = ((end.toEpochMilli() - start.toEpochMilli()) / 60_000L).toInt()

    fun contains(instant: Instant): Boolean =
        !instant.isBefore(start) && instant.isBefore(end)

    fun containsMillis(millis: Long): Boolean = contains(Instant.ofEpochMilli(millis))
}

/**
 * 计划日、跨天时段与边界判定。所有计算显式接收 ZoneId，不读取设备默认时区。
 */
object PlanTimeCalculator {

    const val MINUTES_PER_DAY = 24 * 60

    /** 最短锁定 1 分钟；仅禁止开始与结束相同（0 分钟）的时段。 */
    const val MIN_LOCK_DURATION_MINUTES = 1

    fun durationMinutes(startMinuteOfDay: Int, endMinuteOfDay: Int): Int {
        require(startMinuteOfDay in 0 until MINUTES_PER_DAY) { "startMinuteOfDay out of range" }
        require(endMinuteOfDay in 0 until MINUTES_PER_DAY) { "endMinuteOfDay out of range" }
        val raw = endMinuteOfDay - startMinuteOfDay
        return when {
            raw == 0 -> 0
            raw < 0 -> raw + MINUTES_PER_DAY
            else -> raw
        }
    }

    fun isValidLockWindow(startMinuteOfDay: Int, endMinuteOfDay: Int): Boolean =
        durationMinutes(startMinuteOfDay, endMinuteOfDay) >= MIN_LOCK_DURATION_MINUTES

    /** 判断某个“一天中的分钟数”是否落在时段内（左闭右开，支持跨天）。 */
    fun minuteInWindow(minuteOfDay: Int, startMinuteOfDay: Int, endMinuteOfDay: Int): Boolean {
        val minute = ((minuteOfDay % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
        if (startMinuteOfDay == endMinuteOfDay) return false
        return if (startMinuteOfDay < endMinuteOfDay) {
            minute in startMinuteOfDay until endMinuteOfDay
        } else {
            minute >= startMinuteOfDay || minute < endMinuteOfDay
        }
    }

    /** 应用自定义时段必须完全包含在计划时段内。 */
    fun isWindowWithin(
        startMinuteOfDay: Int,
        endMinuteOfDay: Int,
        parentStart: Int,
        parentEnd: Int,
    ): Boolean {
        if (!isValidLockWindow(startMinuteOfDay, endMinuteOfDay)) return false
        var minute = startMinuteOfDay
        while (true) {
            if (!minuteInWindow(minute, parentStart, parentEnd)) return false
            minute = (minute + 1) % MINUTES_PER_DAY
            if (minute == endMinuteOfDay) return true
        }
    }

    /** 计划日取开始时刻所在的本地日期。 */
    fun planDayForStart(start: Instant, zone: ZoneId): LocalDate =
        ZonedDateTime.ofInstant(start, zone).toLocalDate()

    fun planDayKey(date: LocalDate): String = date.toString()

    fun planDayKey(instant: Instant, zone: ZoneId): String =
        planDayForStart(instant, zone).toString()

    /** 返回包含 now 的窗口所属计划日；不在任何窗口内时返回 null。 */
    fun planDayKeyContaining(
        now: Instant,
        startMinuteOfDay: Int,
        endMinuteOfDay: Int,
        zone: ZoneId,
        singleDate: LocalDate? = null,
    ): String? = windowContaining(now, startMinuteOfDay, endMinuteOfDay, zone, singleDate)
        ?.let { planDayKey(it.start, zone) }

    fun windowForDate(
        date: LocalDate,
        startMinuteOfDay: Int,
        endMinuteOfDay: Int,
        zone: ZoneId,
    ): TimeWindow {
        require(startMinuteOfDay in 0 until MINUTES_PER_DAY)
        require(endMinuteOfDay in 0 until MINUTES_PER_DAY)
        val startLocal = LocalDateTime.of(date, LocalTime.ofSecondOfDay(startMinuteOfDay * 60L))
        val endDate = if (endMinuteOfDay > startMinuteOfDay) date else date.plusDays(1)
        val endLocal = LocalDateTime.of(endDate, LocalTime.ofSecondOfDay(endMinuteOfDay * 60L))
        return TimeWindow(
            start = startLocal.atZone(zone).toInstant(),
            end = endLocal.atZone(zone).toInstant(),
        )
    }

    fun windowForPlanDay(
        planDayKey: String,
        startMinuteOfDay: Int,
        endMinuteOfDay: Int,
        zone: ZoneId,
    ): TimeWindow = windowForDate(LocalDate.parse(planDayKey), startMinuteOfDay, endMinuteOfDay, zone)

    /**
     * 返回包含 now 的锁定时段。跨天窗口可能在昨天开始，因此同时检查今天与昨天。
     * 边界为左闭右开：开始时刻属于窗口，结束时刻不属于。
     */
    fun windowContaining(
        now: Instant,
        startMinuteOfDay: Int,
        endMinuteOfDay: Int,
        zone: ZoneId,
        /** 单次计划的目标日期：只在该日期的窗口内返回非 null；null 表示每天重复。 */
        singleDate: LocalDate? = null,
    ): TimeWindow? {
        if (singleDate != null) {
            return windowForDate(singleDate, startMinuteOfDay, endMinuteOfDay, zone)
                .takeIf { it.contains(now) }
        }
        val today = ZonedDateTime.ofInstant(now, zone).toLocalDate()
        val candidates = listOf(today, today.minusDays(1))
        return candidates
            .map { windowForDate(it, startMinuteOfDay, endMinuteOfDay, zone) }
            .firstOrNull { it.contains(now) }
    }

    /**
     * 返回下一次开始时刻：单次计划只在目标日期开始前返回该时刻，过期后返回 null；
     * 每天重复时总是返回下一次（今天或明天）。
     */
    fun nextWindowStartOrNull(
        now: Instant,
        startMinuteOfDay: Int,
        endMinuteOfDay: Int,
        zone: ZoneId,
        singleDate: LocalDate? = null,
    ): Instant? {
        if (singleDate != null) {
            return windowForDate(singleDate, startMinuteOfDay, endMinuteOfDay, zone).start
                .takeIf { it.isAfter(now) }
        }
        return nextWindowStart(now, startMinuteOfDay, endMinuteOfDay, zone)
    }

    /** 单次计划的窗口（无论当前是否在其中）；每天重复时返回 null。 */
    fun singleWindow(
        singleDate: LocalDate?,
        startMinuteOfDay: Int,
        endMinuteOfDay: Int,
        zone: ZoneId,
    ): TimeWindow? = singleDate?.let { windowForDate(it, startMinuteOfDay, endMinuteOfDay, zone) }

    /** 返回下一次开始时刻；若今天尚未开始则为今天，否则为明天。 */
    fun nextWindowStart(
        now: Instant,
        startMinuteOfDay: Int,
        endMinuteOfDay: Int,
        zone: ZoneId,
    ): Instant {
        val today = ZonedDateTime.ofInstant(now, zone).toLocalDate()
        val todayWindow = windowForDate(today, startMinuteOfDay, endMinuteOfDay, zone)
        return if (now.isBefore(todayWindow.start)) {
            todayWindow.start
        } else {
            windowForDate(today.plusDays(1), startMinuteOfDay, endMinuteOfDay, zone).start
        }
    }
}
