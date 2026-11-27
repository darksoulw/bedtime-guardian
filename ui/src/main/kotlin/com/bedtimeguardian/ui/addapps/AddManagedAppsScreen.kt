package com.bedtimeguardian.ui.addapps

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bedtimeguardian.core.block.apps.InstalledApp
import com.bedtimeguardian.ui.components.AppBadge
import com.bedtimeguardian.ui.components.TimePickerDialog
import com.bedtimeguardian.ui.format.formatClock
import com.bedtimeguardian.ui.theme.NightBackground
import com.bedtimeguardian.ui.theme.NightSurface
import com.bedtimeguardian.ui.theme.NightTextMuted
import com.bedtimeguardian.ui.theme.NightWarn

@Composable
fun AddManagedAppsScreen(
    state: AddManagedAppsUiState,
    onBack: () -> Unit,
    onSearch: (String) -> Unit,
    onToggle: (String) -> Unit,
    onSetWindow: (String, Int, Int) -> Unit,
    onClearWindow: (String) -> Unit,
    onSave: () -> Unit,
) {
    var windowTarget by remember { mutableStateOf<String?>(null) }
    var windowStep by remember { mutableIntStateOf(0) }
    var pendingStart by remember { mutableIntStateOf(0) }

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
            TextButton(onClick = onBack) { Text("返回") }
            Text(
                "追加受管应用",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }

        Column(modifier = Modifier.padding(horizontal = 20.dp)) {
            Text(
                text = "锁定中只能增加，不能移除。新追加的应用会在 5 秒内开始拦截。",
                style = MaterialTheme.typography.bodyMedium,
                color = NightTextMuted,
            )
            Text(
                text = "已受管 ${state.managedCount}/${com.bedtimeguardian.core.model.Plan.MAX_MANAGED_APPS} · 本次已选 ${state.selectedPackages.size}",
                style = MaterialTheme.typography.bodySmall,
                color = NightTextMuted,
                modifier = Modifier.padding(top = 6.dp),
            )
            Text(
                text = "已受管应用不可调整；新追加的应用可设置时段，允许超出计划时段——锁定时段会延长到最晚结束时间。",
                style = MaterialTheme.typography.bodySmall,
                color = NightTextMuted,
                modifier = Modifier.padding(top = 2.dp),
            )
            OutlinedTextField(
                value = state.search,
                onValueChange = onSearch,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                singleLine = true,
                placeholder = { Text("搜索应用") },
            )
        }

        if (state.loading) {
            Text(
                "正在读取已安装应用…",
                color = NightTextMuted,
                modifier = Modifier.padding(20.dp),
            )
        } else {
            val filtered = state.apps.filter {
                state.search.isBlank() ||
                    it.label.contains(state.search, ignoreCase = true) ||
                    it.packageName.contains(state.search, ignoreCase = true)
            }
            if (filtered.isEmpty()) {
                Text(
                    "没有找到可追加的应用",
                    color = NightTextMuted,
                    modifier = Modifier.padding(20.dp),
                )
            }
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            ) {
                items(filtered, key = { it.packageName }) { app ->
                    AddAppRow(
                        app = app,
                        managed = app.packageName in state.managedPackages,
                        selected = app.packageName in state.selectedPackages,
                        window = state.windows[app.packageName],
                        onClick = { onToggle(app.packageName) },
                        onEditWindow = {
                            pendingStart = state.windows[app.packageName]?.startMinuteOfDay
                                ?: state.planStartMinute
                                ?: 0
                            windowStep = 0
                            windowTarget = app.packageName
                        },
                        onClearWindow = { onClearWindow(app.packageName) },
                    )
                }
            }
        }

        Column(modifier = Modifier.padding(20.dp)) {
            state.error?.let { error ->
                Text(
                    text = error,
                    color = NightWarn,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            Button(
                onClick = onSave,
                enabled = !state.saving && state.hasChanges,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    when {
                        state.saving -> "正在保存…"
                        state.selectedPackages.isNotEmpty() -> "追加 ${state.selectedPackages.size} 个应用"
                        state.hasChanges -> "保存时段设置"
                        else -> "选择应用或设置时段"
                    },
                )
            }
        }
    }

    windowTarget?.let { packageName ->
        val label = state.apps.firstOrNull { it.packageName == packageName }?.label ?: packageName
        if (windowStep == 0) {
            TimePickerDialog(
                title = "「$label」开始时间",
                initialMinuteOfDay = pendingStart,
                onDismiss = { windowTarget = null },
                onConfirm = { start ->
                    pendingStart = start
                    windowStep = 1
                },
            )
        } else {
            TimePickerDialog(
                title = "「$label」结束时间",
                // 默认落在计划结束时刻，短时段计划也不会一打开就超出范围。
                initialMinuteOfDay = state.planEndMinute ?: (pendingStart + 60) % 1440,
                onDismiss = { windowTarget = null },
                onConfirm = { end ->
                    onSetWindow(packageName, pendingStart, end)
                    windowTarget = null
                },
            )
        }
    }
}

@Composable
private fun AddAppRow(
    app: InstalledApp,
    managed: Boolean,
    selected: Boolean,
    window: AppWindow?,
    onClick: () -> Unit,
    onEditWindow: () -> Unit,
    onClearWindow: () -> Unit,
) {
    val enabled = !managed
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Checkbox(
            checked = managed || selected,
            enabled = enabled,
            onCheckedChange = { onClick() },
        )
        AppBadge(app.label)
        Column(modifier = Modifier.weight(1f).padding(start = 8.dp)) {
            Text(
                text = app.label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onBackground
                } else {
                    NightTextMuted
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = when {
                    window != null ->
                        "时段 ${formatClock(window.startMinuteOfDay)}–${formatClock(window.endMinuteOfDay)}"
                    managed -> "已在受管中 · 跟随计划时段"
                    selected -> "跟随计划时段"
                    else -> app.packageName
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (window != null) MaterialTheme.colorScheme.primary else NightTextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // 已受管应用不可调整时段，只有待追加的应用才显示时段入口。
        if (selected && !managed) {
            TextButton(onClick = onEditWindow) { Text("时段") }
            if (window != null) {
                TextButton(onClick = onClearWindow) { Text("清除") }
            }
        }
    }
    HorizontalDivider(color = NightSurface)
}
