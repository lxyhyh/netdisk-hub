package com.netdiskhub.app.platform

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 环境组装的纯函数部分。
 *
 * AndroidClientEnvironment 里读 Build / SharedPreferences 的那部分只能在设备上跑，
 * 由仪器测试覆盖；这里验证的是「快照 + 安装标识 → 跨语言结构」这一段。
 */
@DisplayName("客户端运行环境组装")
class ClientEnvironmentTest {

    private fun snapshot() = PlatformSnapshot(
        osRelease = "14",
        sdkInt = 34,
        deviceModel = "Pixel 8",
        deviceManufacturer = "Google",
        deviceBrand = "google",
        localeLanguage = "zh",
        localeCountry = "CN",
        timeZone = "Asia/Shanghai",
    )

    @Test
    fun everyFieldIsCarriedOver() {
        val env = clientEnvOf(snapshot(), "bWFjaGluZQ==")
        assertEquals("14", env.osRelease)
        assertEquals(34u, env.sdkInt)
        assertEquals("Pixel 8", env.deviceModel)
        assertEquals("Google", env.deviceManufacturer)
        assertEquals("google", env.deviceBrand)
        assertEquals("zh", env.localeLanguage)
        assertEquals("CN", env.localeCountry)
        assertEquals("Asia/Shanghai", env.timeZone)
        assertEquals("bWFjaGluZQ==", env.machineName)
    }

    @Test
    fun machineNameIsNotRegeneratedDuringAssembly() {
        val env = clientEnvOf(snapshot(), "fixed-value")
        assertEquals("fixed-value", env.machineName)
    }

    @Test
    fun emptyPlatformFieldsArePassedThroughUntouched() {
        // 不在这里做兜底：缺字段必须由 Rust 侧的 ClientEnv::validate 拒绝，
        // 否则占位值会静默进入生产请求。
        val broken = snapshot().copy(osRelease = "", deviceModel = "")
        val env = clientEnvOf(broken, "bWFjaGluZQ==")
        assertEquals("", env.osRelease)
        assertEquals("", env.deviceModel)
    }

    @Test
    fun storedMachineNameIsReusedInsteadOfRegenerating() {
        var generated = 0
        val name = resolveMachineName("c3RvcmVk") {
            generated += 1
            "bmV3"
        }
        assertEquals("c3RvcmVk", name)
        assertEquals(0, generated)
    }

    @Test
    fun blankStoredMachineNameIsRegenerated() {
        val name = resolveMachineName("   ") { "bmV3" }
        assertEquals("bmV3", name)
    }

    @Test
    fun missingMachineNameIsGeneratedOnce() {
        var calls = 0
        val name = resolveMachineName(null) {
            calls += 1
            "Zmlyc3Q="
        }
        assertEquals("Zmlyc3Q=", name)
        assertEquals(1, calls)
    }
}