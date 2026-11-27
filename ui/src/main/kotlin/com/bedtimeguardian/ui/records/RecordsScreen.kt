package com.bedtimeguardian.ui.records

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun RecordsScreen(
    state: RecordsUiState,
    onBack: () -> Unit,
    onCreatePlan: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NightBackground),
    ) {
        ScreenHeader(
            title = "拦截记录",
            subtitle = "按锁定时段倒序 · 精确到秒",
            onBack = onBack,
        )

        if (!state.loading && state.items.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(NightSurfaceHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("记", color = NightTextMuted, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    "还没有记录",
                    style = MaterialTheme.typography.titleMedium,
                    color = NightText,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text("现在就开始，结束后在这里看结果。", color = NightTextMuted)
                Spacer(modifier = Modifier.height(20.dp))
                Button(onClick = onCreatePlan) { Text("立即创建") }
            }
            return
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(state.items, key = { it.key }) { item ->
                RecordCard(item)
            }
        }
    }
}

@Composable
private fun RecordCard(item: RecordItem) {
    val summary = item.summary
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(NightSurface)
            .border(1.dp, NightSurfaceHigh, RoundedCornerShape(20.dp))
            .padding(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = dayLabel(summary.planDay),
                style = MaterialTheme.typography.labelLarge,
                color = NightTextMuted,
                modifier = Modifier.weight(1f),
            )
            if (summary.degraded) {
                StatusPill("降级", NightWarn)
            }
        }

        Text(
            text = if (summary.interceptCount == 0) "上次守住了" else "上次冲关 ${summary.interceptCount} 次",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = NightText,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            text = timeRange(item.startedAtMillis, item.endedAtMillis),
            style = MaterialTheme.typography.bodyMedium,
            color = NightPrimary,
            modifier = Modifier.padding(top = 6.dp),
        )

        if (item.topAppLabels.isNotEmpty()) {
            Text(
                text = "主要冲关：${item.topAppLabels.joinToString("、")}",
                style = MaterialTheme.typography.bodyMedium,
                color = NightTextMuted,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        Row(
            modifier = Modifier.padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StatusPill("最长未冲关 ${summary.longestNoInterceptMinutes} 分钟", NightSuccess)
            if (summary.interruptedMinutes > 0) {
                StatusPill("中断约 ${summary.interruptedMinutes} 分钟", NightDanger)
            }
        }
        if (summary.tamperTypes.any { it == "clock_tamper" }) {
            Text(
                text = "检测到时间异常",
                style = MaterialTheme.typography.bodySmall,
                color = NightWarn,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        if (item.events.isNotEmpty()) {
            var expanded by rememberSaveable(item.key) { mutableStateOf(false) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(top = 10.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "冲关明细（${item.events.size}）",
                    style = MaterialTheme.typography.bodyMedium,
                    color = NightPrimary,
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = if (expanded) "收起" else "展开",
                    style = MaterialTheme.typography.bodySmall,
                    color = NightTextMuted,
                )
            }
            if (expanded) {
                item.events.forEach { event -> EventRow(event) }
            }
        }
    }
}

@Composable
private fun EventRow(event: RecordEvent) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = timeFormatter.format(
                Instant.ofEpochMilli(event.atMillis).atZone(ZoneId.systemDefault()),
            ),
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = NightPrimary,
            modifier = Modifier.width(86.dp),
        )
        Text(
            text = event.label,
            style = MaterialTheme.typography.bodyMedium,
            color = NightText,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "第 ${event.attempt} 次",
            style = MaterialTheme.typography.bodySmall,
            color = NightTextMuted,
        )
    }
}

private val timeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm:ss", Locale.CHINA)
private val dateTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("M-d HH:mm:ss", Locale.CHINA)

private fun dayLabel(planDay: String): String = runCatching {
    LocalDate.parse(planDay).format(DateTimeFormatter.ofPattern("M月d日", Locale.CHINA))
}.getOrDefault(planDay)

private fun timeRange(startMillis: Long, endMillis: Long?): String {
    val zone = ZoneId.systemDefault()
    val start = Instant.ofEpochMilli(startMillis).atZone(zone)
    if (endMillis == null) return "${start.format(timeFormatter)} 起 · 进行中"
    val end = Instant.ofEpochMilli(endMillis).atZone(zone)
    return if (start.toLocalDate() == end.toLocalDate()) {
        "${start.format(timeFormatter)} – ${end.format(timeFormatter)}"
    } else {
        "${start.format(dateTimeFormatter)} – ${end.format(dateTimeFormatter)}"
    }
}
