package com.bedtimeguardian.ui.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.bedtimeguardian.core.block.health.CapabilityItem
import com.bedtimeguardian.core.model.CapabilityValue
import com.bedtimeguardian.ui.theme.NightBackground
import com.bedtimeguardian.ui.theme.NightDanger
import com.bedtimeguardian.ui.theme.NightSuccess
import com.bedtimeguardian.ui.theme.NightSurface
import com.bedtimeguardian.ui.theme.NightTextMuted
import com.bedtimeguardian.ui.theme.NightWarn

private data class ValuePage(val title: String, val body: String, val note: String)

private val VALUE_PAGES = listOf(
    ValuePage(
        title = "提醒为什么总是没用",
        body = "因为关掉它只需要一次点击。系统屏幕时间、番茄钟、专注森林，最终决定权都留给“此刻的自己”。",
        note = "而此刻的你，正是最想放弃的那个。",
    ),
    ValuePage(
        title = "把决定权交给清醒时的自己",
        body = "早睡守卫让你在还清醒时创建承诺：到点后受管应用被全屏遮挡，生效期内应用内没有修改、删除或提前结束的入口。",
        note = "过去的你负责决定，现在的你只负责睡觉。",
    ),
    ValuePage(
        title = "代价必须提前说清楚",
        body = "承诺生效后，唯一撤销方式是卸载应用；卸载会清空全部计划与记录。撤销系统权限、强行停止也会被留痕，并在次日告知。",
        note = "这不是监狱，是一副你自己戴上的枷锁。",
    ),
)

@Composable
fun OnboardingScreen(
    state: OnboardingUiState,
    onNext: () -> Unit,
    onSkipValues: () -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: (CapabilityItem) -> Unit,
    onOpenAppSettings: () -> Unit,
    onConfirmBackgroundSurvival: () -> Unit,
    onComplete: () -> Unit,
    onCompleted: () -> Unit,
    onOpenPrivacy: () -> Unit,
) {
    LaunchedEffect(state.completed) {
        if (state.completed) onCompleted()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NightBackground),
    ) {
        if (!state.wizard) {
            ValuePages(
                page = state.page,
                onNext = onNext,
                onSkip = onSkipValues,
                onOpenPrivacy = onOpenPrivacy,
            )
        } else {
            PermissionWizard(
                state = state,
                onRefresh = onRefresh,
                onOpenSettings = onOpenSettings,
                onOpenAppSettings = onOpenAppSettings,
                onConfirmBackgroundSurvival = onConfirmBackgroundSurvival,
                onComplete = onComplete,
                onOpenPrivacy = onOpenPrivacy,
            )
        }
    }
}

@Composable
private fun ValuePages(
    page: Int,
    onNext: () -> Unit,
    onSkip: () -> Unit,
    onOpenPrivacy: () -> Unit,
) {
    val content = VALUE_PAGES[page]

    Column(modifier = Modifier.fillMaxSize().padding(28.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onOpenPrivacy) { Text("隐私说明") }
        }
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Column {
                Text(
                    "0${page + 1} / 0${VALUE_PAGES.size}",
                    style = MaterialTheme.typography.labelLarge,
                    color = NightTextMuted,
                )
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    content.title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    content.body,
                    style = MaterialTheme.typography.bodyLarge,
                    color = NightTextMuted,
                )
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    content.note,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(onClick = onSkip, modifier = Modifier.weight(1f)) { Text("跳过") }
            Button(onClick = onNext, modifier = Modifier.weight(1f)) {
                Text(if (page == VALUE_PAGES.size - 1) "开始权限设置" else "下一步")
            }
        }
    }
}

@Composable
private fun PermissionWizard(
    state: OnboardingUiState,
    onRefresh: () -> Unit,
    onOpenSettings: (CapabilityItem) -> Unit,
    onOpenAppSettings: () -> Unit,
    onConfirmBackgroundSurvival: () -> Unit,
    onComplete: () -> Unit,
    onOpenPrivacy: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text("权限向导", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground)
            Text(
                "每一项都写明用途与拒绝后果。可以跳过，但首页会持续显示缺失提示。",
                style = MaterialTheme.typography.bodyMedium,
                color = NightTextMuted,
                modifier = Modifier.padding(top = 6.dp),
            )
            TextButton(onClick = onOpenPrivacy) { Text("隐私说明") }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp),
        ) {
            item {
                BackgroundSurvivalCard(
                    confirmed = state.backgroundSurvivalDone,
                    onOpenSettings = onOpenAppSettings,
                    onConfirm = onConfirmBackgroundSurvival,
                )
            }
            items(state.items, key = { it.id.name }) { item ->
                PermissionCard(item, onOpenSettings)
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TextButton(onClick = onRefresh, modifier = Modifier.weight(1f)) { Text("重新检查") }
            Button(onClick = onComplete, modifier = Modifier.weight(1f)) {
                Text("完成引导")
            }
        }
    }
}

@Composable
private fun BackgroundSurvivalCard(
    confirmed: Boolean,
    onOpenSettings: () -> Unit,
    onConfirm: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
            .background(NightSurface, androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "后台存活（推荐）",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (confirmed) "已确认" else "未确认",
                color = if (confirmed) NightSuccess else NightWarn,
                style = MaterialTheme.typography.labelLarge,
            )
        }
        Text(
            "锁定中若被系统清理，守卫会失效。请允许自启动、关联启动与后台活动。",
            style = MaterialTheme.typography.bodySmall,
            color = NightTextMuted,
            modifier = Modifier.padding(top = 6.dp),
        )
        Text(
            "路径：设置 → 应用 → 早睡守卫 → 耗电详情 → 启动管理 → 关闭「自动管理」，打开三项允许。",
            style = MaterialTheme.typography.bodySmall,
            color = NightTextMuted,
            modifier = Modifier.padding(top = 4.dp),
        )
        Row {
            TextButton(onClick = onOpenSettings) { Text("去设置") }
            TextButton(onClick = onConfirm) { Text(if (confirmed) "重新确认" else "我已开启") }
        }
    }
}

@Composable
private fun PermissionCard(
    item: CapabilityItem,
    onOpenSettings: (CapabilityItem) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
            .background(NightSurface, androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                item.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = when (item.value) {
                    CapabilityValue.OK -> "已开启"
                    CapabilityValue.MISSING -> "未开启"
                    CapabilityValue.UNKNOWN -> "未知"
                },
                color = statusColor(item.value),
                style = MaterialTheme.typography.labelLarge,
            )
        }
        Text(
            item.purpose,
            style = MaterialTheme.typography.bodySmall,
            color = NightTextMuted,
            modifier = Modifier.padding(top = 6.dp),
        )
        if (item.value != CapabilityValue.OK) {
            Text(
                "拒绝后：${item.consequence}",
                style = MaterialTheme.typography.bodySmall,
                color = NightWarn,
                modifier = Modifier.padding(top = 6.dp),
            )
            TextButton(onClick = { onOpenSettings(item) }) { Text("去设置") }
        }
        HorizontalDivider(
            modifier = Modifier.padding(top = 8.dp),
            color = Color.Transparent,
        )
    }
}

@Composable
private fun statusColor(value: CapabilityValue): Color = when (value) {
    CapabilityValue.OK -> NightSuccess
    CapabilityValue.MISSING -> NightDanger
    CapabilityValue.UNKNOWN -> NightWarn
}
