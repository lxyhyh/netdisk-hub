package com.netdiskhub.app.ui

import com.netdiskhub.app.data.NoopSessionStore
import com.netdiskhub.app.data.SessionStore
import com.netdiskhub.app.usecase.ErrorKind
import com.netdiskhub.app.usecase.FilePage
import com.netdiskhub.app.usecase.ProviderGateway
import com.netdiskhub.app.usecase.ProviderSummary
import com.netdiskhub.app.usecase.SessionHandle
import com.netdiskhub.app.usecase.UseCaseError
import com.netdiskhub.app.usecase.UseCaseResult
import com.netdiskhub.core.AuthInput
import com.netdiskhub.core.RemoteFile
import com.netdiskhub.core.TransferReport
import java.io.File
import java.io.IOException
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicLong

/**
 * 登录 / 浏览 / 下载的全部状态机。
 *
 * 三条必须守住的规矩：
 * 1. 所有网关调用（最终会走到 UniFFI 的阻塞函数）都在 [worker] 上执行，主线程只做状态搬运。
 * 2. 会话句柄只放在这个类里，界面拿不到，也就没有把 token 泄漏到 Kotlin 的通道。
 * 3. 只有 [login] 会触发真实网络请求，构造、枚举、重组都不会。
 */
class AppController(
    private val gateway: ProviderGateway,
    private val worker: Executor,
    private val tempDir: File,
    private val providerId: String = MVP_PROVIDER_ID,
    private val sessionStore: SessionStore = NoopSessionStore,
) {

    private val lock = Any()
    private var session: SessionHandle? = null
    private var uiState = AppUiState()

    // 人机验证是「同一次登录」的第二段，密码必须留到验证结束才能续接请求；
    // 它只存在这个私有字段里，不进 AppUiState、不落盘、不打日志，
    // 验证成功、取消、失败或退出登录时立刻清掉。
    private var pendingChallenge: PendingLogin? = null
    private var listener: ((AppUiState) -> Unit)? = null

    // 已提交、已完成的后台任务数。一次登录会串起「登录 → 读目录」两段，
    // 只排一个探针任务并不能证明后者也跑完了，所以等待必须按任务计数收敛。
    private val submitted = AtomicLong(0)
    private val finished = AtomicLong(0)

    // 恢复只允许尝试一次（Compose 重组、Activity 重建都会再调 restoreNow）。
    private var restoreAttempted = false

    // 登录/退出会推进这个计数器，用来丢弃「已经过期」的恢复结果：
    // 用户点了退出，后台那次恢复就算成功也不许把会话写回来。
    private val generation = AtomicLong(0)

    /** 当前状态快照；界面线程随时可读。 */
    fun state(): AppUiState = synchronized(lock) { uiState }

    /** 注册状态回调；回调可能在后台线程触发。 */
    fun observe(listener: (AppUiState) -> Unit) {
        synchronized(lock) { this.listener = listener }
        listener(state())
    }

    fun onAccountChanged(value: String) = update { it.copy(account = value, accountError = null) }

    fun onPasswordChanged(value: String) = update { it.copy(password = value, passwordError = null) }

    /**
     * 登录。用户点一次按钮走一次，重复点击在 loginInProgress 上被挡掉。
     * 密码在本次尝试结束时（成功或失败）立刻从状态里清掉。
     */
    fun login() {
        val snapshot = state()
        if (snapshot.loginInProgress) {
            return
        }
        val validation = validateLogin(snapshot.account, snapshot.password)
        if (!validation.ok) {
            update { it.copy(accountError = validation.accountError, passwordError = validation.passwordError) }
            return
        }
        update { it.copy(loginInProgress = true, loginError = null) }
        val account = snapshot.account
        val password = snapshot.password
        submit { performLogin(account, password) }
    }

    /**
     * 用户完成官方验证码交互后回调。
     *
     * 只接收官方组件给出的 ticket / 令牌，交给 Rust 侧继续原生登录协议；
     * 这里不创建任何网页会话，也不把验证结果写进界面状态。
     */
    fun onVerificationSucceeded(ticket: String, token: String) {
        val pending = synchronized(lock) { pendingChallenge }
        if (pending == null) {
            return
        }
        if (synchronized(lock) { uiState.verificationSubmitting }) {
            return
        }
        update { it.copy(verificationSubmitting = true, verificationError = null) }
        submit { performChallengeLogin(pending, ticket, token) }
    }

    /** 用户关闭验证窗口。不重试登录，也不把验证失败当成密码错误。 */
    fun onVerificationDismissed() {
        synchronized(lock) { pendingChallenge = null }
        update { it.copy(verificationVisible = false, verificationSubmitting = false, verificationError = null) }
    }

    /** 验证组件本身出错（例如 H5 加载失败）。 */
    fun onVerificationFailed(message: String) {
        update { it.copy(verificationSubmitting = false, verificationError = message) }
    }

    /** 搜索框输入：只影响本地过滤，不发请求、不改变当前目录。 */
    fun onQueryChanged(value: String) = update { it.copy(query = value) }

    /** 清空搜索词，恢复完整列表。 */
    fun clearQuery() = update { it.copy(query = "") }

    /** 点同一维度翻转升降序；点不同维度切过去并回到升序。 */
    fun sortBy(option: SortOption) {
        update {
            if (it.sortOption == option) {
                it.copy(sortAscending = !it.sortAscending)
            } else {
                it.copy(sortOption = option, sortAscending = true)
            }
        }
    }

    /** 刷新当前目录：清空列表后按第一页重新取。 */
    fun refresh() {
        reload()
    }

    /** 进入子目录。路径直接取自 [RemoteEntry.path]，不在 Kotlin 里拼远程路径。 */
    fun enter(entry: RemoteEntry) {
        if (!entry.isDirectory) {
            return
        }
        update { it.copy(trail = descending(it.trail, entry.path)) }
        reload()
    }

    /** 返回上一级。 */
    fun up() {
        update { it.copy(trail = ascending(it.trail)) }
        reload()
    }

    /** 面包屑跳转到第 index 段；已在目标层时什么都不做，避免无谓刷新。 */
    fun jumpTo(index: Int) {
        val current = state()
        val next = trailTo(current.trail, index)
        if (next == current.trail) {
            return
        }
        update { it.copy(trail = next) }
        reload()
    }

    /**
     * 切换空间（坚果云的 sandbox：个人 / 团队 / 共享）。
     *
     * 只有 selectSpace 成功后才把 currentSpaceId 改过去，失败时保持原空间并给出错误，
     * 避免界面显示的空间与实际列目录用的空间不一致。
     */
    fun selectSpace(spaceId: String) {
        val snapshot = state()
        if (snapshot.currentSpaceId == spaceId) {
            return
        }
        val handle = synchronized(lock) { session }
        if (handle == null) {
            notify(UiNotice(sessionMissingMessage(), true))
            return
        }
        submit { performSelectSpace(handle, spaceId) }
    }

    /** 继续加载下一页；游标与 hasMore 原样来自上页响应，不做猜测。 */
    fun loadMore() {
        val snapshot = state()
        if (!snapshot.hasMore || snapshot.loadingMore) {
            return
        }
        val cursor = snapshot.nextCursor ?: return
        val handle = synchronized(lock) { session } ?: return
        update { it.copy(loadingMore = true) }
        val path = snapshot.currentPath
        submit { performLoad(handle, path, cursor) }
    }

    /** 下载：先落到私有缓存临时文件，再写用户选定的保存目标，最后清理临时文件。 */
    fun download(entry: RemoteEntry, target: SaveTarget) {
        if (entry.isDirectory) {
            return
        }
        val snapshot = state()
        if (snapshot.downloadingPath != null) {
            return
        }
        val handle = synchronized(lock) { session }
        if (handle == null) {
            notify(UiNotice(sessionMissingMessage(), true))
            return
        }
        update { it.copy(downloadingPath = entry.path) }
        submit { performDownload(handle, entry, target) }
    }

    /** 用户主动退出：关会话，清掉所有目录状态，回到登录页。 */
    fun logout() {
        val handle = synchronized(lock) { session }
        synchronized(lock) {
            session = null
            pendingChallenge = null
            // 退出后任何在途的恢复都作废，不允许它把会话写回来。
            generation.incrementAndGet()
            restoreAttempted = true
        }
        sessionStore.clear(providerId)
        update { AppUiState() }
        if (handle != null) {
            submit { gateway.closeSession(handle) }
        }
    }

    fun clearNotice() = update { it.copy(notice = null) }

    /** ViewModel 销毁时释放：先尽可能关会话，再关掉网关持有的客户端。 */
    fun close() {
        val handle = synchronized(lock) { session }
        synchronized(lock) {
            session = null
            pendingChallenge = null
        }
        if (handle != null) {
            submit { gateway.closeSession(handle) }
        }
        submit { gateway.close() }
    }

    /**
     * 启动时尝试恢复上次保存的会话。**只执行一次**。
     *
     * 范围严格限定：存在已保存的加密会话时尝试一次，成功后按正常首屏流程读目录；
     * 不做周期刷新、不在后台重新登录、不无限重试。
     */
    fun restoreNow() {
        val shouldRun = synchronized(lock) {
            if (restoreAttempted) {
                false
            } else {
                restoreAttempted = true
                true
            }
        }
        if (!shouldRun) {
            return
        }
        val start = generation.get()
        // 这里只做一次文件存在性判断：解密要碰 Keystore，不能放在调用方线程
        //（AppViewModel.init 在主线程）。真正的 load 在后台任务里做。
        if (!sessionStore.exists(providerId)) {
            // 没有保存的会话：什么都不做，登录页照常显示。
            return
        }
        update { it.copy(restoringSession = true, restoreError = null) }
        submit { loadAndRestore(start) }
    }

    private fun loadAndRestore(start: Long) {
        val secret = sessionStore.load(providerId)
        if (secret == null) {
            // 文件在，但解不开（Keystore 密钥被清 / 标签不匹配）：按没有会话处理。
            update { it.copy(restoringSession = false) }
            return
        }
        performRestore(secret, start)
    }

    private fun performRestore(secret: ByteArray, start: Long) {
        val result = gateway.restoreSession(providerId, secret)
        secret.fill(0)
        // 用户在这期间登录或退出了：这次恢复的结果已经过期，直接丢掉。
        if (generation.get() != start) {
            (result as? UseCaseResult.Success)?.let { submit { gateway.closeSession(it.value) } }
            return
        }
        when (result) {
            is UseCaseResult.Success -> {
                update { it.copy(restoringSession = false, restoreError = null) }
                onLoginSuccess(result.value)
            }
            is UseCaseResult.Failure -> onRestoreFailure(result.error)
        }
    }

    /**
     * 恢复失败的分流。
     *
     * 只有服务端明确判定凭据作废才删本地数据；网络类失败必须保留，让用户能重试，
     * 否则一次断网就会让「自动恢复」变成「每次都要重输密码」。
     */
    private fun onRestoreFailure(error: UseCaseError) {
        if (error.kind == ErrorKind.AUTH_FAILED || error.kind == ErrorKind.INVALID_SESSION) {
            sessionStore.clear(providerId)
        }
        update {
            it.copy(
                restoringSession = false,
                restoreError = messageFor(error.kind, error.detail),
            )
        }
    }

    /** 用户主动重试恢复（只针对网络类失败）。 */
    fun retryRestore() {
        val loaded = sessionStore.load(providerId) ?: return
        val start = generation.get()
        update { it.copy(restoringSession = true, restoreError = null) }
        submit { performRestore(loaded, start) }
    }

    /** 用户放弃恢复提示，直接手动登录。 */
    fun dismissRestoreError() = update { it.copy(restoreError = null) }

    /** 测试用：等 worker 上已提交的任务全部跑完。生产代码不调用。 */
    internal fun awaitIdle(timeoutMs: Long = 10_000L): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (finished.get() >= submitted.get()) {
                return true
            }
            Thread.sleep(1L)
        }
        return finished.get() >= submitted.get()
    }

    /** 所有后台任务的唯一入口：计数必须在提交线程上做，才能让 awaitIdle 覆盖嵌套提交。 */
    private fun submit(block: () -> Unit) {
        submitted.incrementAndGet()
        worker.execute {
            try {
                block()
            } finally {
                finished.incrementAndGet()
            }
        }
    }

    private fun performLogin(account: String, password: String) {
        when (val result = gateway.openSession(providerId, AuthInput.Password(account, password))) {
            is UseCaseResult.Success -> onLoginSuccess(result.value)
            is UseCaseResult.Failure -> onLoginFailureOrChallenge(account, password, result.error)
        }
    }

    /** 登录失败：需要人机验证时转入验证流程，其余情况按普通失败处理。 */
    private fun onLoginFailureOrChallenge(account: String, password: String, error: UseCaseError) {
        if (error.kind != ErrorKind.HUMAN_VERIFICATION_REQUIRED) {
            onLoginFailure(error)
            return
        }
        synchronized(lock) { pendingChallenge = PendingLogin(account, password) }
        update {
            it.copy(
                loginInProgress = false,
                loginError = null,
                password = "",
                verificationVisible = true,
                verificationSubmitting = false,
                verificationError = null,
            )
        }
    }

    private fun performChallengeLogin(pending: PendingLogin, ticket: String, token: String) {
        val result = gateway.openSessionWithChallenge(
            providerId,
            AuthInput.Password(pending.account, pending.password),
            ticket,
            token,
        )
        synchronized(lock) { pendingChallenge = null }
        when (result) {
            is UseCaseResult.Success -> {
                update { it.copy(verificationVisible = false, verificationSubmitting = false, verificationError = null) }
                onLoginSuccess(result.value)
            }
            is UseCaseResult.Failure -> update {
                it.copy(
                    verificationSubmitting = false,
                    verificationError = messageFor(result.error.kind, result.error.detail),
                    password = "",
                )
            }
        }
    }

    private data class PendingLogin(val account: String, val password: String)

    private fun onLoginSuccess(handle: SessionHandle) {
        val name = providerNameOf(handle)
        synchronized(lock) {
            session = handle
            // 手动登录成功：作废此前所有在途的恢复结果。
            generation.incrementAndGet()
        }
        update {
            it.copy(
                loginInProgress = false,
                loginError = null,
                loggedIn = true,
                providerName = name,
                password = "",
                trail = rootTrail(),
            )
        }
        formatSession(handle)
        submit { performSpaces(handle) }
        reload()
    }

    /**
     * 把当前会话交给加密存储。
     *
     * 保存失败不改变登录结果，但必须告诉用户「下次还要重新登录」，不假装持久化成功。
     */
    private fun formatSession(handle: SessionHandle) {
        val blob = when (val result = gateway.resumeBlob(handle)) {
            is UseCaseResult.Success -> result.value
            // 不支持的 Provider（例如没有可持久化凭据的 Mock）不算错误，静默跳过。
            is UseCaseResult.Failure -> return
        }
        val saved = sessionStore.save(handle.providerId, blob)
        if (!saved) {
            notify(UiNotice(NOT_SAVED, true))
        }
    }

    /**
     * 读取可切换空间。失败不阻塞目录：这只是一条补充信息，
     * 拿不到就退回单空间行为，而不是把用户挡在登录页外。
     */
    private fun performSpaces(handle: SessionHandle) {
        val listed = when (val result = gateway.spaces(handle)) {
            is UseCaseResult.Success -> result.value
            is UseCaseResult.Failure -> return
        }
        val entries = listed.map { SpaceEntry(it.id, it.name, it.isDefault) }
        val fallback = entries.firstOrNull { it.isDefault }?.id ?: entries.firstOrNull()?.id
        update { it.copy(spaces = entries, currentSpaceId = it.currentSpaceId ?: fallback) }
    }

    private fun performSelectSpace(handle: SessionHandle, spaceId: String) {
        when (val result = gateway.selectSpace(handle, spaceId)) {
            is UseCaseResult.Success -> {
                update { it.copy(currentSpaceId = spaceId, trail = rootTrail()) }
                reload()
            }
            is UseCaseResult.Failure -> update {
                it.copy(listError = messageFor(result.error.kind, result.error.detail))
            }
        }
    }

    private fun onLoginFailure(error: UseCaseError) {
        update {
            it.copy(
                loginInProgress = false,
                loginError = messageFor(error.kind, error.detail),
                password = "",
            )
        }
    }

    /** Provider 展示名来自 [ProviderGateway.providers]；枚举本身不发网络请求。 */
    private fun providerNameOf(handle: SessionHandle): String {
        val found = providersOrEmpty().firstOrNull { it.id == handle.providerId }
        return found?.displayName ?: ""
    }

    /** providers() 失败时退化为空列表：展示名为空只是标题不好看，不该挡住登录。 */
    private fun providersOrEmpty(): List<ProviderSummary> {
        val result = gateway.providers()
        return (result as? UseCaseResult.Success)?.value ?: emptyList()
    }

    private fun reload() {
        val snapshot = state()
        val handle = synchronized(lock) { session }
        if (handle == null) {
            update { it.copy(listLoading = false, listError = sessionMissingMessage()) }
            return
        }
        update {
            it.copy(
                entries = emptyList(),
                nextCursor = null,
                hasMore = false,
                listLoading = true,
                listError = null,
            )
        }
        val path = snapshot.currentPath
        submit { performLoad(handle, path, null) }
    }

    private fun performLoad(handle: SessionHandle, path: String, cursor: String?) {
        when (val result = gateway.listFiles(handle, path, cursor = cursor)) {
            is UseCaseResult.Success -> applyPage(result.value, cursor != null)
            is UseCaseResult.Failure -> applyListFailure(result.error, cursor != null)
        }
    }

    private fun applyPage(page: FilePage, appending: Boolean) {
        val entries = page.entries.map(::toEntry)
        update { current ->
            current.copy(
                entries = if (appending) current.entries + entries else entries,
                nextCursor = page.nextCursor,
                hasMore = page.hasMore && page.nextCursor != null,
                listLoading = false,
                loadingMore = false,
                listError = null,
            )
        }
    }

    private fun applyListFailure(error: UseCaseError, appending: Boolean) {
        val text = messageFor(error.kind, error.detail)
        update {
            it.copy(
                listLoading = false,
                loadingMore = false,
                listError = if (appending) it.listError ?: text else text,
            )
        }
    }

    private fun performDownload(handle: SessionHandle, entry: RemoteEntry, target: SaveTarget) {
        val temp = newTempFile()
        val notice = when (val result = gateway.download(handle, entry.path, temp.absolutePath)) {
            is UseCaseResult.Success -> deliver(temp, target, entry.name, result.value)
            is UseCaseResult.Failure -> UiNotice(messageFor(result.error.kind, result.error.detail), true)
        }
        temp.delete()
        update { it.copy(downloadingPath = null, notice = notice) }
    }

    /** 把临时文件写进用户选定的位置。写失败时临时文件仍会被调用方清掉。 */
    private fun deliver(temp: File, target: SaveTarget, displayName: String, report: TransferReport): UiNotice {
        val sink = target.openOutputStream() ?: return UiNotice(SAVE_TARGET_UNAVAILABLE, true)
        return try {
            temp.inputStream().use { input -> sink.use { output -> input.copyTo(output) } }
            UiNotice(displayName + " 已保存（" + formatByteSize(report.bytes.toLong()) + "）", false)
        } catch (failure: IOException) {
            (SAVE_COPY_FAILED + (failure.message ?: "")).trim().let { UiNotice(it, true) }
        }
    }

    private fun toEntry(file: RemoteFile) = RemoteEntry(
        name = file.name,
        path = file.path.value,
        isDirectory = file.isDir,
        sizeBytes = file.size.toLong(),
        modifiedMs = file.modifiedMs?.toLong(),
    )

    private fun newTempFile(): File = File.createTempFile("netdiskhub-download-", ".part", tempDir)

    private fun sessionMissingMessage(): String = messageFor(ErrorKind.INVALID_SESSION, "")

    private fun notify(notice: UiNotice) = update { it.copy(notice = notice) }

    private fun update(transform: (AppUiState) -> AppUiState) {
        val published = synchronized(lock) {
            val next = transform(uiState)
            uiState = next
            next to listener
        }
        published.second?.invoke(published.first)
    }

    companion object {
        const val SAVE_TARGET_UNAVAILABLE: String = "无法写入所选位置，请换一个目录重试"
        const val SAVE_COPY_FAILED: String = "保存到所选位置失败："
        const val NOT_SAVED: String = "登录成功，但这台设备没能保存登录状态，下次打开还要重新登录"
    }
}
