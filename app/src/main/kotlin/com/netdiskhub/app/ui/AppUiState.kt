package com.netdiskhub.app.ui

/**
 * 界面上的一个空间选项。id 只在本会话内有效。
 *
 * 它同时是统一文件树里的一个条目（[HubEntry]）：虚拟根目录把空间当文件夹条目列出，
 * 但类型上与真实远端目录（[RemoteDirectoryEntry]）严格分开，可用操作也只有「进入」。
 */
data class SpaceEntry(
    val id: String,
    val name: String,
    val isDefault: Boolean,
) : HubEntry

/** 一次性的用户提示。kind 决定界面用普通还是错误样式呈现。 */
data class UiNotice(
    val text: String,
    val isError: Boolean,
)

/**
 * 整个应用界面状态。
 *
 * 只放界面真正需要读的字段：没有 token、没有 Session、没有密码以外的凭据。
 * [password] 只用于输入框回显，登录尝试一结束就清空。
 */
data class AppUiState(
    val account: String = "",
    val password: String = "",
    val accountError: String? = null,
    val passwordError: String? = null,
    val loginInProgress: Boolean = false,
    val loginError: String? = null,
    val loggedIn: Boolean = false,
    val providerName: String = "",
    val trail: List<String> = rootTrail(),
    val entries: List<RemoteEntry> = emptyList(),
    val listLoading: Boolean = false,
    /**
     * 刷新当前位置正在进行（下拉刷新 / 刷新按钮）。
     *
     * 与 [listLoading] 分开：刷新期间保留旧列表、不显示骨架屏，
     * 界面据此显示标准的刷新指示器；所有请求出口都必须把它清回 false。
     */
    val refreshing: Boolean = false,
    val listError: String? = null,
    val nextCursor: String? = null,
    val hasMore: Boolean = false,
    val loadingMore: Boolean = false,
    val downloadingPath: String? = null,
    val notice: UiNotice? = null,
    /** 服务端要求人机验证，界面应弹出官方同款验证码组件。 */
    val verificationVisible: Boolean = false,
    /** 验证结果已提交、正在等待登录返回。 */
    val verificationSubmitting: Boolean = false,
    /** 验证过程中的失败提示；与 loginError 分开，避免两处文案互相覆盖。 */
    val verificationError: String? = null,
    /** 账号下可切换的空间；单空间 Provider 为空列表，界面就不显示切换入口。 */
    val spaces: List<SpaceEntry> = emptyList(),
    /** 当前浏览的空间 id；只有会话内序号，不是网盘真实 id。 */
    val currentSpaceId: String? = null,
    /** 搜索框里的文本；只过滤当前已加载的条目，不触发网络请求。虚拟根目录下无搜索入口。 */
    val query: String = "",
    /** 排序维度；目录块永远排在文件块之前。 */
    val sortOption: SortOption = SortOption.NAME,
    /** 是否升序。 */
    val sortAscending: Boolean = true,
    /** 正在用保存的会话恢复登录：界面显示独立加载态，不闪登录页。 */
    val restoringSession: Boolean = false,
    /** 恢复失败的提示；与 loginError 分开，因为恢复失败仍要留在登录页可手动登录。 */
    val restoreError: String? = null,
    /**
     * 当前导航态：虚拟根目录 / 空间根目录 / 空间内目录。
     *
     * 唯一的「我在哪」；[trail] 与 [currentSpaceId] 在重构完成后由它派生。
     * 界面据此决定列表内容、返回目标与搜索入口，不自己再判层级。
     */
    val nav: NavState = NavState.HubRoot,
    /** 导航失败（例如进入空间根目录时列目录失败）的提示；与 [listError] 分开，避免互相覆盖。 */
    val navError: String? = null,
) {
    /** 过滤 + 排序后真正展示的条目。原始 entries 保持不变，清空搜索后立刻恢复。 */
    val visibleEntries: List<RemoteEntry>
        get() = sortEntries(filterEntries(entries, query), sortOption, sortAscending)

    /** 是否处于搜索状态；空态文案要据此区分。 */
    val searching: Boolean get() = query.isNotBlank()
    /** 当前目录：层级栈的最后一个元素，永远不是空串。 */
    val currentPath: String get() = currentPathOf(trail)

    /** 是否还能返回上级。 */
    val canGoUp: Boolean get() = trail.size > 1

    /**
     * 当前导航态下要展示的条目。
     *
     * - 虚拟根目录：全部空间，按 Provider 返回的顺序原样列出，不排序、不过滤
     *   （根目录没有搜索入口，见 [canSearch]）。
     * - 空间根目录 / 空间内目录：当前目录里过滤 + 排序后的远端条目，补上所属空间。
     *
     * 界面只渲染这个列表，不自己判层级，也不自己拼条目类型。
     */
    val navEntries: List<HubEntry>
        get() = when (val current = nav) {
            NavState.HubRoot -> spaces
            is NavState.SpaceRoot -> remoteEntriesOf(current.spaceId)
            is NavState.RemoteDirectory -> remoteEntriesOf(current.spaceId)
        }

    private fun remoteEntriesOf(spaceId: String): List<HubEntry> =
        visibleEntries.map { it.asRemoteDirectoryEntry(spaceId) }
}
