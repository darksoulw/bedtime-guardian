package com.bedtimeguardian.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val BadgeColors = listOf(
    Color(0xFF4E6E9E),
    Color(0xFF5C7A66),
    Color(0xFF8A6A4E),
    Color(0xFF7A5570),
    Color(0xFF5A6B8A),
    Color(0xFF8A5A5A),
)

/** 用应用名首字生成一个简单的彩色徽标，避免读取应用图标。 */
@Composable
fun AppBadge(
    label: String,
    size: Dp = 38.dp,
    modifier: Modifier = Modifier,
) {
    val color = BadgeColors[(label.hashCode() and 0x7FFFFFFF) % BadgeColors.size]
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size / 3))
            .background(color),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label.take(1).ifBlank { "?" },
            style = MaterialTheme.typography.titleMedium,
            color = Color.White,
        )
    }
}
