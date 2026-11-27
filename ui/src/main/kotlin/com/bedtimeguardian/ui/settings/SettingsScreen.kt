package com.bedtimeguardian.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bedtimeguardian.ui.components.ChevronRow
import com.bedtimeguardian.ui.components.GroupCard
import com.bedtimeguardian.ui.components.GroupDivider
import com.bedtimeguardian.ui.components.ScreenHeader
import com.bedtimeguardian.ui.components.SectionLabel
import com.bedtimeguardian.ui.theme.NightBackground
import com.bedtimeguardian.ui.theme.NightDanger
import com.bedtimeguardian.ui.theme.NightTextMuted
import com.bedtimeguardian.ui.theme.NightWarn

@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onBack: () -> Unit,
    onOpenHealth: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onReplayOnboarding: () -> Unit,
    onSetVibrate: (Boolean) -> Unit,
    onSetNightMode: (Boolean) -> Unit,
    onClearRecords: () -> Unit,
) {
    val context = LocalContext.current
    val version = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull() ?: "1.0.0"
    var showTips by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NightBackground)
            .verticalScroll(rememberScrollState()),
    ) {
        ScreenHeader(
            title = "设置",
            subtitle = "外观、提醒与数据",
            onBack = onBack,
        )

        Column(modifier = Modifier.padding(horizontal = 20.dp)) {
            SectionLabel("外观与提醒")
            GroupCard {
                SwitchRow(
                    title = "锁定页震动",
                    subtitle = "仅首次出现时轻震动一次",
                    checked = state.settings?.vibrate ?: true,
                    onCheckedChange = onSetVibrate,
                )
                GroupDivider()
                SwitchRow(
                    title = "夜间模式",
                    subtitle = "关闭后切换为白天配色",
                    checked = state.settings?.theme != "light",
                    onCheckedChange = onSetNightMode,
                )
            }

            Spacer(modifier = Modifier.height(20.dp))
            SectionLabel("通用")
            GroupCard {
                ChevronRow(
                    title = "权限健康",
                    subtitle = "六项能力的当前状态与修复入口",
                    onClick = onOpenHealth,
                )
                GroupDivider()
                ChevronRow(
                    title = "重新观看引导",
                    subtitle = "不会清除计划与记录",
                    onClick = onReplayOnboarding,
                )
                GroupDivider()
                ChevronRow(
                    title = "隐私说明",
                    subtitle = "不联网、不采集、不上传",
                    onClick = onOpenPrivacy,
                )
                GroupDivider()
                ChevronRow(
                    title = "使用须知",
                    subtitle = "如何避免守卫被系统清理",
                    onClick = { showTips = true },
                )
            }

            Spacer(modifier = Modifier.height(20.dp))
            SectionLabel("数据")
            GroupCard {
                ChevronRow(
                    title = "清除本地记录",
                    subtitle = if (state.hasActivePlan) {
                        "承诺执行中不可清除"
                    } else {
                        "清空拦截记录、心跳与篡改留痕"
                    },
                    enabled = !state.hasActivePlan,
                    onClick = { showClearConfirm = true },
                    trailing = {
                        Text(
                            text = if (state.hasActivePlan) "锁定中" else "清除",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (state.hasActivePlan) NightWarn else NightDanger,
                        )
                    },
                )
            }

            Spacer(modifier = Modifier.height(20.dp))
            SectionLabel("关于")
            GroupCard {
                Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
                    Text(
                        text = "早睡守卫 $version",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "不声明 INTERNET 权限；不收集、不上传任何数据；卸载即清空。",
                        style = MaterialTheme.typography.bodySmall,
                        color = NightTextMuted,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }

            state.message?.let { message ->
                Spacer(modifier = Modifier.height(16.dp))
                Text(message, color = NightWarn, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("清除本地记录？") },
            text = {
                Text(
                    "将清空拦截记录、心跳与篡改留痕，清空后无法恢复。\n"
                        + "计划与权限设置不受影响。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        onClearRecords()
                    },
                ) {
                    Text("清除", color = NightDanger)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("取消") }
            },
        )
    }

    if (showTips) {
        AlertDialog(
            onDismissRequest = { showTips = false },
            title = { Text("使用须知") },
            text = {
                Text(
                    "1. 不要把「早睡守卫」从最近任务里划掉。MagicOS/HarmonyOS 等系统在未授权自启动时，会把划掉视为强行停止，"
                        + "系统会同时取消全部闹钟，任何应用都无法自行恢复。\n\n"
                        + "2. 请到「设置 → 应用 → 早睡守卫 → 耗电详情 → 启动管理」，关闭「自动管理」，打开"
                        + "「允许自启动 / 允许关联启动 / 允许后台活动」；也可在最近任务卡片上点锁图标（显示“已锁定”）。"
                        + "开启后实测划掉卡片不会中断守护。\n\n"
                        + "3. 守卫被中断时，记录页会留下中断时长与冲关记录；解锁后请重新打开应用恢复守护。",
                )
            },
            confirmButton = {
                TextButton(onClick = { showTips = false }) { Text("知道了") }
            },
        )
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = NightTextMuted,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
