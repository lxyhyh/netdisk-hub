package com.netdiskhub.app.usecase

import com.netdiskhub.core.AuthInput

/**
 * UI 层与 UniFFI 之间的唯一接缝。
 *
 * 生产实现是 [ProviderUseCases]；测试实现是纯 Kotlin 的假实现，因此界面与
 * ViewModel 的行为（登录、分页、失败提示、资源释放）可以在宿主机 JVM 上验证，
 * 不需要 cdylib，也不会发出任何网络请求。
 *
 * 暴露界面真实需要的操作：列 Provider、开会话（含人机验证续接）、关会话、列目录、下载。
 * 增加操作时必须同时确认它在 UI 上有真实入口，避免接缝膨胀。
 */
interface ProviderGateway : AutoCloseable {

    fun providers(): UseCaseResult<List<ProviderSummary>>

    fun openSession(providerId: String, auth: AuthInput): UseCaseResult<SessionHandle>

    /**
     * 人机验证完成后继续登录。
     *
     * 只接收官方验证码组件返回的两项结果，不接收任何网页会话、Cookie 或 token 串。
     */
    fun openSessionWithChallenge(
        providerId: String,
        auth: AuthInput,
        ticket: String,
        token: String,
    ): UseCaseResult<SessionHandle>

    /**
     * 导出可持久化的会话凭据（不透明字节，内含明文 token）。
     *
     * 调用方必须立刻交给加密存储，不得打印、不得放进界面状态。
     */
    fun resumeBlob(handle: SessionHandle): UseCaseResult<ByteArray>

    /** 用保存的字节恢复会话；数据损坏或被服务端拒绝时返回对应错误。 */
    fun restoreSession(providerId: String, secret: ByteArray): UseCaseResult<SessionHandle>

    fun closeSession(handle: SessionHandle): UseCaseResult<Unit>

    /** 可切换的网盘空间；只有多空间 Provider 会返回非空列表。 */
    fun spaces(handle: SessionHandle): UseCaseResult<List<SpaceView>>

    /** 切换会话使用的空间；不发网络请求。 */
    fun selectSpace(handle: SessionHandle, spaceId: String): UseCaseResult<Unit>

    fun listFiles(
        handle: SessionHandle,
        path: String,
        pageSize: UInt = 0u,
        cursor: String? = null,
    ): UseCaseResult<FilePage>

    fun download(
        handle: SessionHandle,
        remotePath: String,
        localPath: String,
        overwrite: Boolean = false,
        resumeFrom: ULong = 0uL,
    ): UseCaseResult<com.netdiskhub.core.TransferReport>
}
