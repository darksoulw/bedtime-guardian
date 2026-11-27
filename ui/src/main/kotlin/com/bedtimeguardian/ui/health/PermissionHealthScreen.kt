package com.bedtimeguardian.ui.health

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bedtimeguardian.core.block.health.CapabilityId
import com.bedtimeguardian.core.block.health.CapabilityItem
import com.bedtimeguardian.core.model.CapabilityValue
import com.bedtimeguardian.ui.components.ScreenHeader
import com.bedtimeguardian.ui.components.StatusPill
import com.bedtimeguardian.ui.theme.NightBackground
import com.bedtimeguardian.ui.theme.NightDanger
import com.bedtimeguardian.ui.theme.NightPrimary
import com.bedtimeguardian.ui.theme.NightSuccess
import com.bedtimeguardian.ui.theme.NightSurface
import com.bedtimeguardian.ui.theme.NightSurfaceHigh
import com.bedtimeguardian.ui.theme.NightText
import com.bedtimeguardian.ui.theme.NightTextMuted
import com.bedtimeguardian.ui.theme.NightWarn

@Composable
fun PermissionRedBanner(
    missingCoreLabels: List<String>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (missingCoreLabels.isEmpty()) return
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(NightDanger.copy(alpha = 0.16f))
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "拦截能力缺失：${missingCoreLabels.joinToString("、")}",
                color = MaterialTheme.colorScheme.onBackground,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = "点击前往修复，此提示不可关闭",
                color = NightTextMuted,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Text(
            text = "去修复",
            color = NightDanger,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
fun PermissionHealthScreen(
    state: HealthUiState,
    onRefresh: () -> Unit,
    onOpenSettings: (CapabilityItem) -> Unit,
    onBack: () -> Unit,
    onMessageShown: () -> Unit = {},
) {
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        onMessageShown()
    }
    // 无障碍只是可选增强，不参与“必需能力”的完成度。
    val required = state.items.filter { it.id != CapabilityId.ACCESSIBILITY }
    val okCount = required.count { it.value == CapabilityValue.OK }
    val total = required.size
    val accessibilityOn = state.items
        .firstOrNull { it.id == CapabilityId.ACCESSIBILITY }
        ?.value == CapabilityValue.OK

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NightBackground),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            ScreenHeader(
                title = "权限健康",
                subtitle = "六项能力决定拦截是否可靠",
                onBack = onBack,
                trailing = {
                    TextButton(onClick = onRefresh, enabled = !state.loading) {
                        Text(if (state.loading) "检查中…" else "重新检查")
                    }
                },
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item("summary") {
                    HealthSummary(okCount = okCount, total = total, accessibilityOn = accessibilityOn)
                }
                items(state.items, key = { it.id.name }) { item ->
                    CapabilityCard(item = item, onOpenSettings = { onOpenSettings(item) })
                }
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(16.dp),
        )
    }
}

@Composable
private fun HealthSummary(okCount: Int, total: Int, accessibilityOn: Boolean) {
    val allOk = total > 0 && okCount == total
    val accent = when {
        total == 0 -> NightTextMuted
        allOk -> NightSuccess
        okCount == 0 -> NightDanger
        else -> NightWarn
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(accent.copy(alpha = 0.10f))
            .border(1.dp, accent.copy(alpha = 0.30f), RoundedCornerShape(20.dp))
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "$okCount / $total 项能力正常",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = NightText,
                )
                Text(
                    text = when {
                        total == 0 -> "正在检查…"
                        allOk && accessibilityOn -> "拦截链路完整，无障碍增强已开启"
                        allOk -> "必需能力齐全，可以放心创建计划"
                        else -> "缺少的能力会直接导致拦截失败"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = NightTextMuted,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            StatusPill(if (allOk && total > 0) "全部就绪" else "待修复", accent)
        }
        Spacer(modifier = Modifier.height(14.dp))
        val fraction = if (total == 0) 0f else okCount.toFloat() / total
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape)
                .background(NightSurfaceHigh),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(accent),
            )
        }
    }
}

@Composable
private fun CapabilityCard(
    item: CapabilityItem,
    onOpenSettings: () -> Unit,
) {
    val optional = item.id == CapabilityId.ACCESSIBILITY
    val missing = item.value != CapabilityValue.OK
    val accent = if (optional && missing) NightTextMuted else statusColor(item.value)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(NightSurface)
            .border(
                width = 1.dp,
                color = if (missing && !optional) accent.copy(alpha = 0.35f) else NightSurfaceHigh,
                shape = RoundedCornerShape(20.dp),
            )
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(accent),
            )
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                color = NightText,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 10.dp),
            )
            StatusPill(
                text = when {
                    optional && missing -> "可选"
                    optional -> "已开启"
                    else -> statusLabel(item.value)
                },
                color = accent,
            )
        }
        Text(
            text = item.purpose,
            style = MaterialTheme.typography.bodySmall,
            color = NightTextMuted,
            modifier = Modifier.padding(top = 10.dp),
        )
        if (missing) {
            Text(
                text = if (optional) "不开启也能正常拦截，只是响应会稍慢一些。" else "后果：${item.consequence}",
                style = MaterialTheme.typography.bodySmall,
                color = accent,
                modifier = Modifier.padding(top = 8.dp),
            )
            ActionButton(
                text = if (optional) "去开启（可选）" else "去设置",
                color = if (optional) NightPrimary else NightDanger,
                modifier = Modifier.padding(top = 12.dp),
                onClick = onOpenSettings,
            )
        }
    }
}

/** 按钮形式的能力入口：按下时底色加深，给出明确的点击反馈。 */
@Composable
private fun ActionButton(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val container by animateColorAsState(
        targetValue = if (pressed) color.copy(alpha = 0.42f) else color.copy(alpha = 0.16f),
        label = "capability-button-color",
    )
    Button(
        onClick = onClick,
        interactionSource = interaction,
        modifier = modifier,
        colors = ButtonDefaults.buttonColors(
            containerColor = container,
            contentColor = color,
        ),
    ) {
        Text(text, color = color)
    }
}

private fun statusLabel(value: CapabilityValue): String = when (value) {
    CapabilityValue.OK -> "可用"
    CapabilityValue.MISSING -> "缺失"
    CapabilityValue.UNKNOWN -> "未知"
}

@Composable
private fun statusColor(value: CapabilityValue): Color = when (value) {
    CapabilityValue.OK -> NightSuccess
    CapabilityValue.MISSING -> NightDanger
    CapabilityValue.UNKNOWN -> NightWarn
}
