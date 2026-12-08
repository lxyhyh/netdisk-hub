package com.netdiskhub.app

import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import com.netdiskhub.app.platform.AndroidClientEnvironment
import com.netdiskhub.app.platform.clientEnvOf
import com.netdiskhub.app.ui.verification.CAPTCHA_APP_ID
import com.netdiskhub.app.ui.verification.captchaLanguageTag
import com.netdiskhub.app.ui.verification.captchaPageUrl
import com.netdiskhub.core.NetdiskException
import com.netdiskhub.core.clientFingerprint
import com.netdiskhub.core.machineNameFromUuid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Locale
import java.util.UUID

/**
 * T-206：官方客户端环境复刻在真实设备上的运行时验证。
 *
 * 覆盖三件事：
 * 1. Android 侧读到的是真实 Build / Locale / 时区，不是占位值；
 * 2. 这份环境经 UniFFI 传进 Rust 后，派生出的 UA 与 Accept-Language 符合官方公式；
 * 3. 安装标识只生成一次，跨调用复用（不是每请求重算）。
 *
 * 全部用例都不发网络请求：clientFingerprint 只做派生，constructor 只装配置。
 */
class ClientEnvironmentTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun t206_environmentReadsRealBuildValues() {
        val env = Bg.call { AndroidClientEnvironment.load(context) }
        assertEquals(Build.VERSION.RELEASE, env.osRelease)
        assertEquals(Build.VERSION.SDK_INT.toUInt(), env.sdkInt)
        assertEquals(Build.MODEL, env.deviceModel)
        assertEquals(Locale.getDefault().language, env.localeLanguage)
        assertTrue("时区不能为空", env.timeZone.isNotBlank())
        assertTrue("machine_name 不能为空", env.machineName.isNotBlank())
        // 占位值一个都不许出现在生产路径上。
        assertNotEquals("android", env.osRelease)
        assertNotEquals("netdiskhub", env.deviceModel)
    }

    @Test
    fun t206_machineNameIsGeneratedOnceAndReused() {
        val first = Bg.call { AndroidClientEnvironment.machineNameOf(context) }
        val second = Bg.call { AndroidClientEnvironment.machineNameOf(context) }
        assertEquals(first, second)
        assertTrue("长度应为 24", first.length == 24)
        assertTrue("应以 == 结尾", first.endsWith("=="))
    }

    @Test
    fun t206_machineNameEncodingMatchesTheOfficialAlgorithm() {
        val uuid = "f81d4fae-7dec-11d0-a765-00a0c91e6bf6"
        val encoded = Bg.call { machineNameFromUuid(uuid) }
        assertEquals("+B1Prn3sEdCnZQCgyR5r9g==", encoded)
    }

    @Test
    fun t206_malformedUuidIsRejectedWithoutEchoing() {
        try {
            Bg.call { machineNameFromUuid("not-a-uuid") }
            fail("畸形 UUID 必须拒绝")
        } catch (expected: NetdiskException.InvalidArgument) {
            assertFalse(expected.detail.contains("not-a-uuid"))
        }
    }

    @Test
    fun t206_fingerprintReachesRustAndMatchesTheOfficialFormula() {
        val env = Bg.call { AndroidClientEnvironment.load(context) }
        val fingerprint = Bg.call { clientFingerprint("nutstore", env) }
        assertEquals(
            "NutstoreApp-Android-" + env.osRelease + "-" + env.deviceModel + "-4.26.5",
            fingerprint.userAgent,
        )
        val expectedLanguage = if (env.localeLanguage.startsWith("zh")) "zh_CN" else "en_US"
        assertEquals(expectedLanguage, fingerprint.acceptLanguage)
    }

    @Test
    fun t206_incompleteEnvironmentIsRejectedBeforeAnyRequest() {
        val env = Bg.call { AndroidClientEnvironment.load(context) }
        val broken = clientEnvOf(AndroidClientEnvironment.snapshotOf(), "")
        try {
            Bg.call { clientFingerprint("nutstore", broken) }
            fail("缺 machine_name 必须拒绝")
        } catch (expected: NetdiskException.InvalidArgument) {
            assertTrue(expected.detail.contains("machine_name"))
        }
        // 完整环境下同一个调用必须成功，证明失败确实来自缺字段。
        assertTrue(Bg.call { clientFingerprint("nutstore", env) }.userAgent.isNotEmpty())
    }

    @Test
    fun t206_mockProvidersDoNotNeedAnEnvironment() {
        val client = Bg.call { com.netdiskhub.core.NetdiskClient("mock-alpha", null) }
        try {
            assertEquals("mock-alpha", Bg.call { client.info() }.id)
        } finally {
            client.close()
        }
    }

    @Test
    fun t206_captchaPageUsesTheOfficialAppIdAndLanguage() {
        assertEquals("2052433447", CAPTCHA_APP_ID)
        val url = captchaPageUrl(captchaLanguageTag(Locale.SIMPLIFIED_CHINESE))
        assertTrue(url.contains(CAPTCHA_APP_ID))
        assertTrue(url.endsWith("&language=zh-cn"))
        assertTrue("en", captchaLanguageTag(Locale.US) == "en")
    }
}