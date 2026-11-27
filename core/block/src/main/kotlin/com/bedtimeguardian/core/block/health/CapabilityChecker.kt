package com.bedtimeguardian.core.block.health

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.AlarmManager
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.bedtimeguardian.core.model.CapabilityState
import com.bedtimeguardian.core.model.CapabilityValue

enum class CapabilityId {
    USAGE_ACCESS,
    OVERLAY,
    NOTIFICATIONS,
    EXACT_ALARM,
    BATTERY_OPTIMIZATION,
    ACCESSIBILITY,
}

data class CapabilityItem(
    val id: CapabilityId,
    val title: String,
    val value: CapabilityValue,
    val purpose: String,
    val consequence: String,
    val settingsIntent: Intent?,
)

interface CapabilityChecker {
    fun checkAll(): List<CapabilityItem>

    fun check(id: CapabilityId): CapabilityItem

    fun capabilityState(items: List<CapabilityItem> = checkAll()): CapabilityState
}

class AndroidCapabilityChecker(private val context: Context) : CapabilityChecker {

    override fun checkAll(): List<CapabilityItem> = CapabilityId.entries.map(::check)

    override fun check(id: CapabilityId): CapabilityItem = when (id) {
        CapabilityId.USAGE_ACCESS -> item(
            id = id,
            title = "使用情况访问",
            value = usageAccess(),
            purpose = "用来知道你现在打开的是不是被锁的那个应用；只在本机判断，不上传。",
            consequence = "无法检测前台应用，拦截能力失效，只能保留提醒。",
            intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
        )
        CapabilityId.OVERLAY -> item(
            id = id,
            title = "悬浮窗",
            value = overlay(),
            purpose = "用来在你打开受管应用时盖住屏幕；离开锁定时段后自动消失。",
            consequence = "无法覆盖屏幕，拦截降级为通知提醒。",
            intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            ),
        )
        CapabilityId.NOTIFICATIONS -> item(
            id = id,
            title = "通知",
            value = notifications(),
            purpose = "用来在告警时刻提醒你，并展示守护状态；不发广告。",
            consequence = "提醒与次晨战报无法送达，首页会显示提醒已失效。",
            intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            },
        )
        CapabilityId.EXACT_ALARM -> item(
            id = id,
            title = "精确闹钟",
            value = exactAlarm(),
            purpose = "用来准点提醒与拉起守护服务。",
            consequence = "提醒可能延迟数分钟，守护恢复变慢。",
            intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Intent(
                    Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.parse("package:${context.packageName}"),
                )
            } else {
                appDetailsIntent()
            },
        )
        CapabilityId.BATTERY_OPTIMIZATION -> item(
            id = id,
            title = "电池优化白名单",
            value = batteryOptimization(),
            purpose = "让守卫整晚在线；不影响其他应用。",
            consequence = "夜间可能被系统冻结，守护出现中断。",
            intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
        )
        CapabilityId.ACCESSIBILITY -> item(
            id = id,
            title = "无障碍增强（可选）",
            value = accessibility(),
            purpose = "让拦截更快并能自动返回桌面；不读取你的输入内容。",
            consequence = "拦截仍可用，只是时延略高、无法自动回桌面。",
            intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
        )
    }

    override fun capabilityState(items: List<CapabilityItem>): CapabilityState {
        fun valueOf(id: CapabilityId): CapabilityValue =
            items.firstOrNull { it.id == id }?.value ?: CapabilityValue.UNKNOWN

        return CapabilityState(
            usageAccess = valueOf(CapabilityId.USAGE_ACCESS),
            overlay = valueOf(CapabilityId.OVERLAY),
            notifications = valueOf(CapabilityId.NOTIFICATIONS),
            exactAlarm = valueOf(CapabilityId.EXACT_ALARM),
            batteryOptimization = valueOf(CapabilityId.BATTERY_OPTIMIZATION),
            accessibility = valueOf(CapabilityId.ACCESSIBILITY),
        )
    }

    private fun usageAccess(): CapabilityValue = safeCheck {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        }
        when (mode) {
            AppOpsManager.MODE_ALLOWED -> CapabilityValue.OK
            AppOpsManager.MODE_DEFAULT, AppOpsManager.MODE_IGNORED, AppOpsManager.MODE_ERRORED ->
                CapabilityValue.MISSING
            else -> CapabilityValue.UNKNOWN
        }
    }

    private fun overlay(): CapabilityValue = safeCheck {
        if (Settings.canDrawOverlays(context)) CapabilityValue.OK else CapabilityValue.MISSING
    }

    private fun notifications(): CapabilityValue = safeCheck {
        val enabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        val permissionGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS,
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (enabled && permissionGranted) CapabilityValue.OK else CapabilityValue.MISSING
    }

    private fun exactAlarm(): CapabilityValue = safeCheck {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            CapabilityValue.OK
        } else {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            if (alarmManager.canScheduleExactAlarms()) CapabilityValue.OK else CapabilityValue.MISSING
        }
    }

    private fun batteryOptimization(): CapabilityValue = safeCheck {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (powerManager.isIgnoringBatteryOptimizations(context.packageName)) {
            CapabilityValue.OK
        } else {
            CapabilityValue.MISSING
        }
    }

    private fun accessibility(): CapabilityValue = safeCheck {
        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        val enabled = manager.getEnabledAccessibilityServiceList(
            AccessibilityServiceInfo.FEEDBACK_ALL_MASK,
        )
        if (enabled.any { it.resolveInfo.serviceInfo.packageName == context.packageName }) {
            CapabilityValue.OK
        } else {
            CapabilityValue.MISSING
        }
    }

    private fun appDetailsIntent(): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
        }

    private fun item(
        id: CapabilityId,
        title: String,
        value: CapabilityValue,
        purpose: String,
        consequence: String,
        intent: Intent,
    ) = CapabilityItem(
        id = id,
        title = title,
        value = value,
        purpose = purpose,
        consequence = consequence,
        settingsIntent = intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )

    private fun safeCheck(block: () -> CapabilityValue): CapabilityValue =
        try {
            block()
        } catch (t: Throwable) {
            CapabilityValue.UNKNOWN
        }
}
