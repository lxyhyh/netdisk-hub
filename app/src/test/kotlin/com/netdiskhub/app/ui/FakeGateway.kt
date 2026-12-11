package com.netdiskhub.app.ui

import com.netdiskhub.app.usecase.ErrorKind
import com.netdiskhub.app.usecase.FilePage
import com.netdiskhub.app.usecase.ProviderGateway
import com.netdiskhub.app.usecase.ProviderSummary
import com.netdiskhub.app.usecase.SessionHandle
import com.netdiskhub.app.usecase.SpaceView
import com.netdiskhub.app.usecase.UseCaseError
import com.netdiskhub.app.usecase.UseCaseResult
import com.netdiskhub.core.AuthInput
import com.netdiskhub.core.RemoteFile
import com.netdiskhub.core.RemotePath
import com.netdiskhub.core.TransferReport

/**
 * 宿主 JVM 上的假网关。
 *
 * 它记录每次调用，因此测试可以断言"启动与重组不联网"、"重复点击只发一次登录"、
 * "退出时确实关掉了会话"这些行为，而完全不需要 cdylib 或真实服务端。
 */
internal open class FakeGateway : ProviderGateway {

    /** 调用记录。Controller 在后台线程调用，测试线程同时读，必须用同步列表。 */
    val calls: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())

    /** 每次 openSession 的返回值；默认成功。 */
    var nextLogin: UseCaseResult<SessionHandle> = UseCaseResult.Success(SessionHandle("kh-fake", PROVIDER_ID))

    /** 按目录路径给出结果；默认空目录。 */
    val pages = LinkedHashMap<String, UseCaseResult<FilePage>>()

    var nextDownload: UseCaseResult<TransferReport> = UseCaseResult.Success(TransferReport(3uL, 0uL))

    /** 让 download 真的写字节到目标文件，验证复制链路。 */
    var downloadBytes: ByteArray? = null

    var closed: Boolean = false

    override open fun providers(): UseCaseResult<List<ProviderSummary>> {
        calls += "providers"
        return UseCaseResult.Success(listOf(ProviderSummary(PROVIDER_ID, "坚果云", listOf("password"), true)))
    }

    override open fun openSession(providerId: String, auth: AuthInput): UseCaseResult<SessionHandle> {
        calls += "openSession"
        return nextLogin
    }

    /** 人机验证续接的返回值；默认与 [nextLogin] 相同。 */
    var nextChallengeLogin: UseCaseResult<SessionHandle>? = null

    override open fun openSessionWithChallenge(
        providerId: String,
        auth: AuthInput,
        ticket: String,
        token: String,
    ): UseCaseResult<SessionHandle> {
        calls += "openSessionWithChallenge:" + ticket.length + ":" + token.length
        return nextChallengeLogin ?: nextLogin
    }

    /** 导出的会话凭据；默认给一段可辨认的假字节。 */
    var nextResumeBlob: UseCaseResult<ByteArray> = UseCaseResult.Success(ByteArray(4) { 7 })

    /** 恢复会话的返回值；默认成功。 */
    var nextRestore: UseCaseResult<SessionHandle> = UseCaseResult.Success(SessionHandle("kh-restored", PROVIDER_ID))

    override open fun resumeBlob(handle: SessionHandle): UseCaseResult<ByteArray> {
        calls += "resumeBlob"
        return nextResumeBlob
    }

    override open fun restoreSession(providerId: String, secret: ByteArray): UseCaseResult<SessionHandle> {
        calls += "restoreSession:" + secret.size
        return nextRestore
    }

    override open fun closeSession(handle: SessionHandle): UseCaseResult<Unit> {
        calls += "closeSession"
        return UseCaseResult.Success(Unit)
    }

    /** 可切换空间；默认空列表，让用例保持单空间行为。 */
    var spaces: List<SpaceView> = emptyList()

    /** 每次 spaces 的返回值；默认成功且用 [spaces]。 */
    var nextSpaces: UseCaseResult<List<SpaceView>>? = null

    /** 每次 selectSpace 的返回值；默认成功。 */
    var nextSelectSpace: UseCaseResult<Unit> = UseCaseResult.Success(Unit)

    override open fun spaces(handle: SessionHandle): UseCaseResult<List<SpaceView>> {
        calls += "spaces"
        return nextSpaces ?: UseCaseResult.Success(spaces)
    }

    override open fun selectSpace(handle: SessionHandle, spaceId: String): UseCaseResult<Unit> {
        calls += "selectSpace:" + spaceId
        return nextSelectSpace
    }

    override open fun listFiles(
        handle: SessionHandle,
        path: String,
        pageSize: UInt,
        cursor: String?,
    ): UseCaseResult<FilePage> {
        calls += "listFiles:" + path + ":" + (cursor ?: "-")
        return pages[path + "|" + (cursor ?: "")] ?: UseCaseResult.Success(FilePage(emptyList(), null, false))
    }

    override open fun download(
        handle: SessionHandle,
        remotePath: String,
        localPath: String,
        overwrite: Boolean,
        resumeFrom: ULong,
    ): UseCaseResult<TransferReport> {
        calls += "download:" + remotePath
        downloadBytes?.let { bytes -> java.io.File(localPath).writeBytes(bytes) }
        return nextDownload
    }

    override open fun close() {
        closed = true
        calls += "close"
    }

    companion object {
        const val PROVIDER_ID: String = "nutstore"
    }
}

internal fun entry(
    name: String,
    path: String,
    isDirectory: Boolean = false,
    size: Long = 0L,
): RemoteEntry = RemoteEntry(name, path, isDirectory, size)

internal fun remoteFile(
    name: String,
    path: String,
    isDirectory: Boolean = false,
    size: Long = 0L,
): RemoteFile = RemoteFile(
    name = name,
    path = RemotePath(path),
    isDir = isDirectory,
    size = size.toULong(),
    modifiedMs = null,
    id = null,
)

internal fun page(vararg files: RemoteFile, cursor: String? = null): FilePage =
    FilePage(files.toList(), cursor, cursor != null)

internal fun failure(kind: ErrorKind, detail: String = ""): UseCaseResult<Nothing> =
    UseCaseResult.Failure(UseCaseError(kind, detail))
