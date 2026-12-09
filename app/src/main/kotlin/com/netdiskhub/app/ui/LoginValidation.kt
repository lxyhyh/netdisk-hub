package com.netdiskhub.app.ui

import com.netdiskhub.app.usecase.ErrorKind

/**
 * 登录表单的即时校验结果。
 *
 * 空白账号、空白密码在发出任何请求之前就被拦下，因此这一条路径永远不会联网。
 */
data class LoginValidation(
    val accountError: String?,
    val passwordError: String?,
) {
    val ok: Boolean get() = accountError == null && passwordError == null
}

const val ACCOUNT_REQUIRED: String = "请输入账号"
const val PASSWORD_REQUIRED: String = "请输入密码"

/** 纯函数：只做判空，不做任何网络或状态操作，便于在宿主机 JVM 上直接测试。 */
fun validateLogin(account: String, password: String): LoginValidation = LoginValidation(
    accountError = if (account.isBlank()) ACCOUNT_REQUIRED else null,
    passwordError = if (password.isBlank()) PASSWORD_REQUIRED else null,
)

/**
 * 界面上的一个远端条目。
 *
 * 与 UniFFI 生成的 RemoteFile 解耦：界面只认识名字、路径、是否目录、大小，
 * 不接触 RemotePath 之类绑定类型。path 一律来自 Provider 返回的值，
 * Kotlin 不自行拼接任何远程路径规则。
 */
data class RemoteEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    /** 服务端给出的修改时间（Unix 毫秒）；取不到时为 null，界面不编造。 */
    val modifiedMs: Long? = null,
)

/** 错误分类到用户可读文案。用查表而不是十分支 when，避免圈复杂度超门禁。 */
private val FIXED_MESSAGES: Map<ErrorKind, String> = mapOf(
    ErrorKind.AUTH_FAILED to "账号或密码不正确",
    ErrorKind.HUMAN_VERIFICATION_REQUIRED to "该账号需要人机验证，请在验证窗口中完成",
    ErrorKind.RATE_LIMITED to "请求过于频繁，请稍后重试",
    ErrorKind.NETWORK to "网络请求失败，请检查网络后重试",
    ErrorKind.NOT_FOUND to "远端路径不存在",
    ErrorKind.ALREADY_EXISTS to "远端路径已存在",
    ErrorKind.INVALID_SESSION to "会话已失效，请重新登录",
    ErrorKind.UNEXPECTED to "发生未知错误，请稍后重试",
)

/** 需要把底层说明拼进提示的分类。 */
private val DETAIL_PREFIXES: Map<ErrorKind, String> = mapOf(
    ErrorKind.INVALID_ARGUMENT to "参数无效：",
    ErrorKind.UNSUPPORTED to "当前版本不支持该操作：",
)

const val FALLBACK_MESSAGE: String = "发生未知错误，请稍后重试"

fun messageFor(kind: ErrorKind, detail: String): String =
    DETAIL_PREFIXES[kind]?.plus(detail) ?: FIXED_MESSAGES[kind] ?: FALLBACK_MESSAGE
