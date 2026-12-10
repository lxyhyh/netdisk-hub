package com.netdiskhub.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.netdiskhub.app.R
import com.netdiskhub.app.ui.icons.fileKindIcon

/**
 * 浏览页对外暴露的用户意图。界面只回调意图，不直接持有 ViewModel，
 * 这样同一套布局既能被 App 使用，也能被 debug 预览 Activity 用固定状态渲染。
 */
interface BrowseActions {
    fun back()
    fun refresh()
    fun logout()
    fun selectSpace(spaceId: String)
    fun queryChange(value: String)
    fun clearQuery()
    fun jumpTo(index: Int)
    fun sort(option: SortOption)
    fun open(entry: RemoteEntry)
    fun loadMore()
}

/** 顶栏：标题是空间名，切换入口是独立的图标按钮，两者不再挤在同一串文字里。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseTopBar(state: AppUiState, actions: BrowseActions) {
    val spaceName = currentSpaceName(state)
    TopAppBar(
        title = {
            Column {
                Text(
                    text = topBarTitle(state.providerName, spaceName),
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = topBarSubtitle(state.providerName, spaceName)
                if (subtitle.isNotEmpty()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        navigationIcon = {
            if (state.canGoUp) {
                IconButton(onClick = actions::back) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "返回上一级")
                }
            }
        },
        actions = {
            if (state.spaces.size > 1) {
                SpaceMenu(state = state, actions = actions)
            }
            IconButton(onClick = actions::refresh, enabled = !state.listLoading) {
                if (state.listLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(painterResource(R.drawable.ic_refresh), contentDescription = refreshActionLabel(false))
                }
            }
            IconButton(onClick = actions::logout) {
                Icon(painterResource(R.drawable.ic_exit), contentDescription = "退出登录")
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    )
}

/** 空间切换入口：标题旁边独立的图标按钮，点开是菜单。 */
@Composable
private fun SpaceMenu(state: AppUiState, actions: BrowseActions) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }, enabled = !state.listLoading) {
            Icon(painterResource(R.drawable.ic_swap), contentDescription = "切换空间")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            state.spaces.forEach { space ->
                DropdownMenuItem(
                    text = { Text(spaceMenuLabel(space)) },
                    onClick = {
                        expanded = false
                        actions.selectSpace(space.id)
                    },
                )
            }
        }
    }
}

/** 当前空间名：只有一个空间时没有切换意义，返回 null 让标题退回网盘名。 */
private fun currentSpaceName(state: AppUiState): String? {
    if (state.spaces.size < 2) return null
    val current = state.spaces.firstOrNull { it.id == state.currentSpaceId }
    return (current ?: state.spaces.first()).name
}

/** 浏览页主体：搜索 + 排序 + 列表，全部由 AppUiState 驱动。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(
    state: AppUiState,
    actions: BrowseActions,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize()) {
        SearchField(state = state, actions = actions)
        if (shouldShowTrail(state.canGoUp)) {
            PathTrail(state = state, actions = actions)
        }
        ListHeader(state = state, actions = actions)
        PullToRefreshBox(
            isRefreshing = state.listLoading && state.entries.isNotEmpty(),
            onRefresh = actions::refresh,
            // weight 而不是 fillMaxSize：外面是 Column，占满会把顶栏一起挤出屏幕。
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            BrowseBody(state = state, actions = actions)
        }
    }
}

/** 搜索：用 Material3 搜索条，输入即本地过滤，不触发任何网络请求。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchField(state: AppUiState, actions: BrowseActions) {
    // 这里刻意保持折叠态：搜索只过滤当前目录，展开成全屏搜索视图反而会把结果挡在下面。
    // InputField 在获得焦点时会请求展开，这里忽略该请求，焦点与输入不受影响。
    SearchBar(
        inputField = {
            SearchBarDefaults.InputField(
                query = state.query,
                onQueryChange = actions::queryChange,
                onSearch = { },
                expanded = false,
                onExpandedChange = { },
                placeholder = { Text("在当前目录里搜索") },
                leadingIcon = {
                    Icon(painterResource(R.drawable.ic_search), contentDescription = null)
                },
                trailingIcon = {
                    if (state.searching) {
                        IconButton(onClick = actions::clearQuery) {
                            Icon(painterResource(R.drawable.ic_close), contentDescription = "清除搜索")
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        expanded = false,
        onExpandedChange = { },
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) { }
}

/** 路径条：只在能返回上级时出现，根目录不重复显示位置。 */
@Composable
private fun PathTrail(state: AppUiState, actions: BrowseActions) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        state.trail.forEachIndexed { index, path ->
            val last = index == state.trail.lastIndex
            if (index > 0) {
                Text(
                    text = "/",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = breadcrumbLabel(path, isRoot = index == 0),
                style = MaterialTheme.typography.labelLarge,
                color = if (last) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.primary
                },
                modifier = Modifier
                    .clip(MaterialTheme.shapes.small)
                    .clickable(enabled = !last) { actions.jumpTo(index) }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
    }
}

