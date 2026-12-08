package com.netdiskhub.app.ui.verification

/**
 * 官方验证码组件回传的结果。
 *
 * 只保留官方 H5 真正写出的四个字段（见 assets/TencentCaptchaH5.html 的 callback）：
 * ret、ticket、randstr，以及失败时的 errorMessage。
 */
sealed interface CaptchaResult {

    /** ret == 0：验证通过，ticket 与 randstr 进入原生登录请求。 */
    data class Success(val ticket: String, val token: String) : CaptchaResult

    /** ret == 2：用户在验证码窗口里主动取消。 */
    data class Cancelled(val detail: String) : CaptchaResult

    /** 其它 ret：H5 加载失败或服务端拒绝，detail 只用于界面提示。 */
    data class Failed(val detail: String) : CaptchaResult
}

/**
 * 解析官方 H5 通过 JS 桥回传的 JSON。
 *
 * 刻意手写而不是用 org.json：
 * 1. 结构固定且极浅（扁平对象、只有字符串和数字），不值得引入解析依赖；
 * 2. org.json 在宿主机 JVM 单测里是桩实现，会让这段逻辑无法测；
 * 3. 解析失败必须能被测到，这里任何异常都收敛成 [CaptchaResult.Failed]。
 */
fun parseCaptchaResult(raw: String): CaptchaResult {
    val ret = intField(raw, RET_KEY) ?: return CaptchaResult.Failed(MALFORMED)
    return when (ret) {
        RET_OK -> successFrom(raw)
        RET_CANCELLED -> CaptchaResult.Cancelled(CANCELLED)
        else -> failureFrom(raw)
    }
}

/** ret == 0：两个键都必须在，缺键与空串同样视为格式错误。 */
private fun successFrom(raw: String): CaptchaResult {
    val ticket = stringField(raw, TICKET_KEY) ?: return CaptchaResult.Failed(MALFORMED)
    val token = stringField(raw, RANDSTR_KEY) ?: return CaptchaResult.Failed(MALFORMED)
    return confirmed(ticket, token)
}

/** ticket 与 randstr 缺一不可，缺了就是格式错误，不放行任何登录。 */
private fun confirmed(ticket: String, token: String): CaptchaResult =
    if (ticket.isEmpty() || token.isEmpty()) {
        CaptchaResult.Failed(MALFORMED)
    } else {
        CaptchaResult.Success(ticket, token)
    }

/** 其它 ret：优先用 H5 给的 errorMessage，没有就给通用加载失败提示。 */
private fun failureFrom(raw: String): CaptchaResult =
    CaptchaResult.Failed(stringField(raw, MESSAGE_KEY) ?: LOAD_FAILED)

/** 按官方 TencentCaptchaView 的写法取 ret：缺失或非数字都算解析失败。 */
private fun intField(raw: String, key: String): Int? =
    numberAfter(raw, key)?.toIntOrNull()

private fun stringField(raw: String, key: String): String? = quotedAfter(raw, key)

/** 定位 `"key":` 之后的位置；找不到返回 null。 */
private fun valueStart(raw: String, key: String): Int? {
    val marker = "\"" + key + "\":"
    val at = raw.indexOf(marker)
    if (at < 0) {
        return null
    }
    var cursor = at + marker.length
    while (cursor < raw.length && raw[cursor].isWhitespace()) {
        cursor += 1
    }
    return if (cursor < raw.length) cursor else null
}

private fun numberAfter(raw: String, key: String): String? {
    val start = valueStart(raw, key) ?: return null
    val end = digitsEnd(raw, skipSign(raw, start))
    return if (end > start) raw.substring(start, end) else null
}

/** 数字可以带正负号；跳过符号后才是数字本身。 */
private fun skipSign(raw: String, start: Int): Int {
    if (start >= raw.length) {
        return start
    }
    return if (raw[start] == '-' || raw[start] == '+') start + 1 else start
}

private fun digitsEnd(raw: String, from: Int): Int {
    var end = from
    while (end < raw.length && raw[end].isDigit()) {
        end += 1
    }
    return end
}

/** 只处理不需要转义的字面量；H5 回传的 ticket 与 randstr 都是 base64 安全字符集。 */
private fun quotedAfter(raw: String, key: String): String? {
    val start = valueStart(raw, key) ?: return null
    if (start >= raw.length || raw[start] != '"') {
        return null
    }
    val end = raw.indexOf('"', start + 1)
    if (end < 0) {
        return null
    }
    return raw.substring(start + 1, end)
}

private const val RET_KEY: String = "ret"
private const val TICKET_KEY: String = "ticket"
private const val RANDSTR_KEY: String = "randstr"
private const val MESSAGE_KEY: String = "errorMessage"
private const val RET_OK: Int = 0
private const val RET_CANCELLED: Int = 2
const val MALFORMED: String = "验证结果格式不正确，请重试"
const val CANCELLED: String = "已取消人机验证"
const val LOAD_FAILED: String = "验证码加载失败，请检查网络后重试"