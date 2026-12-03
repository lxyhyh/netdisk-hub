package com.netdiskhub.app.usecase

import com.netdiskhub.core.AuthInput

/**
 * UI 层与 UniFFI 之间的唯一接缝。
 *
 * 生产实现是 [ProviderUseCases]；测试实现是纯 Kotlin 的假实现，因此界面与
 * ViewModel 的行为（登录、分页、失败提示、资源释放）可以在宿主机 JVM 上验证，
 * 不需要 cdylib，也不会发出任何网络请求。
 *
 * 刻意只暴露 MVP 需要的五个操作：列 Provider、开会话、关会话、列目录、下载。
 * 增加操作时必须同时确认它在 UI 上有真实入口，避免接缝膨胀。
 */
interface ProviderGateway : AutoCloseable {

    fun providers(): UseCaseResult<List<ProviderSummary>>

    fun openSession(providerId: String, auth: AuthInput): UseCaseResult<SessionHandle>

    fun closeSession(handle: SessionHandle): UseCaseResult<Unit>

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
