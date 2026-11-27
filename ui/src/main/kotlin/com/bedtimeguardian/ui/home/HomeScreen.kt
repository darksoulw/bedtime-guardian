package com.bedtimeguardian.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bedtimeguardian.core.model.Plan
import com.bedtimeguardian.core.model.PlanState
import com.bedtimeguardian.core.time.PlanTimeCalculator
import com.bedtimeguardian.ui.components.ChevronRow
import com.bedtimeguardian.ui.components.GroupCard
import com.bedtimeguardian.ui.components.GroupDivider
import com.bedtimeguardian.ui.components.IconBadge
import com.bedtimeguardian.ui.components.StatusPill
import com.bedtimeguardian.ui.format.formatClock
import com.bedtimeguardian.ui.format.formatCountHms
import com.bedtimeguardian.ui.format.formatCountdownShort
import com.bedtimeguardian.ui.format.formatMmSs
import com.bedtimeguardian.ui.health.PermissionRedBanner
import com.bedtimeguardian.ui.theme.NightBackground
import com.bedtimeguardian.ui.theme.NightDanger
import com.bedtimeguardian.ui.theme.NightPrimary
import com.bedtimeguardian.ui.theme.NightSuccess
import com.bedtimeguardian.ui.theme.NightSurface
import com.bedtimeguardian.ui.theme.NightText
import com.bedtimeguardian.ui.theme.NightTextMuted
import com.bedtimeguardian.ui.theme.NightWarn
import java.time.Instant
import java.time.ZoneId

