package com.netdiskhub.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * 应用配色。
 *
 * 只用 Material 3 自带的 lightColorScheme / darkColorScheme 做主题化，不引入任何第三方 UI 库，
 * 也不自带设计系统（见 docs/design/UI_DIRECTION.md 的非目标）。
 *
 * 浅色背景刻意不用纯白：纯白会让列表、卡片、分隔线全部糊成一片，
 * 浅灰蓝背景配白色表面才有层次。深色同理不用纯黑，用近黑的深蓝灰保持同一套色相。
 */
private val BrandPrimary = Color(0xFF2F6BFF)
private val BrandPrimaryDark = Color(0xFF14357F)
private val BrandBackground = Color(0xFFEFF3FA)
private val BrandOnSurface = Color(0xFF1A1C1E)
private val BrandSecondary = Color(0xFF4C6A92)

private val LightPrimaryDark = Color(0xFFA9C4FF)
private val DarkBackground = Color(0xFF121416)
private val DarkSurface = Color(0xFF1A1D21)
private val DarkOnSurface = Color(0xFFE6E8EB)
private val DarkSurfaceVariant = Color(0xFF262A2F)
private val DarkOnSurfaceVariant = Color(0xFFB4BAC2)
private val DarkOutline = Color(0xFF3A4048)

private val NetdiskLightColors = lightColorScheme(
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

private val NetdiskDarkColors = darkColorScheme(
    primary = LightPrimaryDark,
    onPrimary = Color(0xFF0A2E6B),
    primaryContainer = Color(0xFF26406B),
    onPrimaryContainer = Color(0xFFD8E3FF),
    secondary = Color(0xFFA8C0E4),
    onSecondary = Color(0xFF1A2B42),
    secondaryContainer = Color(0xFF2C3A4E),
    onSecondaryContainer = Color(0xFFDCE4F2),
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    outline = DarkOutline,
)

/**
 * 整个应用统一套这一层主题。
 *
 * [darkTheme] 默认跟随系统；只有截图预览会显式传 true，用来拿到深色态的静态画面。
 */
@Composable
fun NetdiskTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) NetdiskDarkColors else NetdiskLightColors,
        content = content,
    )
}
