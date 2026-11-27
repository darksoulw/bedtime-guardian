package com.bedtimeguardian.core.block.tamper

import com.bedtimeguardian.core.time.TimeProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

data class ClockSample(
    val wallMillis: Long,
    val elapsedMillis: Long,
    val bootCount: Int,
)

sealed interface ClockCheck {
    data object Ok : ClockCheck
    data object RebootDetected : ClockCheck
    data class Tampered(val deviationSeconds: Long) : ClockCheck
}

/**
 * 墙钟与单调时钟比对。偏差超过 120 秒判定为时钟篡改；开机次数变化视为重启，重建基线。
 */
class ClockTamperDetector(
    private val thresholdSeconds: Long = DEFAULT_THRESHOLD_SECONDS,
) {
    private var previous: ClockSample? = null
    private var lastCheckElapsed: Long = Long.MIN_VALUE

    fun check(sample: ClockSample, checkIntervalMillis: Long = DEFAULT_INTERVAL_MS): ClockCheck {
        val prev = previous
        if (prev == null ||
            prev.bootCount != sample.bootCount ||
            sample.elapsedMillis < prev.elapsedMillis
        ) {
            previous = sample
            lastCheckElapsed = sample.elapsedMillis
            return ClockCheck.RebootDetected
        }
        if (sample.elapsedMillis - lastCheckElapsed < checkIntervalMillis) {
            return ClockCheck.Ok
        }

        val wallDelta = sample.wallMillis - prev.wallMillis
        val elapsedDelta = sample.elapsedMillis - prev.elapsedMillis
        val deviation = abs(wallDelta - elapsedDelta)
        lastCheckElapsed = sample.elapsedMillis

        return if (deviation > thresholdSeconds * 1_000L) {
            previous = prev.copy(elapsedMillis = sample.elapsedMillis)
            ClockCheck.Tampered(deviation / 1_000L)
        } else {
            previous = sample
            ClockCheck.Ok
        }
    }

    fun reset() {
        previous = null
        lastCheckElapsed = Long.MIN_VALUE
    }

    companion object {
        const val DEFAULT_THRESHOLD_SECONDS = 120L
        const val DEFAULT_INTERVAL_MS = 60_000L
    }
}

/**
 * 包装真实时间源：检测到时钟篡改后，不再信任墙钟，改用“最后可信墙钟 + 单调时钟增量”推算时间，
 * 使锁定时段保持封锁（fail-closed）。
 */
class TamperAwareTimeProvider(
    private val delegate: TimeProvider,
    private val detector: ClockTamperDetector = ClockTamperDetector(),
) : TimeProvider {

    private var lastTrustedWall = -1L
    private var lastTrustedElapsed = -1L
    private var tampered = false
    private val _tamperSignal = MutableStateFlow<Long?>(null)
    val tamperSignal: StateFlow<Long?> = _tamperSignal.asStateFlow()

    override fun wallClockMillis(): Long {
        val wall = delegate.wallClockMillis()
        val elapsed = delegate.elapsedRealtimeMillis()
        val boot = delegate.bootCount()

        if (lastTrustedWall < 0) {
            lastTrustedWall = wall
            lastTrustedElapsed = elapsed
            detector.check(ClockSample(wall, elapsed, boot), checkIntervalMillis = Long.MAX_VALUE)
            return wall
        }

        if (tampered) {
            val check = detector.check(
                ClockSample(wall, elapsed, boot),
                checkIntervalMillis = Long.MAX_VALUE,
            )
            if (check is ClockCheck.RebootDetected) {
                tampered = false
                lastTrustedWall = wall
                lastTrustedElapsed = elapsed
                return wall
            }
            return lastTrustedWall + (elapsed - lastTrustedElapsed)
        }

        when (val result = detector.check(ClockSample(wall, elapsed, boot))) {
            is ClockCheck.Tampered -> {
                tampered = true
                _tamperSignal.value = System.currentTimeMillis()
            }
            ClockCheck.RebootDetected -> {
                tampered = false
                lastTrustedWall = wall
                lastTrustedElapsed = elapsed
            }
            ClockCheck.Ok -> {
                lastTrustedWall = wall
                lastTrustedElapsed = elapsed
            }
        }
        return if (tampered) lastTrustedWall + (elapsed - lastTrustedElapsed) else wall
    }

    override fun elapsedRealtimeMillis(): Long = delegate.elapsedRealtimeMillis()

    override fun bootCount(): Int = delegate.bootCount()

    override fun zoneId(): ZoneId = delegate.zoneId()

    override fun now(): Instant = Instant.ofEpochMilli(wallClockMillis())

    fun isTampered(): Boolean = tampered

    fun acknowledgeSignal() {
        _tamperSignal.value = null
    }
}
