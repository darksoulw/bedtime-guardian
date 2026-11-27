package com.bedtimeguardian.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color

/** 一套配色。白天与夜晚各一份，通过 CompositionLocal 提供给页面。 */
data class AppPalette(
    val background: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val primary: Color,
    val onPrimary: Color,
    val text: Color,
    val textMuted: Color,
    val warn: Color,
    val danger: Color,
    val success: Color,
)

val DarkPalette = AppPalette(
    background = Color(0xFF0B0E14),
    surface = Color(0xFF141922),
    surfaceHigh = Color(0xFF1C2330),
    primary = Color(0xFF7C9CC4),
    onPrimary = Color(0xFF0B0E14),
    text = Color(0xFFE6E8EC),
    textMuted = Color(0xFFA8AFBD),
    warn = Color(0xFFC9A227),
    danger = Color(0xFFD46A6A),
    success = Color(0xFF7FB08A),
)

val LightPalette = AppPalette(
    background = Color(0xFFF4F5F7),
    surface = Color(0xFFFFFFFF),
    surfaceHigh = Color(0xFFE7EAF0),
    primary = Color(0xFF3B6497),
    onPrimary = Color(0xFFFFFFFF),
    text = Color(0xFF1A1E26),
    textMuted = Color(0xFF5B6472),
    warn = Color(0xFF8A6600),
    danger = Color(0xFFA63D3D),
    success = Color(0xFF2F6B45),
)

private val LocalPalette = compositionLocalOf { DarkPalette }

val NightBackground: Color @Composable get() = LocalPalette.current.background
val NightSurface: Color @Composable get() = LocalPalette.current.surface
val NightSurfaceHigh: Color @Composable get() = LocalPalette.current.surfaceHigh
val NightPrimary: Color @Composable get() = LocalPalette.current.primary
val NightOnPrimary: Color @Composable get() = LocalPalette.current.onPrimary
val NightText: Color @Composable get() = LocalPalette.current.text
val NightTextMuted: Color @Composable get() = LocalPalette.current.textMuted
val NightWarn: Color @Composable get() = LocalPalette.current.warn
val NightDanger: Color @Composable get() = LocalPalette.current.danger
val NightSuccess: Color @Composable get() = LocalPalette.current.success

private fun darkScheme(p: AppPalette) = darkColorScheme(
    primary = p.primary,
    onPrimary = p.onPrimary,
    primaryContainer = p.surfaceHigh,
    onPrimaryContainer = p.text,
    secondary = p.textMuted,
    onSecondary = p.background,
    background = p.background,
    onBackground = p.text,
    surface = p.surface,
    onSurface = p.text,
    surfaceVariant = p.surfaceHigh,
    onSurfaceVariant = p.textMuted,
    error = p.danger,
    onError = p.background,
)

private fun lightScheme(p: AppPalette) = lightColorScheme(
    primary = p.primary,
    onPrimary = p.onPrimary,
    primaryContainer = p.surfaceHigh,
    onPrimaryContainer = p.text,
    secondary = p.textMuted,
    onSecondary = p.surface,
    background = p.background,
    onBackground = p.text,
    surface = p.surface,
    onSurface = p.text,
    surfaceVariant = p.surfaceHigh,
    onSurfaceVariant = p.textMuted,
    error = p.danger,
    onError = p.surface,
)

@Composable
fun BedtimeGuardianTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val palette = if (darkTheme) DarkPalette else LightPalette
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(
            colorScheme = if (darkTheme) darkScheme(palette) else lightScheme(palette),
            content = content,
        )
    }
}
