package com.netdiskhub.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable

/**
 * 主题入口。
 *
 * 单独一个文件，是因为 @Composable 在宿主机 JVM 上没有可执行路径、覆盖率恒 0，
 * 而真正的选择逻辑（colorSchemeFor）在 NetdiskTheme.kt 里被单元测试直接覆盖。
 * 门禁只排除纯 Compose 的这层壳，不会排除任何含可测逻辑的文件。
 */
@Composable
fun NetdiskTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colorSchemeFor(darkTheme), content = content)
}
