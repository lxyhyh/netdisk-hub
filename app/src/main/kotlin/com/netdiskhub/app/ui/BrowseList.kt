package com.netdiskhub.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.netdiskhub.app.R
import com.netdiskhub.app.ui.icons.fileKindIcon

/**
 * 文件列表。
 *
 * 一行就是统一文件树里的一个条目：左侧类型图标（24dp，没有彩色底座），中间名称
 * （主信息），右侧大小或箭头（辅助信息），修改时间放在名称下面一行，取不到就整行省略。
 *
 * 虚拟根目录的空间条目（[SpaceEntry]）与远端目录 / 文件（[RemoteDirectoryEntry]）
 * 共用同一套行结构、行高与间距：外观都是文件夹或文件，权限差别由类型决定
 * （docs/design/UI_DIRECTION.md 3.3），不靠图标或名称推断。行间不画分隔线。
 */
@Composable
fun BrowseList(
    entries: List<HubEntry>,
    downloadingPath: String?,
    hasMore: Boolean,
    loadingMore: Boolean,
    onOpen: (HubEntry) -> Unit,
    onLoadMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    // 列表本来就分页：滑到接近底部自动取下一页，同时保留尾部那一行作为手动兜底。
    // 用 snapshotFlow 监听可见项，而不是在组合里读 layoutInfo（那会在滚动时重组整页）。
    // loadingMore 与 entries.size 作 key：取到一页后这条流会重建，避免连续重复请求。
    LaunchedEffect(listState, hasMore, loadingMore, entries.size) {
        if (!hasMore || loadingMore) {
            return@LaunchedEffect
        }
        val trigger = entries.lastIndex - 2
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .collect { last ->
                if (last >= trigger) {
                    onLoadMore()
                }
            }
    }
    LazyColumn(modifier = modifier.fillMaxWidth(), state = listState) {
        items(entries, key = { entryKey(it) }) { entry ->
            val busy = downloadingPath != null && downloadingPath == entryPathOf(entry)
            EntryRow(row = hubRowOf(entry, busy), busy = busy, onClick = { onOpen(entry) })
        }
        if (hasMore) {
            item(key = "load-more") {
                LoadMoreRow(loading = loadingMore, onClick = onLoadMore)
            }
        }
    }
}

@Composable
private fun EntryRow(row: HubRow, busy: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(
            painter = painterResource(fileKindIcon(kindOf(row.label, row.isDirectory))),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = row.label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (row.meta.isNotEmpty()) {
                Text(
                    text = row.meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        when {
            busy -> CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            row.isDirectory -> Icon(
                painter = painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            row.size.isNotEmpty() -> Text(
                text = row.size,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                // 固定宽度让同一列的大小右对齐，长文件名不会把它挤得忽宽忽窄。
                modifier = Modifier.width(64.dp),
            )
        }
    }
}

@Composable
private fun LoadMoreRow(loading: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (loading) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Text(
                    text = loadMoreLabel(true),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            TextButton(onClick = onClick) { Text(loadMoreLabel(false)) }
        }
    }
}