@Composable
fun HomeScreen(
    state: HomeUiState,
    onCreatePlan: () -> Unit,
    onEditPlan: () -> Unit,
    onOpenHealth: () -> Unit,
    onOpenRecords: () -> Unit,
    onOpenSettings: () -> Unit,
    onRevokeCooling: () -> Unit,
    onConfirmCooling: () -> Unit,
    onDeletePlan: () -> Unit,
    onAddApps: () -> Unit,
) {
    val missing = state.health?.missingCoreLabels.orEmpty()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NightBackground)
            .verticalScroll(rememberScrollState()),
    ) {
        PermissionRedBanner(missingCoreLabels = missing, onClick = onOpenHealth)

        HeroHeader()

        Column(modifier = Modifier.padding(horizontal = 20.dp)) {
            StatusCard(
                state = state,
                onCreatePlan = onCreatePlan,
                onEditPlan = onEditPlan,
                onRevokeCooling = onRevokeCooling,
                onConfirmCooling = onConfirmCooling,
                onDeletePlan = onDeletePlan,
                onAddApps = onAddApps,
            )

            Spacer(modifier = Modifier.height(20.dp))
            GroupCard {
                ChevronRow(
                    title = "权限健康",
                    subtitle = if (missing.isEmpty()) "六项能力正常" else "缺少${missing.joinToString("、")}",
                    onClick = onOpenHealth,
                    leading = {
                        IconBadge(tint = NightPrimary) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = NightPrimary,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    },
                )
                GroupDivider()
                ChevronRow(
                    title = "拦截记录",
                    subtitle = "查看历史冲关、降级与中断",
                    onClick = onOpenRecords,
                    leading = {
                        IconBadge(tint = NightSuccess) {
                            Icon(
                                imageVector = Icons.Filled.List,
                                contentDescription = null,
                                tint = NightSuccess,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    },
                )
                GroupDivider()
                ChevronRow(
                    title = "设置",
                    subtitle = "提醒、隐私与关于",
                    onClick = onOpenSettings,
                    leading = {
                        IconBadge(tint = NightTextMuted) {
                            Icon(
                                imageVector = Icons.Filled.Settings,
                                contentDescription = null,
                                tint = NightTextMuted,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    },
                )
            }

            state.error?.let { error ->
                Spacer(modifier = Modifier.height(16.dp))
                Text(text = error, color = MaterialTheme.colorScheme.error)
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun HeroHeader() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(
                        NightPrimary.copy(alpha = 0.20f),
                        NightPrimary.copy(alpha = 0.04f),
                        Color.Transparent,
                    ),
                ),
            )
            .padding(horizontal = 20.dp, vertical = 24.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(NightPrimary.copy(alpha = 0.20f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "守",
                    color = NightPrimary,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Column(modifier = Modifier.padding(start = 14.dp)) {
                Text(
                    text = "早睡守卫",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = "把决定权交给清醒时的自己",
                    style = MaterialTheme.typography.bodyMedium,
                    color = NightTextMuted,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
    }
}

@Composable
private fun StatusCard(
    state: HomeUiState,
    onCreatePlan: () -> Unit,
    onEditPlan: () -> Unit,
    onRevokeCooling: () -> Unit,
    onConfirmCooling: () -> Unit,
    onDeletePlan: () -> Unit,
    onAddApps: () -> Unit,
) {
    val plan = state.plan
    val effective = state.status?.effectiveState ?: plan?.state ?: PlanState.NONE
    val isLocked = effective == PlanState.LOCKED || effective == PlanState.DEGRADED
    val zone = ZoneId.systemDefault()
    val now = Instant.ofEpochMilli(state.nowMillis)

    val accent = when (effective) {
        PlanState.LOCKED, PlanState.DEGRADED -> NightPrimary
        PlanState.COOLING -> NightWarn
        PlanState.ENDED_EDITABLE -> NightSuccess
        else -> NightPrimary
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.verticalGradient(
                    listOf(
                        accent.copy(alpha = if (isLocked) 0.20f else 0.10f),
                        NightSurface,
                        NightSurface,
                    ),
                ),
            )
            .border(
                width = 1.dp,
                color = accent.copy(alpha = 0.28f),
                shape = RoundedCornerShape(24.dp),
            )
            .padding(22.dp),
    ) {
        Column {
            when (effective) {
                PlanState.NONE -> EmptyState(onCreatePlan)
                PlanState.COOLING -> CoolingState(
                    state = state,
                    onRevokeCooling = onRevokeCooling,
                    onConfirmCooling = onConfirmCooling,
                )
                PlanState.PENDING -> PendingState(
                    plan = plan,
                    now = now,
                    zone = zone,
                    state = state,
                )
                PlanState.LOCKED, PlanState.DEGRADED -> LockedState(
                    plan = plan,
                    state = state,
                    onAddApps = onAddApps,
                )
                PlanState.ENDED_EDITABLE -> EndedState(
                    state = state,
                    plan = plan,
                    now = now,
                    zone = zone,
                    onEditPlan = onEditPlan,
                    onDeletePlan = onDeletePlan,
                )
            }
        }
    }
}

@Composable
private fun EmptyState(onCreatePlan: () -> Unit) {
    StatusPill("未创建", NightTextMuted)
    Text(
        "当前没有生效的计划",
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold,
        color = NightText,
        modifier = Modifier.padding(top = 12.dp),
    )
    Text(
        "现在设置承诺，到点后应用内没有关闭权限。",
        style = MaterialTheme.typography.bodyMedium,
        color = NightTextMuted,
        modifier = Modifier.padding(top = 8.dp),
    )
    Spacer(modifier = Modifier.height(18.dp))
    Button(onClick = onCreatePlan, modifier = Modifier.fillMaxWidth()) {
        Text("创建锁定计划")
    }
}

@Composable
private fun CoolingState(
    state: HomeUiState,
    onRevokeCooling: () -> Unit,
    onConfirmCooling: () -> Unit,
) {
    StatusPill("冷静期", NightWarn)
    Text(
        text = formatMmSs(state.coolingRemainingMillis ?: 0L),
        style = MaterialTheme.typography.displayMedium,
        fontWeight = FontWeight.Light,
        color = NightText,
        modifier = Modifier.padding(top = 12.dp, bottom = 6.dp),
    )
    Text(
        "冷静期是唯一反悔窗口，结束后本次计划不可再调整。",
        style = MaterialTheme.typography.bodyMedium,
        color = NightTextMuted,
    )
    Spacer(modifier = Modifier.height(18.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = onRevokeCooling, modifier = Modifier.weight(1f)) {
            Text("撤销承诺")
        }
        // 单击即可确定：不必等冷静期走完。
        Button(onClick = onConfirmCooling, modifier = Modifier.weight(1f)) {
            Text("确定")
        }
    }
    val startMinute = state.plan?.startMinuteOfDay
    Text(
        if (startMinute != null) {
            "点「确定」立即结束冷静期且不可撤销；计划仍按 ${formatClock(startMinute)} 开始锁定。"
        } else {
            "点「确定」立即结束冷静期且不可撤销。"
        },
        style = MaterialTheme.typography.bodySmall,
        color = NightTextMuted,
        modifier = Modifier.padding(top = 10.dp),
    )
}

@Composable
private fun PendingState(
    plan: Plan?,
    now: Instant,
    zone: ZoneId,
    state: HomeUiState,
) {
    val planValue = plan ?: return
    val nextStart = PlanTimeCalculator.nextWindowStart(
        now = now,
        startMinuteOfDay = planValue.startMinuteOfDay,
        endMinuteOfDay = planValue.endMinuteOfDay,
        zone = zone,
    )
    val remaining = nextStart.toEpochMilli() - state.nowMillis

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusPill("待生效", NightPrimary)
        if (planValue.isSingleRun) {
            StatusPill("仅一次", NightWarn)
        }
    }
    Text(
        if (planValue.isSingleRun) {
            "${singleDateLabel(planValue)} ${formatClock(planValue.startMinuteOfDay)} 起锁定 ${planValue.managedApps.size} 个应用"
        } else {
            "每天 ${formatClock(planValue.startMinuteOfDay)} 起锁定 ${planValue.managedApps.size} 个应用"
        },
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold,
        color = NightText,
        modifier = Modifier.padding(top = 12.dp),
    )
    Text(
        "距生效 ${formatCountdownShort(remaining)}",
        style = MaterialTheme.typography.bodyLarge,
        color = NightPrimary,
        modifier = Modifier.padding(top = 6.dp),
    )
    Text(
        "提前 ${planValue.remindLeadMinutes} 分钟提醒 · 宽限 ${planValue.graceMinutes} 分钟",
        style = MaterialTheme.typography.bodySmall,
        color = NightTextMuted,
        modifier = Modifier.padding(top = 4.dp),
    )
    if (planValue.managedApps.isNotEmpty()) {
        Text(
            "受管：" + planValue.managedApps.joinToString("、") { it.label },
            style = MaterialTheme.typography.bodySmall,
            color = NightTextMuted,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
    Spacer(modifier = Modifier.height(12.dp))
    // 冷静期是唯一反悔窗口：结束后计划冻结，锁定期间只能追加受管应用（只增不减）。
    Text(
        "冷静期已结束，本次计划不可再调整；锁定期间可追加受管应用。",
        style = MaterialTheme.typography.bodySmall,
        color = NightWarn,
    )
}

@Composable
private fun LockedState(
    plan: Plan?,
    state: HomeUiState,
    onAddApps: () -> Unit,
) {
    val remaining = state.status?.lockWindow?.end?.toEpochMilli()?.minus(state.nowMillis) ?: 0L
    val degraded = state.status?.isDegraded == true

    StatusPill(if (degraded) "锁定中 · 降级" else "锁定中", if (degraded) NightWarn else NightPrimary)
    Text(
        "已锁定",
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold,
        color = NightText,
        modifier = Modifier.padding(top = 12.dp),
    )
    Text(
        text = formatCountHms(remaining),
        style = MaterialTheme.typography.displayMedium,
        fontWeight = FontWeight.Light,
        color = NightText,
        modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
    )
    Text(
        "距离解锁",
        style = MaterialTheme.typography.bodySmall,
        color = NightTextMuted,
    )
    Row(
        modifier = Modifier.padding(top = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StatusPill("第 ${state.interceptCount} 次冲关", NightWarn)
        StatusPill("${plan?.managedApps?.size ?: 0} 个应用受管", NightTextMuted)
    }
    state.status?.lockBannerText?.let { banner ->
        Text(
            text = banner,
            style = MaterialTheme.typography.bodyMedium,
            color = NightWarn,
            modifier = Modifier.padding(top = 12.dp),
        )
    }
    if (state.clockTampered) {
        Text(
            text = "检测到时间异常，请恢复自动时间。锁定仍按可信时间执行。",
            style = MaterialTheme.typography.bodyMedium,
            color = NightDanger,
            modifier = Modifier.padding(top = 10.dp),
        )
    }
    Spacer(modifier = Modifier.height(16.dp))
    OutlinedButton(onClick = onAddApps, modifier = Modifier.fillMaxWidth()) {
        Text("追加受管应用")
    }
    Text(
        text = "锁定中只能增加，不能移除已在受管的应用。",
        style = MaterialTheme.typography.bodySmall,
        color = NightTextMuted,
        modifier = Modifier.padding(top = 6.dp),
    )
}

@Composable
private fun EndedState(
    state: HomeUiState,
    plan: Plan?,
    now: Instant,
    zone: ZoneId,
    onEditPlan: () -> Unit,
    onDeletePlan: () -> Unit,
) {
    val planValue = plan ?: return

    StatusPill("已结束", NightSuccess)
    Text(
        text = if (state.interceptCount == 0) "上次守住了" else "上次冲关 ${state.interceptCount} 次",
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold,
        color = NightText,
        modifier = Modifier.padding(top = 12.dp),
    )
    if (planValue.isSingleRun) {
        Text(
            "单次计划已结束，不会再自动开始；需要时编辑计划重新安排。",
            style = MaterialTheme.typography.bodyMedium,
            color = NightTextMuted,
            modifier = Modifier.padding(top = 6.dp),
        )
    } else {
        val nextStart = PlanTimeCalculator.nextWindowStart(
            now = now,
            startMinuteOfDay = planValue.startMinuteOfDay,
            endMinuteOfDay = planValue.endMinuteOfDay,
            zone = zone,
        )
        val untilNext = nextStart.toEpochMilli() - state.nowMillis
        Text(
            "下次 ${formatClock(planValue.startMinuteOfDay)} 生效 · 距生效 ${formatCountdownShort(untilNext)}",
            style = MaterialTheme.typography.bodyMedium,
            color = NightTextMuted,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
    Spacer(modifier = Modifier.height(18.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = onDeletePlan, modifier = Modifier.weight(1f)) {
            Text("删除计划")
        }
        Button(onClick = onEditPlan, modifier = Modifier.weight(1f)) {
            Text("编辑计划")
        }
    }
}

private fun singleDateLabel(plan: Plan): String = plan.singleDate?.let { key ->
    runCatching {
        java.time.LocalDate.parse(key)
            .format(java.time.format.DateTimeFormatter.ofPattern("M月d日"))
    }.getOrDefault(key)
} ?: "所选日期"
