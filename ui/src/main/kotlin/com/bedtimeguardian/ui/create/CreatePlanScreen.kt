package com.bedtimeguardian.ui.create

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.distinctUntilChanged
import com.bedtimeguardian.core.block.apps.InstalledApp
import com.bedtimeguardian.core.model.Plan
import com.bedtimeguardian.core.model.RepeatMode
import com.bedtimeguardian.core.time.PlanTimeCalculator
import com.bedtimeguardian.ui.components.AppBadge
import com.bedtimeguardian.ui.components.LongPressButton
import com.bedtimeguardian.ui.components.TimePickerDialog
import com.bedtimeguardian.ui.format.formatClock
import com.bedtimeguardian.ui.theme.NightBackground
import com.bedtimeguardian.ui.theme.NightPrimary
import com.bedtimeguardian.ui.theme.NightSurface
import com.bedtimeguardian.ui.theme.NightSurfaceHigh
import com.bedtimeguardian.ui.theme.NightTextMuted
import com.bedtimeguardian.ui.theme.NightWarn

@Composable
fun CreatePlanScreen(
    state: CreatePlanUiState,
    onClose: () -> Unit,
    onNext: () -> Unit,
    onBack: () -> Unit,
    onStartChange: (Int) -> Unit,
    onEndChange: (Int) -> Unit,
    onTemplate: (Int, Int) -> Unit,
    onSearch: (String) -> Unit,
    onToggleApp: (String) -> Unit,
    onRemindLead: (Int) -> Unit,
    onGrace: (Int) -> Unit,
    onAgreed: (Boolean) -> Unit,
    onSave: () -> Unit,
    onCompleted: () -> Unit,
    onQuickPlan: (Int) -> Unit = {},
    onRepeatChange: (RepeatMode) -> Unit = {},
) {
    LaunchedEffect(state.completed) {
        if (state.completed) onCompleted()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NightBackground),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onClose) { Text("关闭") }
            Text(
                text = if (state.editing) "调整计划" else "创建锁定计划",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = "步骤 ${state.step + 1}/5",
                style = MaterialTheme.typography.labelMedium,
                color = NightTextMuted,
                modifier = Modifier.padding(end = 12.dp),
            )
        }

        Box(modifier = Modifier.weight(1f)) {
            when (state.step) {
                0 -> TimeStep(state, onStartChange, onEndChange, onTemplate, onQuickPlan, onRepeatChange)
                1 -> AppsStep(state, onSearch, onToggleApp)
                2 -> RulesStep(state, onRemindLead, onGrace)
                3 -> ConsequenceStep(state)
                else -> ConfirmStep(state, onAgreed, onSave)
            }
        }

        if (state.step < 4) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (state.step > 0) {
                    TextButton(onClick = onBack, modifier = Modifier.weight(1f)) {
                        Text("上一步")
                    }
                }
                Button(
                    onClick = onNext,
                    modifier = Modifier.weight(1f),
                    enabled = state.step != 3 || state.consequenceCountdown == 0,
                ) {
                    Text(if (state.step == 3) "我已知晓，继续" else "下一步")
                }
            }
        }

        state.error?.let { error ->
            Text(
                text = error,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun TimeStep(
    state: CreatePlanUiState,
    onStartChange: (Int) -> Unit,
    onEndChange: (Int) -> Unit,
    onTemplate: (Int, Int) -> Unit,
    onQuickPlan: (Int) -> Unit,
    onRepeatChange: (RepeatMode) -> Unit,
) {
    var editingField by remember { mutableStateOf<TimeField?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
    ) {
        Text("锁定时段", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
        Text(
            "到点后受管应用会被全屏遮挡，直到结束时刻。",
            style = MaterialTheme.typography.bodyMedium,
            color = NightTextMuted,
            modifier = Modifier.padding(top = 6.dp),
        )
        Spacer(modifier = Modifier.height(24.dp))

        TimeRow(
            label = "开始",
            minuteOfDay = state.startMinuteOfDay,
            onClick = { editingField = TimeField.START },
        )
        Spacer(modifier = Modifier.height(12.dp))
        TimeRow(
            label = "结束",
            minuteOfDay = state.endMinuteOfDay,
            onClick = { editingField = TimeField.END },
        )

        Spacer(modifier = Modifier.height(18.dp))
        Text(
            "重复",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Row(
            modifier = Modifier.padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = state.repeatMode == RepeatMode.DAILY,
                onClick = { onRepeatChange(RepeatMode.DAILY) },
                label = { Text("每天重复") },
            )
            FilterChip(
                selected = state.repeatMode == RepeatMode.ONCE,
                onClick = { onRepeatChange(RepeatMode.ONCE) },
                label = { Text("仅一次") },
            )
        }
        Text(
            text = if (state.repeatMode == RepeatMode.DAILY) {
                "每天到点都会自动锁定，直到手动删除或编辑计划。"
            } else {
                "只在 ${state.singleDateHint ?: "所选日期"} 生效一次，结束后需要手动再创建。"
            },
            style = MaterialTheme.typography.bodySmall,
            color = NightTextMuted,
            modifier = Modifier.padding(top = 6.dp),
        )

        Spacer(modifier = Modifier.height(16.dp))
        val duration = PlanTimeCalculator.durationMinutes(state.startMinuteOfDay, state.endMinuteOfDay)
        Text(
            text = "时长 ${duration / 60} 小时 ${duration % 60} 分",
            color = if (duration >= PlanTimeCalculator.MIN_LOCK_DURATION_MINUTES) {
                MaterialTheme.colorScheme.onBackground
            } else {
                MaterialTheme.colorScheme.error
            },
            style = MaterialTheme.typography.bodyMedium,
        )

        Spacer(modifier = Modifier.height(24.dp))
        Text("常用模板", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onBackground)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            FilterChip(
                selected = state.startMinuteOfDay == 23 * 60 + 30 && state.endMinuteOfDay == 7 * 60,
                onClick = { onTemplate(23 * 60 + 30, 7 * 60) },
                label = { Text("23:30–07:00") },
            )
            FilterChip(
                selected = state.startMinuteOfDay == 0 && state.endMinuteOfDay == 7 * 60 + 30,
                onClick = { onTemplate(0, 7 * 60 + 30) },
                label = { Text("00:00–07:30") },
            )
        }

        Spacer(modifier = Modifier.height(26.dp))
        Text(
            "快捷设置",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            "不想手动挑时间？点一下立即生成计划，之后仍可继续调整。",
            style = MaterialTheme.typography.bodySmall,
            color = NightTextMuted,
            modifier = Modifier.padding(top = 4.dp),
        )
        Row(
            modifier = Modifier.padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            QuickPlanButton(
                title = "1 小时",
                subtitle = "2 分钟后生效",
                modifier = Modifier.weight(1f),
                onClick = { onQuickPlan(60) },
            )
            QuickPlanButton(
                title = "5 分钟",
                subtitle = "2 分钟后生效",
                modifier = Modifier.weight(1f),
                onClick = { onQuickPlan(5) },
            )
        }
    }

    editingField?.let { field ->
        TimePickerDialog(
            title = if (field == TimeField.START) "选择开始时间" else "选择结束时间",
            initialMinuteOfDay = if (field == TimeField.START) {
                state.startMinuteOfDay
            } else {
                state.endMinuteOfDay
            },
            onDismiss = { editingField = null },
            onConfirm = { minutes ->
                if (field == TimeField.START) onStartChange(minutes) else onEndChange(minutes)
                editingField = null
            },
        )
    }
}

private enum class TimeField { START, END }

@Composable
private fun TimeRow(
    label: String,
    minuteOfDay: Int,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(NightSurface)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = NightTextMuted)
        Spacer(modifier = Modifier.weight(1f))
        Text(
            text = formatClock(minuteOfDay),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "选择",
            style = MaterialTheme.typography.labelMedium,
            color = NightTextMuted,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

@Composable
private fun AppsStep(
    state: CreatePlanUiState,
    onSearch: (String) -> Unit,
    onToggleApp: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
    ) {
        Text(
            "选择受管应用",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            "已选 ${state.selectedPackages.size}/10 · 只有选中的应用会被拦截",
            style = MaterialTheme.typography.bodyMedium,
            color = NightTextMuted,
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
        )
        OutlinedTextField(
            value = state.search,
            onValueChange = onSearch,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("搜索应用") },
        )

        if (state.loading) {
            Text("正在读取已安装应用…", color = NightTextMuted, modifier = Modifier.padding(top = 16.dp))
        } else {
            val filtered = state.apps.filter {
                state.search.isBlank() ||
                    it.label.contains(state.search, ignoreCase = true) ||
                    it.packageName.contains(state.search, ignoreCase = true)
            }
            if (filtered.isEmpty()) {
                Text(
                    "未找到可锁定应用",
                    color = NightTextMuted,
                    modifier = Modifier.padding(top = 24.dp),
                )
            }
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(filtered, key = { it.packageName }) { app ->
                    AppRow(
                        app = app,
                        selected = app.packageName in state.selectedPackages,
                        onClick = { onToggleApp(app.packageName) },
                    )
                }
            }
        }
    }
}

