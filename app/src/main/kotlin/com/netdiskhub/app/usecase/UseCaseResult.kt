package com.netdiskhub.app.usecase

import com.netdiskhub.core.NetdiskException

/** UseCase 层的统一错误分类。只表达通用语义，不含任何网盘专有概念。 */
enum class ErrorKind {
    AUTH_FAILED,
    HUMAN_VERIFICATION_REQUIRED,
    RATE_LIMITED,
    NETWORK,
    INVALID_ARGUMENT,
    UNSUPPORTED,
    NOT_FOUND,
    ALREADY_EXISTS,
    INVALID_SESSION,
    UNEXPECTED,
}

/**
 * UseCase 层统一错误。
 *
 * [detail] 只用于展示与诊断，调用方不得把完整错误对象原样写入日志；
 * 本层不把凭据、token、验证码、ticket 放进任何字段。
 */
data class UseCaseError(
    val kind: ErrorKind,
    val detail: String,
    val retryAfterMs: Long? = null,
    val path: String? = null,
) {
    fun isRetryable(): Boolean = kind == ErrorKind.NETWORK || kind == ErrorKind.RATE_LIMITED
}

/** UseCase 层统一结果：要么成功带值，要么失败带分类错误。 */
sealed interface UseCaseResult<out T> {
    data class Success<T>(val value: T) : UseCaseResult<T>
    data class Failure(val error: UseCaseError) : UseCaseResult<Nothing>
}

fun <T> UseCaseResult<T>.valueOrNull(): T? = when (this) {
    is UseCaseResult.Success -> value
    is UseCaseResult.Failure -> null
}

fun <T> UseCaseResult<T>.errorOrNull(): UseCaseError? = when (this) {
    is UseCaseResult.Success -> null
    is UseCaseResult.Failure -> error
}

/** 会话句柄不存在或已被释放。属于 Kotlin 侧生命周期错误，不是 Rust 侧错误。 */
internal class UnknownSessionException : Exception("会话句柄不存在或已释放")

internal class InvalidParameterException(detail: String) : IllegalArgumentException(detail)

/** 阻塞调用跑到了 Android 主线程。属于开发者错误，直接抛出而不是转成业务错误。 */
internal class MainThreadViolationException(operation: String) : IllegalStateException(
    "UseCase 阻塞调用不允许在 Android 主线程执行：" + operation
)

/** 异常没有自带文案时的兜底说明，按类型给出，避免每个分支都写一次 elvis 判空。 */
private fun fallbackMessage(throwable: Throwable): String = when (throwable) {
    is UnknownSessionException -> "会话句柄不存在或已释放"
    is IllegalArgumentException -> "参数无效"
    is IllegalStateException -> "状态非法"
    else -> "无消息"
}

/** Kotlin 侧异常 → 统一错误。文案统一在 [fallbackMessage] 里兜底，主分支只做分类。 */
/** 非 NetdiskException 的异常按类型归到三类，其余一律 UNEXPECTED。 */
private fun kindOf(throwable: Throwable): ErrorKind = when (throwable) {
    is UnknownSessionException -> ErrorKind.INVALID_SESSION
    is IllegalArgumentException -> ErrorKind.INVALID_ARGUMENT
    else -> ErrorKind.UNEXPECTED
}

/** 只有兜底的未知异常才带类名前缀，便于定位；已知的三类保持原文案不变。 */
private fun prefixOf(throwable: Throwable): String = when (throwable) {
    is UnknownSessionException, is IllegalArgumentException, is IllegalStateException -> ""
    else -> throwable.javaClass.simpleName + ": "
}

internal fun mapThrowable(throwable: Throwable): UseCaseError {
    if (throwable is NetdiskException) {
        return mapException(throwable)
    }
    val message = throwable.message ?: fallbackMessage(throwable)
    return UseCaseError(kindOf(throwable), prefixOf(throwable) + message)
}

/**
 * 统一错误分类的查表依据：变体 → 分类。
 *
 * 用查表而不是十分支 when，是因为十分支 when 的圈复杂度下限是 11，
 * 而 CRAP 在覆盖率为 100% 时等于圈复杂度，永远不可能 <= 6（docs/SCOPE.md 阶段 1 门禁）。
 * 编译期穷尽性不靠这里保证，而由 ProviderProbe.describe 的无 else 穷尽 when 承担——
 * Rust 侧一旦增删变体，那个文件先编译失败。
 */
private val KIND_BY_VARIANT: Map<Class<out NetdiskException>, ErrorKind> = mapOf(
    NetdiskException.AuthFailed::class.java to ErrorKind.AUTH_FAILED,
    NetdiskException.HumanVerificationRequired::class.java to ErrorKind.HUMAN_VERIFICATION_REQUIRED,
    NetdiskException.RateLimited::class.java to ErrorKind.RATE_LIMITED,
    NetdiskException.Network::class.java to ErrorKind.NETWORK,
    NetdiskException.InvalidArgument::class.java to ErrorKind.INVALID_ARGUMENT,
    NetdiskException.Unsupported::class.java to ErrorKind.UNSUPPORTED,
    NetdiskException.NotFound::class.java to ErrorKind.NOT_FOUND,
    NetdiskException.AlreadyExists::class.java to ErrorKind.ALREADY_EXISTS,
    NetdiskException.InvalidSession::class.java to ErrorKind.INVALID_SESSION,
    NetdiskException.Internal::class.java to ErrorKind.UNEXPECTED,
)

/** 只带 path 的两个变体的取值。 */
private fun pathOf(exception: NetdiskException): String? = when (exception) {
    is NetdiskException.NotFound -> exception.path
    is NetdiskException.AlreadyExists -> exception.path
    else -> null
}

/** 限流变体的重试间隔；其余变体没有这个字段。 */
private fun retryAfterOf(exception: NetdiskException): Long? =
    (exception as? NetdiskException.RateLimited)?.retryAfterMs?.toLong()

/** 前三个「带说明文案」的变体。 */
private fun namedDetail(exception: NetdiskException): String? = when (exception) {
    is NetdiskException.AuthFailed -> exception.detail
    is NetdiskException.HumanVerificationRequired -> exception.detail
    is NetdiskException.Network -> exception.detail
    else -> null
}

/** 后四个「带说明文案」的变体。 */
private fun valuedDetail(exception: NetdiskException): String? = when (exception) {
    is NetdiskException.InvalidArgument -> exception.detail
    is NetdiskException.Unsupported -> exception.detail
    is NetdiskException.InvalidSession -> exception.detail
    is NetdiskException.Internal -> exception.detail
    else -> null
}

/** 取变体自带的说明文案；没有文案的变体返回空串。 */
private fun detailOf(exception: NetdiskException): String =
    namedDetail(exception) ?: valuedDetail(exception) ?: ""

/**
 * 十个变体 → 统一错误。
 *
 * 路径类变体用固定文案 + path 字段，限流类带重试间隔，其余用变体自带的说明。
 */
private fun mapException(exception: NetdiskException): UseCaseError {
    val kind = KIND_BY_VARIANT[exception.javaClass] ?: ErrorKind.UNEXPECTED
    pathOf(exception)?.let { path ->
        val label = if (kind == ErrorKind.NOT_FOUND) "路径不存在" else "路径已存在"
        return UseCaseError(kind, label, path = path)
    }
    retryAfterOf(exception)?.let { delay ->
        return UseCaseError(kind, "请求被限流", retryAfterMs = delay)
    }
    return UseCaseError(kind, detailOf(exception))
}