/** 计数与排序：排序用单选分段按钮，避免三个独立按钮互相抢注意力。 */
@Composable
private fun ListHeader(state: AppUiState, actions: BrowseActions) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = countLabel(state.entries.size, state.visibleEntries.size, state.searching),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        SortSelector(state = state, actions = actions)
    }
}

@Composable
private fun SortSelector(state: AppUiState, actions: BrowseActions) {
    val options = SortOption.values()
    SingleChoiceSegmentedButtonRow {
        options.forEachIndexed { index, option ->
            val selected = option == state.sortOption
            SegmentedButton(
                selected = selected,
                onClick = { actions.sort(option) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                // 只放文字：三个中文标签本身很短，再加选中勾图标会挤到换行；
                // Material 3 的分段按钮允许只用标签，选中态由容器色表达。
                icon = { },
                label = {
                    Text(
                        text = sortButtonLabel(option, selected, state.sortAscending),
                        maxLines = 1,
                    )
                },
            )
        }
    }
}

/** 列表主体：加载骨架 / 列表 / 错误 / 空目录四态，全部走 Material3 反馈组件。 */
@Composable
private fun BrowseBody(state: AppUiState, actions: BrowseActions) {
    val entries = state.visibleEntries
    // 先取到局部变量再判空：不依赖智性转换，读起来也不必猜作用域。
    val error = state.listError
    when {
        state.listLoading && state.entries.isEmpty() -> LoadingState()
        entries.isNotEmpty() -> EntryList(state = state, actions = actions)
        error != null -> ErrorState(message = error, onRetry = actions::refresh)
        else -> EmptyState(query = state.query)
    }
}

@Composable
private fun EntryList(state: AppUiState, actions: BrowseActions) {
    LazyColumn(Modifier.fillMaxSize()) {
        items(state.visibleEntries) { entry ->
            EntryRow(
                entry = entry,
                busy = state.downloadingPath == entry.path,
                onClick = { actions.open(entry) },
            )
            HorizontalDivider(
                modifier = Modifier.padding(start = 72.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
            )
        }
        if (state.hasMore) {
            item {
                LoadMoreRow(loading = state.loadingMore, onLoadMore = actions::loadMore)
            }
        }
    }
}

/** 单个条目：leading 是类型图标，headline 是名字，supporting 是大小与时间。 */
@Composable
private fun EntryRow(entry: RemoteEntry, busy: Boolean, onClick: () -> Unit) {
    val kind = kindOf(entry.name, entry.isDirectory)
    ListItem(
        headlineContent = {
            Text(
                text = entry.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        supportingContent = {
            val subtitle = subtitleOf(entry, busy)
            if (subtitle.isNotEmpty()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        leadingContent = {
            FileIcon(kind = kind)
        },
        trailingContent = {
            if (busy) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            } else if (entry.isDirectory) {
                Icon(
                    painterResource(R.drawable.ic_chevron_right),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(enabled = !busy, onClick = onClick),
    )
}

/** 类型图标底座：统一 40dp 圆角方块，不同文件类型只换图形。 */
@Composable
private fun FileIcon(kind: FileKind) {
    val tint = if (kind == FileKind.FOLDER) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        modifier = Modifier.size(40.dp),
        shape = MaterialTheme.shapes.medium,
        color = if (kind == FileKind.FOLDER) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(fileKindIcon(kind)),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/** 加载更多：列表尾部的一个行内按钮，不遮挡内容。 */
@Composable
private fun LoadMoreRow(loading: Boolean, onLoadMore: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
            Text("正在加载更多", style = MaterialTheme.typography.labelMedium)
        } else {
            TextButton(onClick = onLoadMore) { Text("加载更多") }
        }
    }
}

@Composable
private fun LoadingState() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        repeat(6) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    modifier = Modifier.size(40.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                ) { }
                Spacer(Modifier.width(16.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        modifier = Modifier
                            .width(180.dp)
                            .height(12.dp),
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) { }
                    Surface(
                        modifier = Modifier
                            .width(96.dp)
                            .height(10.dp),
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) { }
                }
            }
        }
    }
}

@Composable
private fun EmptyState(query: String) {
    StateMessage(
        icon = R.drawable.ic_inbox,
        title = emptyMessage(query),
        detail = if (query.isNotBlank()) {
            "搜索只过滤当前目录，不会去其它目录里找。"
        } else {
            "可以下拉或点右上角刷新重新读取。"
        },
    )
}

@Composable
private fun ErrorState(message: String, onRetry: () -> Unit) {
    StateMessage(
        icon = R.drawable.ic_warning,
        title = message,
        detail = "检查网络后可以重试。",
        action = { TextButton(onClick = onRetry) { Text("重试") } },
        tint = MaterialTheme.colorScheme.error,
    )
}

@Composable
private fun StateMessage(
    @DrawableRes icon: Int,
    title: String,
    detail: String,
    action: (@Composable () -> Unit)? = null,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(40.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = detail,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        action?.let {
            Spacer(Modifier.height(8.dp))
            it()
        }
    }
}