@Composable
private fun AppRow(
    app: InstalledApp,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = selected, onCheckedChange = { onClick() })
        AppBadge(app.label)
        Column(modifier = Modifier.padding(start = 10.dp)) {
            Text(app.label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onBackground)
            Text(app.packageName, style = MaterialTheme.typography.bodySmall, color = NightTextMuted)
        }
    }
    HorizontalDivider(color = NightSurface)
}

@Composable
private fun RulesStep(
    state: CreatePlanUiState,
    onRemindLead: (Int) -> Unit,
    onGrace: (Int) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
    ) {
        Text("提醒与宽限", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)

        Spacer(modifier = Modifier.height(24.dp))
        Text("提前多久提醒", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onBackground)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            listOf(0, 15, 30, 60).forEach { minutes ->
                FilterChip(
                    selected = state.remindLeadMinutes == minutes,
                    onClick = { onRemindLead(minutes) },
                    label = { Text(if (minutes == 0) "不提醒" else "$minutes 分钟") },
                )
            }
        }
        Text(
            "提醒与封锁相互独立：即使忽略提醒，到点仍会锁定。",
            style = MaterialTheme.typography.bodySmall,
            color = NightTextMuted,
            modifier = Modifier.padding(top = 8.dp),
        )

        Spacer(modifier = Modifier.height(28.dp))
        Text("每晚宽限期", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onBackground)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            listOf(0, 5, 10).forEach { minutes ->
                FilterChip(
                    selected = state.graceMinutes == minutes,
                    onClick = { onGrace(minutes) },
                    label = { Text(if (minutes == 0) "无" else "$minutes 分钟") },
                )
            }
        }
        Text(
            "进入锁定时段后仍可使用受管应用的额外分钟数，每日累计上限 10 分钟。",
            style = MaterialTheme.typography.bodySmall,
            color = NightTextMuted,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun ConsequenceStep(state: CreatePlanUiState) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
    ) {
        Text("请先读完这些后果", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
        Spacer(modifier = Modifier.height(16.dp))
        listOf(
            "生效期内不能修改时段、受管应用或宽限期。",
            "生效期内不能删除计划，也不能提前结束。",
            "唯一撤销方式是卸载应用，卸载会清空全部记录。",
            "系统级逃生通道（撤销权限、强行停止、卸载）会留下记录，并在次日告知。",
        ).forEach { line ->
            Row(modifier = Modifier.padding(vertical = 8.dp)) {
                Text("·", color = NightWarn, modifier = Modifier.padding(end = 8.dp))
                Text(line, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onBackground)
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
        if (state.consequenceCountdown > 0) {
            Text(
                "请仔细阅读（${state.consequenceCountdown} 秒）",
                color = NightTextMuted,
                style = MaterialTheme.typography.bodyMedium,
            )
        } else {
            Text("已阅读完毕，可以继续。", color = NightTextMuted, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun ConfirmStep(
    state: CreatePlanUiState,
    onAgreed: (Boolean) -> Unit,
    onSave: () -> Unit,
) {
    val selected = state.apps.filter { it.packageName in state.selectedPackages }
    val names = selected.take(3).joinToString("、") { it.label } +
        if (selected.size > 3) " 等 ${selected.size} 个" else ""

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
    ) {
        Text("最后确认", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
        Spacer(modifier = Modifier.height(16.dp))
        Card(
            colors = CardDefaults.cardColors(containerColor = NightSurface),
            shape = RoundedCornerShape(20.dp),
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    "${formatClock(state.startMinuteOfDay)} – ${formatClock(state.endMinuteOfDay)}",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    names.ifBlank { "未选择应用" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = NightTextMuted,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Text(
                    "提前 ${state.remindLeadMinutes} 分钟提醒 · 宽限 ${state.graceMinutes} 分钟",
                    style = MaterialTheme.typography.bodySmall,
                    color = NightTextMuted,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onAgreed(!state.agreed) }
                .padding(top = 20.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Checkbox(checked = state.agreed, onCheckedChange = onAgreed)
            Text(
                text = "我已知晓，并自愿在 ${formatClock(state.startMinuteOfDay)} 后失去这 ${selected.size} 个应用在锁定时段的使用权。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(top = 12.dp),
            )
        }

        Spacer(modifier = Modifier.height(20.dp))
        LongPressButton(
            text = if (state.saving) "保存中…" else "锁定我的承诺（长按 2 秒）",
            onLongPressComplete = onSave,
            enabled = state.agreed && !state.saving,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "提前松手将取消。保存后进入 1 分钟冷静期，期间可撤销，也可在首页点「确定」立即结束冷静期。",
            style = MaterialTheme.typography.bodySmall,
            color = NightTextMuted,
            modifier = Modifier.padding(top = 10.dp),
        )
    }
}

/** 快捷设置按钮：点一下按“2 分钟后生效 + 指定时长”填好时段。 */
@Composable
private fun QuickPlanButton(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val container by animateColorAsState(
        targetValue = if (pressed) {
            NightPrimary.copy(alpha = 0.40f)
        } else {
            NightPrimary.copy(alpha = 0.14f)
        },
        label = "quick-plan-button-color",
    )
    Button(
        onClick = onClick,
        interactionSource = interaction,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = container,
            contentColor = NightPrimary,
        ),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = NightPrimary,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = NightTextMuted,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}
