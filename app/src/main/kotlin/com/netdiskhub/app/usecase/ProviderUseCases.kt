package com.netdiskhub.app.usecase

import android.os.Looper
import com.netdiskhub.core.AuthInput
import com.netdiskhub.core.ClientEnv
import com.netdiskhub.core.HumanChallenge
import com.netdiskhub.core.ListOptions
import com.netdiskhub.core.NetdiskClient
import com.netdiskhub.core.Quota
import com.netdiskhub.core.RemoteFile
import com.netdiskhub.core.RemotePath
import com.netdiskhub.core.Session
import com.netdiskhub.core.Space
import com.netdiskhub.core.TransferOpts
import com.netdiskhub.core.TransferReport
import com.netdiskhub.core.providerIds
import com.netdiskhub.core.providerInfo

/** Provider 的通用视图。字段与任何具体网盘无关。 */
data class ProviderSummary(
    val id: String,
    val displayName: String,
    val authMethods: List<String>,
    val supportsCursor: Boolean,
)

/** 一个可切换的网盘空间。id 只在本会话内有效，不是网盘真实 id。 */
data class SpaceView(
    val id: String,
    val name: String,
    val isDefault: Boolean,
)

/** 一页文件。分页游标为 null 表示没有下一页。 */
data class FilePage(
    val entries: List<RemoteFile>,
    val nextCursor: String?,
    val hasMore: Boolean,
)

/**
 * Kotlin 侧的会话句柄。
 *
 * 只暴露 handleId 与 providerId；Rust 的 Session 对象、认证凭据、token 一律不出现。
 */
class SessionHandle internal constructor(
    val handleId: String,
    val providerId: String,
) {
    override fun toString(): String =
        "SessionHandle(handleId=" + handleId + ", providerId=" + providerId + ")"
}

/**
 * Kotlin UseCase 层：把 UniFFI 的阻塞调用包成「统一结果 + 统一错误」，并管理会话生命周期。
 *
 * 三条硬约束：
 * 1. 所有方法都是阻塞调用，必须在后台线程执行；在主线程调用直接抛 [MainThreadViolationException]。
 * 2. 只使用通用 Provider 概念，不出现任何具体网盘的字段、协议或特例。
 * 3. 不打印、不返回任何凭据、验证码、ticket 或会话 token。
 */
