package com.netdiskhub.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 浏览页对外的动作集合。改动只加不减，保证已有调用点不必重写。
 *
 * 导航入口只有三个：进入空间（虚拟根目录点空间条目）、回到虚拟根目录、返回上一级。
 * [selectSpace] 保留在接口里，但界面不再直接调用它——空间不是可切换的菜单项，
 * 进入某个空间根目录时才顺带把当前空间切过去（T-208 范围 4、5）。
 */
interface BrowseActions {
    fun back()
    fun refresh()
    fun logout()
    fun selectSpace(spaceId: String)

    /**
     * 虚拟根目录里点一个空间条目：进入该空间的根目录。
     *
     * 抽象方法，不给默认实现：默认转发成 selectSpace 会绕过 [AppController.enterSpace]
     * 的空间校验，并且漏接时会静默退化成错误语义。编译器强制每个实现者显式接线。
     */
    fun enterSpace(spaceId: String)

    /**
     * 回到虚拟根目录：空间根目录的返回箭头与位置菜单的「我的文件」都走这里。
     *
     * 抽象方法，不给默认实现：默认转发成 back() 在空间内目录只会回到上一级，
     * 到不了虚拟根（T-208 验收第 5 条要求位置菜单至少能回根目录）。
     */
    fun goHubRoot()

    fun queryChange(query: String)
    fun clearQuery()
    fun jumpTo(index: Int)
    fun sort(option: SortOption)
    fun open(entry: RemoteEntry)
    fun loadMore()
}

/**
 * 文件浏览页的正文。
 *
 * 顶栏在 NetdiskHubApp 的 Scaffold 里（必须唯一），这里只负责列表与三种非数据态。
 * 搜索、排序、刷新、退出都不在正文里占地：搜索在顶栏原位，排序与刷新、退出在溢出菜单。
 * 唯一的例外是搜索时的匹配数 —— 它是对「刚才那次输入」的即时反馈，
 * 放在列表上方一行比塞进顶栏更好读，也不构成常驻表头。
 *
 * 列表内容一律取 [AppUiState.navEntries]：界面不自己判层级、不自己拼条目类型。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(
    state: AppUiState,
    actions: BrowseActions,
    modifier: Modifier = Modifier,
) {
    val entries = state.navEntries
    // 虚拟根目录没有搜索入口（跨空间搜索尚不存在），因此这里也不显示匹配数。
    val searching = state.searching && state.nav !is NavState.HubRoot
    Column(modifier = modifier.fillMaxSize()) {
        // 刷新进行中：顶栏下方一条 2dp 不确定进度条（Material3 标准控件）。
        // 为什么需要它：Material3 下拉指示器在拖拽未达阈值时会缩回、虚拟根刷新又是瞬时的，
        // 用户看不到任何反馈；这条进度条只要 refreshing 为 true 就可见，
        // 下拉触发与溢出菜单「刷新」走同一条 actions.refresh 路径，两者都会亮起。
        // 不插人为延时、不伪造「已刷新」提示。
        if (state.refreshing) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
            )
        }
        // 导航失败（例如进入空间根目录时列目录失败）单独提示：它与 listError 分开，
        // 且是页面内的提示条，不遮挡顶栏——用户仍看得见自己在哪一层，也能直接返回。
        val navError = state.navError
        if (navError != null) {
            BrowseNavError(
                message = navError,
                onRetry = actions::refresh,
                onBack = actions::back,
            )
        }
        if (searching) {
            Text(
                text = countLabel(state.entries.size, entries.size, searching = true),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = actions::refresh,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            BrowseBody(state = state, entries = entries, searching = searching, actions = actions)
        }
    }
}

/** 空 / 错 / 加载 / 列表四选一；三者都留在当前目录语境里，不盖住顶栏。 */
@Composable
private fun BrowseBody(
    state: AppUiState,
    entries: List<HubEntry>,
    searching: Boolean,
    actions: BrowseActions,
) {
    when {
        state.listLoading && entries.isEmpty() -> BrowseLoading()
        entries.isNotEmpty() -> BrowseList(
            entries = entries,
            downloadingPath = state.downloadingPath,
            // 搜索只过滤已加载的条目，此时翻页会把未加载的条目混进来，因此不提供「加载更多」；
            // 虚拟根目录列的是空间，没有分页。
            hasMore = state.hasMore && !searching && state.nav !is NavState.HubRoot,
            loadingMore = state.loadingMore,
            onOpen = { entry -> openEntry(actions, entry) },
            onLoadMore = actions::loadMore,
        )
        state.listError != null -> BrowseError(message = state.listError, onRetry = actions::refresh)
        else -> BrowseEmpty(
            title = emptyTitle(state.nav, state.query),
            detail = emptyDetail(state.nav),
        )
    }
}

/**
 * 点一个条目要交给哪个动作。
 *
 * 空间条目只出现在虚拟根目录，唯一操作是「进入该空间」；远端条目交给
 * [BrowseActions.open]，由外层区分目录与文件（文件走下载）。权限由类型决定，
 * 界面不靠名称或图标推断（docs/design/UI_DIRECTION.md 3.3）。
 */
private fun openEntry(actions: BrowseActions, entry: HubEntry) {
    when (val intent = entryIntentOf(entry)) {
        is EntryIntent.EnterSpace -> actions.enterSpace(intent.spaceId)
        is EntryIntent.OpenRemote -> actions.open(intent.entry)
    }
}
