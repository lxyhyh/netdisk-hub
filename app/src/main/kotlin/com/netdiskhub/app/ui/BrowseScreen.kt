package com.netdiskhub.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** 浏览页对外的动作集合。改动只加不减，保证已有调用点不必重写。 */
interface BrowseActions {
    fun back()
    fun refresh()
    fun logout()
    fun selectSpace(spaceId: String)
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
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(
    state: AppUiState,
    actions: BrowseActions,
    modifier: Modifier = Modifier,
) {
    val entries = state.visibleEntries
    Column(modifier = modifier.fillMaxSize()) {
        if (state.searching) {
            Text(
                text = countLabel(state.entries.size, entries.size, searching = true),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        PullToRefreshBox(
            isRefreshing = state.listLoading && state.entries.isNotEmpty(),
            onRefresh = actions::refresh,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            BrowseBody(state = state, entries = entries, actions = actions)
        }
    }
}

@Composable
private fun BrowseBody(
    state: AppUiState,
    entries: List<RemoteEntry>,
    actions: BrowseActions,
) {
    when {
        state.listLoading && state.entries.isEmpty() -> BrowseLoading()
        entries.isNotEmpty() -> BrowseList(
            entries = entries,
            downloadingPath = state.downloadingPath,
            // 搜索只过滤已加载的条目，此时翻页会把未加载的条目混进来，因此不提供「加载更多」。
            hasMore = state.hasMore && !state.searching,
            loadingMore = state.loadingMore,
            onOpen = actions::open,
            onLoadMore = actions::loadMore,
        )
        state.listError != null -> BrowseError(message = state.listError, onRetry = actions::refresh)
        else -> BrowseEmpty(detail = emptyMessage(state.query))
    }
}
