package com.bedtimeguardian.core.time

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 业务逻辑统一的时间来源。禁止在状态机、计划计算中直接调用 System.currentTimeMillis()。
 */
interface TimeProvider {
    fun wallClockMillis(): Long

    fun elapsedRealtimeMillis(): Long

    fun bootCount(): Int

    fun zoneId(): ZoneId

    fun now(): Instant = Instant.ofEpochMilli(wallClockMillis())

    fun toLocalDateTime(instant: Instant): LocalDateTime =
        LocalDateTime.ofInstant(instant, zoneId())
}

/**
 * 生产实现。单调时钟与开机次数由 Android 层注入（SystemClock.elapsedRealtime / Settings.Global.BOOT_COUNT），
 * 使本模块保持纯 JVM，可在单测中替换。
 */
class SystemTimeProvider(
    private val wallClock: () -> Long = System::currentTimeMillis,
    private val monotonic: () -> Long = { System.nanoTime() / 1_000_000L },
    private val bootCountProvider: () -> Int = { 0 },
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) : TimeProvider {
    override fun wallClockMillis(): Long = wallClock()

    override fun elapsedRealtimeMillis(): Long = monotonic()

    override fun bootCount(): Int = bootCountProvider()

    override fun zoneId(): ZoneId = zone()
}

/**
 * 可手动推进的时间源，供测试使用。墙钟与单调时钟可以独立推进，以模拟改系统时间但进程未重启。
 */
class ManualTimeProvider(
    var wallMillis: Long = 0L,
    var elapsedMillis: Long = 0L,
    var boots: Int = 1,
    var zone: ZoneId = ZoneId.of("Asia/Shanghai"),
) : TimeProvider {
    override fun wallClockMillis(): Long = wallMillis

    override fun elapsedRealtimeMillis(): Long = elapsedMillis

    override fun bootCount(): Int = boots

    override fun zoneId(): ZoneId = zone

    fun advanceMillis(deltaMillis: Long) {
        wallMillis += deltaMillis
        elapsedMillis += deltaMillis
    }

    fun advanceMinutes(minutes: Long) = advanceMillis(minutes * 60_000L)

    /** 模拟用户修改系统时间：墙钟跳变，单调时钟不变。 */
    fun setWallClock(millis: Long) {
        wallMillis = millis
    }

    /** 模拟设备重启：单调时钟归零，开机次数 +1。 */
    fun simulateReboot(wallMillis: Long = this.wallMillis) {
        this.wallMillis = wallMillis
        elapsedMillis = 0L
        boots += 1
    }
}
