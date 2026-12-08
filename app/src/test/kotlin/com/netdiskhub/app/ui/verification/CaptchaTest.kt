package com.netdiskhub.app.ui.verification

import java.util.Locale
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 官方验证码组件在本项目里的可测部分：语言映射、页面地址、结果解析。
 *
 * 全部用例只依赖纯函数，不需要图形环境、WebView 或网络。
 */
@DisplayName("验证码语言映射")
class CaptchaLanguageTest {

    @Test
    fun simplifiedChineseMapsToZhCn() {
        assertEquals("zh-cn", captchaLanguageTag("zh", "CN"))
    }

    @Test
    fun traditionalChineseFallsBackToZhHk() {
        assertEquals("zh-hk", captchaLanguageTag("zh", "TW"))
        assertEquals("zh-hk", captchaLanguageTag("zh", "HK"))
        assertEquals("zh-hk", captchaLanguageTag("zh", ""))
    }

    @Test
    fun anyNonChineseLanguageMapsToEnglish() {
        assertEquals("en", captchaLanguageTag("en", "US"))
        assertEquals("en", captchaLanguageTag("ja", "JP"))
        assertEquals("en", captchaLanguageTag("", ""))
    }

    @Test
    fun localeOverloadAgreesWithTheExplicitOne() {
        assertEquals("zh-cn", captchaLanguageTag(Locale.SIMPLIFIED_CHINESE))
        assertEquals("en", captchaLanguageTag(Locale.US))
    }

    @Test
    fun pageUrlCarriesTheOfficialAppIdAndLanguage() {
        val url = captchaPageUrl("zh-cn")
        assertTrue(url.startsWith(CAPTCHA_PAGE_ASSET + "?appid="))
        assertTrue(url.contains(CAPTCHA_APP_ID))
        assertTrue(url.endsWith("&language=zh-cn"))
    }
}

@DisplayName("验证码结果解析")
class CaptchaResultTest {

    @Test
    fun successCarriesTicketAndToken() {
        val parsed = parseCaptchaResult("""{"ret":0,"randstr":"@ab-cd","ticket":"t-123"}""")
        assertTrue(parsed is CaptchaResult.Success)
        val success = parsed as CaptchaResult.Success
        assertEquals("t-123", success.ticket)
        assertEquals("@ab-cd", success.token)
    }

    @Test
    fun cancelledRetIsReportedAsCancellation() {
        val parsed = parseCaptchaResult("""{"ret":2}""")
        assertTrue(parsed is CaptchaResult.Cancelled)
    }

    @Test
    fun failureCarriesTheServerMessage() {
        val parsed = parseCaptchaResult(
            """{"ret":3,"randstr":"","ticket":"","errorCode":1001,"errorMessage":"jsload_error"}""",
        )
        assertTrue(parsed is CaptchaResult.Failed)
        assertEquals("jsload_error", (parsed as CaptchaResult.Failed).detail)
    }

    @Test
    fun successWithoutTicketIsRejected() {
        val parsed = parseCaptchaResult("""{"ret":0,"randstr":"@ab-cd","ticket":""}""")
        assertTrue(parsed is CaptchaResult.Failed)
    }

    @Test
    fun successWithoutTicketKeyIsRejected() {
        val parsed = parseCaptchaResult("""{"ret":0,"randstr":"r-1"}""")
        assertTrue(parsed is CaptchaResult.Failed)
    }

    @Test
    fun successWithoutRandstrKeyIsRejected() {
        val parsed = parseCaptchaResult("""{"ret":0,"ticket":"t-1"}""")
        assertTrue(parsed is CaptchaResult.Failed)
    }

    @Test
    fun successWithoutRandstrIsRejected() {
        val parsed = parseCaptchaResult("""{"ret":0,"randstr":"","ticket":"t-1"}""")
        assertTrue(parsed is CaptchaResult.Failed)
    }

    @Test
    fun missingRetIsRejected() {
        val parsed = parseCaptchaResult("""{"ticket":"t","randstr":"r"}""")
        assertTrue(parsed is CaptchaResult.Failed)
    }

    @Test
    fun whitespaceAfterTheKeyIsTolerated() {
        val parsed = parseCaptchaResult("""{"ret": 0, "randstr": "@ab", "ticket": "t"}""")
        assertTrue(parsed is CaptchaResult.Success)
    }
}