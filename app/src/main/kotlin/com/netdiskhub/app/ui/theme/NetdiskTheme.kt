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
 */
private val BrandPrimary = Color(0xFF2F6BFF)
private val BrandPrimaryDark = Color(0xFF1B47B8)
private val BrandSurface = Color(0xFFF6F8FC)
private val BrandOnSurface = Color(0xFF1A1C1E)
private val BrandSecondary = Color(0xFF4C6A92)

private val NetdiskColors = lightColorScheme(
    primary = BrandPrimary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDE6FF),
    onPrimaryContainer = BrandPrimaryDark,
    secondary = BrandSecondary,
    onSecondary = Color.White,
    background = BrandSurface,
    onBackground = BrandOnSurface,
    surface = Color.White,
    onSurface = BrandOnSurface,
    surfaceVariant = Color(0xFFEDF1F8),
    onSurfaceVariant = Color(0xFF5A616B),
    outline = Color(0xFFC9D2E0),
)

/** 整个应用统一套这一层主题。 */
@Composable
fun NetdiskTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = NetdiskColors, content = content)
}
