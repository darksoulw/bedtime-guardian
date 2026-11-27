package com.bedtimeguardian.ui.format

import java.util.Locale
import kotlin.math.max

fun formatClock(minuteOfDay: Int): String {
    val normalized = ((minuteOfDay % 1440) + 1440) % 1440
    return String.format(Locale.CHINA, "%02d:%02d", normalized / 60, normalized % 60)
}

fun formatCountHms(millis: Long): String {
    val totalSeconds = max(0L, millis / 1000L)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return String.format(Locale.CHINA, "%02d:%02d:%02d", hours, minutes, seconds)
}

fun formatCountdownShort(millis: Long): String {
    val totalSeconds = max(0L, millis / 1000L)
    if (totalSeconds < 60) return "${totalSeconds} 秒"
    val totalMinutes = totalSeconds / 60
    if (totalMinutes < 60) {
        val seconds = totalSeconds % 60
        return if (seconds == 0L) "${totalMinutes} 分钟" else "${totalMinutes} 分 ${seconds} 秒"
    }
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return "${hours} 小时 ${minutes} 分"
}

fun formatMmSs(millis: Long): String {
    val totalSeconds = max(0L, millis / 1000L)
    return String.format(Locale.CHINA, "%02d:%02d", totalSeconds / 60, totalSeconds % 60)
}
