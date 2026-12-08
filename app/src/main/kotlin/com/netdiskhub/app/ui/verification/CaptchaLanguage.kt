package com.netdiskhub.app.ui.verification

import java.util.Locale

/** 官方验证码页面的 appid 常量（TencentCaptchaView 的 I = 2052433447）。 */
const val CAPTCHA_APP_ID: String = "2052433447"

/** 官方内置页面路径。 */
const val CAPTCHA_PAGE_ASSET: String = "file:///android_asset/TencentCaptchaH5.html"

/**
 * 官方语言三分支：
 *   - 非 zh 一律 en；
 *   - zh 且国家是中国大陆（CN）用 zh-cn；
 *   - 其余 zh（含 TW/HK/未指定）用 zh-hk。
 *
 * 抽成纯函数放在这里，WebView 子类只负责调用 —— 语言映射能直接在宿主机 JVM 上测。
 */
fun captchaLanguageTag(locale: Locale): String = captchaLanguageTag(locale.language, locale.country)

fun captchaLanguageTag(language: String, country: String): String = when {
    !language.startsWith("zh") -> "en"
    country == "CN" -> "zh-cn"
    else -> "zh-hk"
}

/** 与官方一致的加载地址：内置页面 + appid + language 两个 query。 */
fun captchaPageUrl(language: String): String =
    CAPTCHA_PAGE_ASSET + "?appid=" + CAPTCHA_APP_ID + "&language=" + language