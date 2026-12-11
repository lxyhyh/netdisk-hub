package com.netdiskhub.app.usecase

import com.netdiskhub.core.AuthInput
import com.netdiskhub.core.TransferReport

/**
 * 把 [ProviderUseCases] 适配成界面可用的 [ProviderGateway]。
 *
 * 适配层只做参数透传：没有协议细节、没有默认值改写、没有 try/catch。
 * 之所以要这一层，是因为 UseCase 类同时暴露了界面不需要的写操作；
 * 让界面只看见读/登录操作，可以防止 UI 误用尚未开放的覆盖上传与续传。
 */
class UseCaseProviderGateway(
    private val useCases: ProviderUseCases = ProviderUseCases(),
) : ProviderGateway {

    override fun providers(): UseCaseResult<List<ProviderSummary>> = useCases.providers()

    override fun openSession(providerId: String, auth: AuthInput): UseCaseResult<SessionHandle> =
        useCases.openSession(providerId, auth)

    override fun openSessionWithChallenge(
        providerId: String,
        auth: AuthInput,
        ticket: String,
        token: String,
    ): UseCaseResult<SessionHandle> =
        useCases.openSessionWithChallenge(providerId, auth, ticket, token)

    override fun resumeBlob(handle: SessionHandle): UseCaseResult<ByteArray> = useCases.resumeBlob(handle)

    override fun restoreSession(providerId: String, secret: ByteArray): UseCaseResult<SessionHandle> =
        useCases.restoreSession(providerId, secret)

    override fun closeSession(handle: SessionHandle): UseCaseResult<Unit> = useCases.closeSession(handle)

    override fun spaces(handle: SessionHandle): UseCaseResult<List<SpaceView>> = useCases.spaces(handle)

    override fun selectSpace(handle: SessionHandle, spaceId: String): UseCaseResult<Unit> =
        useCases.selectSpace(handle, spaceId)

    override fun listFiles(
        handle: SessionHandle,
        path: String,
        pageSize: UInt,
        cursor: String?,
    ): UseCaseResult<FilePage> = useCases.listFiles(handle, path, pageSize, cursor)

    override fun download(
        handle: SessionHandle,
        remotePath: String,
        localPath: String,
        overwrite: Boolean,
        resumeFrom: ULong,
    ): UseCaseResult<TransferReport> = useCases.download(handle, remotePath, localPath, overwrite, resumeFrom)

    override fun close() = useCases.close()
}
