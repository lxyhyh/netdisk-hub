package com.netdiskhub.app.ui.verification

import android.content.Context
import android.util.AttributeSet
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.util.Locale

/**
 * 官方客户端的腾讯人机验证组件（原生复刻版）。
 *
 * 对照实现是官方 APK 的 nutstore.android.v2.ui.signup.TencentCaptchaView：
 * 同一个内置 H5（assets/TencentCaptchaH5.html）、同一个 appid、同一个 JS 桥名、
 * 同一套语言三分支。区别只在实现方式：官方是自定义 WebView 子类，这里用标准 WebView。
 *
 * 它只完成一次人机交互并把 ticket / randstr 交回原生登录协议，**不做网页登录**：
 * 不设置 CookieManager、不注入任何登录凭据、不复用任何网页会话。
 */
class TencentCaptchaView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : WebView(context, attrs) {

    /** 结果回调；在主线程触发。 */
    var onResult: ((CaptchaResult) -> Unit)? = null

    init {
        setWebContentsDebuggingEnabled(false)
        settings.javaScriptEnabled = true
        settings.cacheMode = WebSettings.LOAD_CACHE_ELSE_NETWORK
        // 官方同样把 UA 固定成 android，避免被识别成普通浏览器。
        settings.userAgentString = "android"
        settings.domStorageEnabled = false
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        webViewClient = Client()
        addJavascriptInterface(Bridge(), BRIDGE_NAME)
    }

    /** 打开验证码页面。appid 与 language 走与官方同源的映射规则。 */
    fun start() {
        loadUrl(captchaPageUrl(captchaLanguageTag(Locale.getDefault())))
    }

    /** 与官方一致：清理历史与缓存后销毁，避免下一次登录复用旧的验证状态。 */
    fun dispose() {
        onResult = null
        stopLoading()
        clearHistory()
        clearCache(true)
        removeAllViews()
        destroy()
    }

    /** 官方 JS 桥方法一：页面就绪。显示时机由界面控制，这里不做额外动作。 */
    fun onBridgeReady() = Unit

    /** 官方 JS 桥方法二：回传验证结果。 */
    fun onBridgeData(raw: String) {
        val result = parseCaptchaResult(raw)
        post { onResult?.invoke(result) }
    }

    private inner class Client : WebViewClient()

    /** 官方桥名固定为 jsBridge，方法名 ready / getData 也与官方一致。 */
    private inner class Bridge {
        @JavascriptInterface
        fun ready() = onBridgeReady()

        @JavascriptInterface
        fun getData(raw: String) = onBridgeData(raw)
    }

    companion object {
        /** 官方桥名（TencentCaptchaView 里解出 jsBridge）。 */
        const val BRIDGE_NAME: String = "jsBridge"
    }
}