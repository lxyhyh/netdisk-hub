package com.netdiskhub.app.ui

/**
 * MVP 唯一面向的 Provider 标识符。
 *
 * 这里只有一个标识符：坚果云的签名、请求头、token 与 URL 全部在 Rust 侧，
 * Kotlin 不持有任何协议细节。以后接入第二家网盘时，这一处换成列表即可，
 * UI 不需要改动。
 */
const val MVP_PROVIDER_ID: String = "nutstore"
