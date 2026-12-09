package com.netdiskhub.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * 应用配色。
 *
 * 只用 Material 3 自带的 lightColorScheme 做主题化，不引入任何第三方 UI 库，
 * 也不自带设计系统（见 docs/design/UI_DIRECTION.md 的非目标）。
 *
 * 背景刻意不用纯白：纯白会让列表、卡片、分隔线全部糊成一片，
 * 浅灰蓝背景配白色卡片才有层次。
 */
private val BrandPrimary = Color(0xFF2F6BFF)
private val BrandPrimaryDark = Color(0xFF14357F)
private val BrandBackground = Color(0xFFEFF3FA)
private val BrandOnSurface = Color(0xFF1A1C1E)
private val BrandSecondary = Color(0xFF4C6A92)

private val NetdiskColors = lightColorScheme(
    primary = BrandPrimary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD8E3FF),
    onPrimaryContainer = BrandPrimaryDark,
    secondary = BrandSecondary,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE2E8F2),
    onSecondaryContainer = Color(0xFF2A3547),
    background = BrandBackground,
    onBackground = BrandOnSurface,
    surface = Color.White,
    onSurface = BrandOnSurface,
    surfaceVariant = Color(0xFFE8EDF6),
    onSurfaceVariant = Color(0xFF5A616B),
    outline = Color(0xFFC9D2E0),
)

/** 整个应用统一套这一层主题。 */
@Composable
fun NetdiskTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = NetdiskColors, content = content)
}