class ProviderUseCases(
    private val env: ClientEnv? = null,
) : AutoCloseable {

    private val lock = Any()
    private val clients = LinkedHashMap<String, NetdiskClient>()
    private val sessions = LinkedHashMap<String, SessionEntry>()
    private var nextHandle: Long = 1L

    private class SessionEntry(
        val providerId: String,
        val client: NetdiskClient,
        val session: Session,
    )

    /** 列出所有可用 Provider 及其基本信息。 */
    fun providers(): UseCaseResult<List<ProviderSummary>> = guarded("providers") {
        providerIds().map { id ->
            // 顶层 providerInfo 不构造客户端，因此枚举 Provider 不依赖设备环境，
            // 也不会因为缺少 machine_name 而失败。
            val info = providerInfo(id)
            ProviderSummary(
                id = info.id,
                displayName = info.displayName,
                authMethods = info.authMethods,
                supportsCursor = info.supportsCursor,
            )
        }
    }

    /** 用给定认证方式登录，成功后返回 Kotlin 侧会话句柄。 */
    fun openSession(providerId: String, auth: AuthInput): UseCaseResult<SessionHandle> =
        guarded("openSession") {
            val client = clientFor(providerId)
            val session = client.connect(auth)
            remember(providerId, client, session)
        }

    /**
     * 人机验证完成后继续登录。
     *
     * 与 [openSession] 走同一套会话登记逻辑，只是把官方验证码组件拿到的
     * ticket / token 交给 Rust 侧继续原生协议，不创建任何网页会话。
     */
    fun openSessionWithChallenge(
        providerId: String,
        auth: AuthInput,
        ticket: String,
        token: String,
    ): UseCaseResult<SessionHandle> = guarded("openSessionWithChallenge") {
        val client = clientFor(providerId)
        val session = client.connectWithChallenge(auth, HumanChallenge(ticket = ticket, token = token))
        remember(providerId, client, session)
    }

    private fun remember(providerId: String, client: NetdiskClient, session: Session): SessionHandle =
        synchronized(lock) {
            val id = "kh-" + nextHandle
            nextHandle += 1
            sessions[id] = SessionEntry(providerId, client, session)
            SessionHandle(id, providerId)
        }

    /**
     * 导出可持久化的会话凭据。
     *
     * 返回的字节含明文 token，调用方必须立刻加密落盘，不得打印、不得放进界面状态。
     * 不支持的 Provider 返回 UNSUPPORTED。
     */
    fun resumeBlob(handle: SessionHandle): UseCaseResult<ByteArray> = guarded("resumeBlob") {
        val entry = entryFor(handle)
        entry.client.resumeBlob(entry.session)
    }

    /**
     * 用保存的字节恢复会话。
     *
     * 数据损坏返回 INVALID_ARGUMENT；凭据被服务端拒绝返回 AUTH_FAILED / INVALID_SESSION，
     * 调用方应删除本地保存的数据。
     */
    fun restoreSession(providerId: String, secret: ByteArray): UseCaseResult<SessionHandle> =
        guarded("restoreSession") {
            val client = clientFor(providerId)
            val session = client.restoreSession(secret)
            remember(providerId, client, session)
        }

    /** 关闭会话并释放 Rust 侧句柄。重复关闭返回 INVALID_SESSION。 */
    fun closeSession(handle: SessionHandle): UseCaseResult<Unit> = guarded("closeSession") {
        val entry = synchronized(lock) { sessions.remove(handle.handleId) }
            ?: throw UnknownSessionException()
        entry.session.close()
    }

    /** 列目录，支持游标分页。pageSize = 0 表示使用 Provider 默认页长。 */
    fun listFiles(
        handle: SessionHandle,
        path: String,
        pageSize: UInt = 0u,
        cursor: String? = null,
    ): UseCaseResult<FilePage> = guarded("listFiles") {
        val entry = entryFor(handle)
        val page = entry.client.list(
            entry.session,
            RemotePath(path),
            ListOptions(pageSize = pageSize, cursor = cursor),
        )
        FilePage(entries = page.entries, nextCursor = page.nextCursor, hasMore = page.hasMore)
    }

    /** 可切换的空间；单空间 Provider 返回空列表。 */
    fun spaces(handle: SessionHandle): UseCaseResult<List<SpaceView>> = guarded("spaces") {
        val entry = entryFor(handle)
        entry.client.spaces(entry.session).map { SpaceView(it.id, it.name, it.isDefault) }
    }

    /** 切换会话使用的空间。只改 Rust 侧会话状态，不发网络请求。 */
    fun selectSpace(handle: SessionHandle, spaceId: String): UseCaseResult<Unit> =
        guarded("selectSpace") {
            val entry = entryFor(handle)
            entry.client.selectSpace(entry.session, spaceId)
        }

    /** 查询单个文件的详情。 */
    fun statFile(handle: SessionHandle, path: String): UseCaseResult<RemoteFile> =
        guarded("statFile") {
            val entry = entryFor(handle)
            entry.client.stat(entry.session, RemotePath(path))
        }

    /** 查询配额。 */
    fun quota(handle: SessionHandle): UseCaseResult<Quota> = guarded("quota") {
        val entry = entryFor(handle)
        entry.client.quota(entry.session)
    }

    /** 上传本地文件到远端路径。localPath 必须是宿主上的绝对路径。 */
    fun upload(
        handle: SessionHandle,
        localPath: String,
        remotePath: String,
        overwrite: Boolean = false,
        resumeFrom: ULong = 0uL,
    ): UseCaseResult<TransferReport> = guarded("upload") {
        val entry = entryFor(handle)
        entry.client.upload(
            entry.session,
            localPath,
            RemotePath(remotePath),
            TransferOpts(overwrite = overwrite, resumeFrom = resumeFrom),
        )
    }

    /** 下载远端文件到本地路径。 */
    fun download(
        handle: SessionHandle,
        remotePath: String,
        localPath: String,
        overwrite: Boolean = false,
        resumeFrom: ULong = 0uL,
    ): UseCaseResult<TransferReport> = guarded("download") {
        val entry = entryFor(handle)
        entry.client.download(
            entry.session,
            RemotePath(remotePath),
            localPath,
            TransferOpts(overwrite = overwrite, resumeFrom = resumeFrom),
        )
    }

    /** 删除文件或空目录。 */
    fun remove(handle: SessionHandle, path: String): UseCaseResult<Unit> = guarded("remove") {
        val entry = entryFor(handle)
        entry.client.remove(entry.session, RemotePath(path))
    }

    /** 重命名 / 移动。 */
    fun rename(handle: SessionHandle, from: String, to: String): UseCaseResult<Unit> =
        guarded("rename") {
            val entry = entryFor(handle)
            entry.client.rename(entry.session, RemotePath(from), RemotePath(to))
        }

    /** 新建目录。 */
    fun mkdir(handle: SessionHandle, path: String): UseCaseResult<Unit> = guarded("mkdir") {
        val entry = entryFor(handle)
        entry.client.mkdir(entry.session, RemotePath(path))
    }

    /** 释放全部会话与客户端。 */
    override fun close() {
        val entries = synchronized(lock) {
            val snapshot = sessions.values.toList()
            sessions.clear()
            snapshot
        }
        for (entry in entries) {
            runCatching { entry.session.close() }
        }
        val clientsToClose = synchronized(lock) {
            val snapshot = clients.values.toList()
            clients.clear()
            snapshot
        }
        for (client in clientsToClose) {
            runCatching { client.close() }
        }
    }

    private fun clientFor(providerId: String): NetdiskClient = synchronized(lock) {
        clients.getOrPut(providerId) { NetdiskClient(providerId, env) }
    }

    private fun entryFor(handle: SessionHandle): SessionEntry =
        synchronized(lock) { sessions[handle.handleId] } ?: throw UnknownSessionException()

    private fun <T> guarded(operation: String, block: () -> T): UseCaseResult<T> {
        requireBackgroundThread(operation)
        return try {
            UseCaseResult.Success(block())
        } catch (error: OutOfMemoryError) {
            throw error
        } catch (throwable: Throwable) {
            UseCaseResult.Failure(mapThrowable(throwable))
        }
    }

    private fun requireBackgroundThread(operation: String) {
        if (isMainThread()) {
            throw MainThreadViolationException(operation)
        }
    }

    /**
     * 宿主线程判定。抽成独立函数有两个原因：
     * 1. 主线程检查是唯一一处直接依赖 android.os.Looper 的地方，集中后好盯；
     * 2. 分支判断与抛异常拆开，圈复杂度各自变小，便于满足 CRAP 门禁。
     */
    private fun isMainThread(): Boolean {
        val current = Looper.myLooper() ?: return false
        return current === Looper.getMainLooper()
    }
}
