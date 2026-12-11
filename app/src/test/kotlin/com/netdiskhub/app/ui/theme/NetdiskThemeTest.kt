package com.netdiskhub.app.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 主题选择规则的单元测试。
 *
 * 这些断言的目的是把「深浅色真的换了配色」这件事钉住：只断言两个变量不同
 * 没有意义，要断言选出来的就是对应那套 scheme。
 */
@DisplayName("主题配色选择")
class NetdiskThemeTest {

    @Test
    fun darkThemeSelectsTheDarkColorScheme() {
        assertSame(NetdiskDarkColors, colorSchemeFor(darkTheme = true))
    }

    @Test
    fun lightThemeSelectsTheLightColorScheme() {
        assertSame(NetdiskLightColors, colorSchemeFor(darkTheme = false))
    }

    @Test
    fun theTwoSchemesAreNotTheSameObject() {
        assertNotEquals(NetdiskLightColors, NetdiskDarkColors)
    }
}

