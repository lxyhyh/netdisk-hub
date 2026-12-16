package com.netdiskhub.app.ui

import com.netdiskhub.app.data.NoopSessionStore
import com.netdiskhub.app.data.SessionStore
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

    /**
     * 刷新当前位置。
     *
     * 虚拟根目录刷新的是空间列表（那里列的是空间，不是某个目录的内容）；
     * 空间内刷新的是当前目录。两者都不改变导航态。
     *
     * 刷新是「就地刷新」：同步把 [AppUiState.refreshing] 置成 true（否则下拉指示器
     * 会立刻回弹），期间保留旧列表、不触发骨架屏（不设 listLoading、不清 entries）。
     */
    fun refresh() {
        if (state().nav is NavState.HubRoot) {
            refreshSpaces()
            return
        }
        refreshCurrentDirectory()
    }

    /**
     * 进入子目录。
     *
     * 路径直接取自 [RemoteEntry.path]，不在 Kotlin 里拼远程路径；
     * 导航态同时前进到 [NavState.RemoteDirectory]，否则列表会停在上一层。
     */
    fun enter(entry: RemoteEntry) {
        if (!entry.isDirectory) {
            return
        }
        // 虚拟根目录列的是空间，不是目录内容：这里没有「子目录」可进。
        // 空间条目走 [enterSpace]，不经过这里。
        val spaceId = spaceIdOf(state().nav) ?: return
        update {
            val next = NavState.RemoteDirectory(spaceId, entry.path)
            // 层级栈由导航态派生：两处各写一份迟早会分叉，位置菜单就会少一层祖先。
            it.copy(trail = trailFor(next, it.trail), nav = next, navError = null)
        }
        reload()
    }

    /**
     * 统一返回：目录 → 上一级；空间根目录 → 虚拟根目录；虚拟根目录 → 退出应用。
     *
     * 去哪一层由 [backTarget] 决定，这里不自己判层级。虚拟根目录下不改任何状态：
     * 退出应用是界面的事（系统返回键），状态层只负责把三档语义表达清楚。
     */
    fun up() {
        val target = backTarget(state().nav)
        if (target !is BackTarget.Navigate) {
            return
        }
        val next = target.navState
        update {
            it.copy(
                nav = next,
                currentSpaceId = spaceIdOf(next) ?: it.currentSpaceId,
                trail = trailFor(next, it.trail),
                query = if (next is NavState.HubRoot) "" else it.query,
                navError = null,
            )
        }
        reloadCurrentLocation()
    }

    /**
     * 位置菜单跳转到第 index 段；已在目标层时什么都不做，避免无谓刷新。
     *
     * 层级栈是连续的一段，跳回根层就是跳回该空间根目录，跳到更浅的层就是那个目录。
     */
    fun jumpTo(index: Int) {
        val current = state()
        val targetTrail = trailTo(current.trail, index)
        if (targetTrail == current.trail) {
            return
        }
        update {
            val reached = navStateForTrail(targetTrail, spaceIdOf(it.nav) ?: it.currentSpaceId)
            if (reached == null) {
                // 认不出目标属于哪个空间时不猜：宁可原地不动，也不把用户带到一个错的网盘位置。
                it
            } else {
                it.copy(nav = reached, trail = trailFor(reached, it.trail), navError = null)
            }
        }
        reloadCurrentLocation()
    }

    /**
     * 进入某个空间的根目录（虚拟根目录里点空间条目）。
     *
     * 空间不是可切换的菜单项，而是统一文件树里的一层：进入后导航态是
     * [NavState.SpaceRoot]，位置菜单只列「我的文件」+ 该空间根。
     *
     * 已经在同一个空间里（例如从空间内目录回到空间根）不需要再切一次空间，
     * 否则会白跑一轮网络请求；只有真正换了空间才走 selectSpace。
     */
    fun enterSpace(spaceId: String) {
        if (spaceId.isBlank() || !spaceIsKnown(spaceId)) {
            update { it.copy(navError = UNKNOWN_SPACE) }
            return
        }
        selectSpace(spaceId)
    }

    /**
     * 回到虚拟根目录（空间根目录的返回箭头、位置菜单的「我的文件」都走这里）。
     *
     * 列表回到空间列表，搜索词清空：虚拟根目录没有搜索入口，留着只会让再次进入空间时
     * 看到一个被过滤过的空列表。
     */
    fun goHubRoot() {
        update {
            it.copy(
                nav = NavState.HubRoot,
                trail = trailFor(NavState.HubRoot, it.trail),
                query = "",
                navError = null,
            )
        }
        // 上一个目录的条目属于别的位置，留在状态里会被误读成虚拟根的数据。
        clearListing()
    }

    /**
     * 切换空间（坚果云的 sandbox：个人 / 团队 / 共享）。
     *
     * 保留给「进入空间」内部使用：它是 Provider 侧的 sandbox 切换，不是界面上的切换器。
     * 只有 selectSpace 成功后才把 currentSpaceId 改过去，失败时保持原空间并给出错误，
     * 避免界面显示的空间与实际列目录用的空间不一致。
     */
    fun selectSpace(spaceId: String) {
        if (currentSpaceAlreadySelected(spaceId)) {
            // 登录后 currentSpaceId 已经是默认空间：用户点它时不该「点了没反应」，
            // 这里只推进导航态并列目录，不再打一次 selectSpace。
            moveToSpaceRoot(spaceId)
            return
        }
        val handle = synchronized(lock) { session }
        if (handle == null) {
            notify(UiNotice(sessionMissingMessage(), true))
            return
        }
        submit { performSelectSpace(handle, spaceId) }
    }

    /**
     * 继续加载下一页；游标与 hasMore 原样来自上页响应，不做猜测。
     *
     * 该不该发、发给哪个路径由 [pagingRequestOf] 判定（虚拟根目录没有分页，
     * 那条规则在纯函数里，不在这里重复）。路径与 nav 同源，不按 trail 取。
     */
    fun loadMore() {
        val request = pagingRequestOf(state()) ?: return
        val handle = synchronized(lock) { session } ?: return
        update { it.copy(loadingMore = true) }
        submit { performLoad(handle, request.path, request.cursor) }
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
        // 登录成功（含会话恢复）一律停在虚拟根目录：首屏列的是空间，
        // 用户点某个空间条目后才列该空间的内容（T-208 验收 1）。
        update {
            it.copy(
                loginInProgress = false,
                loginError = null,
                loggedIn = true,
                providerName = name,
                password = "",
                trail = rootTrail(),
                nav = NavState.HubRoot,
                query = "",
                navError = null,
            )
        }
        formatSession(handle)
        // 首屏只列空间，不预读任何目录：虚拟根目录不展示某个空间的内容，
        // 提前拉一份只会在进入时再被丢掉，还多打一次网络请求。
        // 先清残留再提任务：反过来的话后台任务可能先写进去，又被这里清掉。
        clearListing()
        submit { performSpaces(handle) }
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
            is UseCaseResult.Failure -> {
                // 列空间失败不把用户挡在门外：退回单空间行为，直接进它自己的根目录。
                enterTheOnlySpaceIfStillAtHub(state().currentSpaceId)
                return
            }
        }
        val entries = spaceEntriesOf(listed)
        update { it.copy(spaces = entries, currentSpaceId = it.currentSpaceId ?: defaultSpaceIdOf(entries)) }
        if (entries.isEmpty()) {
            // Provider 没有空间概念（单空间 / 直连网盘）：虚拟根目录下没有任何可选的空间文件夹，
            // 能进的只有它自己的根目录。让它停在空根目录就是死路，所以直接进去。
            enterTheOnlySpaceIfStillAtHub(state().currentSpaceId)
        }
    }

    /**
     * 进入「唯一空间」的根目录。只从虚拟根目录出发，别的导航态一律不动。
     *
     * 空间 id 缺失时用 [SINGLE_SPACE_ID]：它不是网盘 id，只表示「这个 Provider 没有空间概念」，
     * 列表与顶栏都不读它做空间区分（顶栏会退回网盘名）。
     */
    private fun enterTheOnlySpaceIfStillAtHub(spaceId: String?) {
        var moved = false
        update { current ->
            if (current.nav !is NavState.HubRoot) {
                current
            } else {
                moved = true
                val next = NavState.SpaceRoot(spaceId ?: SINGLE_SPACE_ID)
                current.copy(nav = next, trail = trailFor(next, current.trail), navError = null)
            }
        }
        // 已经不在虚拟根目录时什么也不做：不然重复点同一条空间条目会白刷一次列表。
        if (moved) {
            reload()
        }
    }

    private fun spaceEntriesOf(listed: List<SpaceView>): List<SpaceEntry> =
        listed.map { SpaceEntry(it.id, it.name, it.isDefault) }

    /** 首次登录时的默认空间：Provider 标记的默认空间优先，否则取第一个。 */
    private fun defaultSpaceIdOf(entries: List<SpaceEntry>): String? =
        entries.firstOrNull { it.isDefault }?.id ?: entries.firstOrNull()?.id

    /**
     * 重新读一次空间列表（虚拟根目录的刷新）。
     *
     * 只有会话在才发请求；失败提示走 [AppUiState.navError]，因为这一步失败的是
     * 「虚拟根目录没能列出空间」，不是某个目录没能加载。
     */
    private fun refreshSpaces() {
        val handle = synchronized(lock) { session }
        if (handle == null) {
            // 没有会话就没有空间可列；与列目录同一种提示，界面才知道该怎么办。
            update { it.copy(listLoading = false, refreshing = false, listError = sessionMissingMessage()) }
            return
        }
        // 同步置位：PullToRefreshBox 的指示器下一帧就要看到 true，不能等后台任务。
        // 失败由 navError 提示（BrowseScreen 在列表上方渲染的提示条），所以这里只清旧错。
        update { it.copy(refreshing = true, navError = null) }
        submit {
            val listed = when (val result = gateway.spaces(handle)) {
                is UseCaseResult.Success -> result.value
                is UseCaseResult.Failure -> {
                    update {
                        it.copy(
                            refreshing = false,
                            navError = messageFor(result.error.kind, result.error.detail),
                        )
                    }
                    return@submit
                }
            }
            val entries = spaceEntriesOf(listed)
            update { current ->
                current.copy(
                    spaces = entries,
                    currentSpaceId = current.currentSpaceId ?: defaultSpaceIdOf(entries),
                    navError = null,
                    refreshing = false,
                )
            }
        }
    }

    /**
     * 推进到该空间根目录。
     *
     * 两种情况都会走到这里：本来就在这个空间（不必再切一次 sandbox），
     * 或者 selectSpace 刚刚成功。导航态、层级栈、列表三者一起改，不留中间态。
     */
    private fun moveToSpaceRoot(spaceId: String) {
        update {
            val next = NavState.SpaceRoot(spaceId)
            it.copy(
                currentSpaceId = spaceId,
                nav = next,
                trail = trailFor(next, it.trail),
                navError = null,
            )
        }
        reload()
    }

    /**
     * 切换 Provider 侧的 sandbox，成功后把导航态推进到该空间根目录。
     *
     * 失败写 [AppUiState.navError] 而不是 listError：没走成的是「进入这个空间」这一步，
     * 不是「某个目录没能加载」。两种提示在界面上是两种形态，不能混用。
     */
    private fun performSelectSpace(handle: SessionHandle, spaceId: String) {
        when (val result = gateway.selectSpace(handle, spaceId)) {
            is UseCaseResult.Success -> moveToSpaceRoot(spaceId)
            is UseCaseResult.Failure -> update {
                it.copy(navError = messageFor(result.error.kind, result.error.detail))
            }
        }
    }

    /** 空间 id 是否来自 Provider 列出的空间：不认识的 id 不进入，避免伪造远程位置。 */
    private fun spaceIsKnown(spaceId: String): Boolean = state().spaces.any { it.id == spaceId }

    /** 当前会话已经切到这个空间了吗；只有「是」才省掉 selectSpace。 */
    private fun currentSpaceAlreadySelected(spaceId: String): Boolean = state().currentSpaceId == spaceId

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

    /**
     * 重新加载当前导航态对应的目录内容。
     *
     * 路径一律从导航态取（[providerPathOf]），不再从 trail 取：导航态是「我在哪」的唯一来源。
     * 虚拟根目录没有目录内容可列，调用方应走 [reloadCurrentLocation]。
     */
    private fun reload() {
        val path = providerPathOf(state().nav) ?: ROOT_PATH
        reloadPath(path)
    }

    /** 导航态变化后重新取数据：虚拟根目录只清列表，其余按新位置列目录。 */
    private fun reloadCurrentLocation() {
        if (state().nav is NavState.HubRoot) {
            clearListing()
            return
        }
        reload()
    }

    private fun reloadPath(path: String) {
        val handle = synchronized(lock) { session }
        if (handle == null) {
            update { it.copy(listLoading = false, refreshing = false, listError = sessionMissingMessage()) }
            return
        }
        update {
            it.copy(
                entries = emptyList(),
                nextCursor = null,
                hasMore = false,
                listLoading = true,
                listError = null,
                refreshing = false,
            )
        }
        submit { performLoad(handle, path, null) }
    }

    /**
     * 空间内刷新：同步置 refreshing、保留旧列表，后台重新取第一页。
     *
     * 不走 [reloadPath]：那是导航用的清空式加载（会清空 entries、显示骨架屏），
     * 刷新要的是「旧列表留在原地、只转指示器」。无会话时与列目录同一种提示。
     */
    private fun refreshCurrentDirectory() {
        val handle = synchronized(lock) { session }
        if (handle == null) {
            update { it.copy(refreshing = false, listLoading = false, listError = sessionMissingMessage()) }
            return
        }
        val path = providerPathOf(state().nav) ?: ROOT_PATH
        update { it.copy(refreshing = true, listError = null) }
        submit { performRefresh(handle, path) }
    }

    private fun performRefresh(handle: SessionHandle, path: String) {
        when (val result = gateway.listFiles(handle, path, cursor = null)) {
            // 成功：applyPage 负责替换 entries 并清 refreshing。
            is UseCaseResult.Success -> applyPage(result.value, appending = false)
            is UseCaseResult.Failure -> applyRefreshFailure(result.error)
        }
    }

    /**
     * 刷新失败：保留旧列表，错误走 Snackbar（[AppUiState.notice]，方案 A）。
     *
     * 不写 listError：保留旧列表时它会被 BrowseBody 的 entries 非空分支挡住，
     * 写进去只会变成看不见的假状态；空目录下也不该把「刷新失败」伪装成「目录是空的」。
     * 无论哪条路，refreshing 都必须清回 false。
     */
    private fun applyRefreshFailure(error: UseCaseError) {
        val text = messageFor(error.kind, error.detail)
        update {
            it.copy(refreshing = false, notice = UiNotice(text, true))
        }
    }

    /** 回到虚拟根目录时清掉上一个目录的残留：它属于别的位置，不该在这里被读到。 */
    private fun clearListing() = update {
        it.copy(
            entries = emptyList(),
            nextCursor = null,
            hasMore = false,
            loadingMore = false,
            listLoading = false,
            refreshing = false,
            listError = null,
        )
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
                refreshing = false,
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
                refreshing = false,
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
        const val UNKNOWN_SPACE: String = "这个空间已经不在账号里，返回后刷新再试"

        /**
         * 「Provider 没有空间概念」时使用的空间 id。
         *
         * 它不对应任何网盘 id，也不会发给 Provider：只让导航态能表达
         * 「这个网盘只有一个根目录」。顶栏与列表都不会把它当成真实空间名。
         */
        const val SINGLE_SPACE_ID: String = "self"
        const val SAVE_TARGET_UNAVAILABLE: String = "无法写入所选位置，请换一个目录重试"
        const val SAVE_COPY_FAILED: String = "保存到所选位置失败："
        const val NOT_SAVED: String = "登录成功，但这台设备没能保存登录状态，下次打开还要重新登录"
    }
}
