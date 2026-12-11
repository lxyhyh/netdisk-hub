package com.netdiskhub.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.netdiskhub.app.R

/**
 * 预览用的初始交互态。
 *
 * 生产调用点永远用 [NONE]；只有 debug 变体里的预览 Activity 会指定它，
 * 目的是让截图测试能拍到搜索态、位置菜单、溢出菜单与退出确认这些「点开才有」的画面。
 */
enum class TopBarPreview {
    NONE,
    SEARCH,
    LOCATION_MENU,
    OVERFLOW_MENU,
    LOGOUT_CONFIRM,
}

/**
 * 唯一的顶栏。
 *
 * 三件事都收在这一条里，不再往下堆控件：
 * 1. 位置 —— 主行是当前目录（根目录下是空间名），副行是「网盘 / 上级目录」；点标题弹出位置菜单。
 * 2. 搜索 —— 点放大镜后同一条顶栏变成输入态，退出即恢复，不另建第二条栏。
 * 3. 辅助操作 —— 排序、刷新、退出全部收进溢出菜单，不与位置信息抢注意力。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseTopBar(
    state: AppUiState,
    actions: BrowseActions,
    preview: TopBarPreview = TopBarPreview.NONE,
) {
    var searchActive by rememberSaveable { mutableStateOf(preview == TopBarPreview.SEARCH) }
    var locationOpen by remember { mutableStateOf(preview == TopBarPreview.LOCATION_MENU) }
    var overflowOpen by remember { mutableStateOf(preview == TopBarPreview.OVERFLOW_MENU) }
    var confirmLogout by remember { mutableStateOf(preview == TopBarPreview.LOGOUT_CONFIRM) }

    TopAppBar(
        title = {
            if (searchActive) {
                SearchInput(state = state, actions = actions)
            } else {
                LocationTitle(
                    state = state,
                    expanded = locationOpen,
                    onExpandedChange = { locationOpen = it },
                    actions = actions,
                )
            }
        },
        navigationIcon = {
            if (searchActive) {
                IconButton(onClick = {
                    actions.clearQuery()
                    searchActive = false
                }) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = closeSearchLabel())
                }
            } else if (state.canGoUp) {
                IconButton(onClick = actions::back) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "返回上一级")
                }
            }
        },
        actions = {
            if (searchActive) {
                if (state.searching) {
                    IconButton(onClick = actions::clearQuery) {
                        Icon(painterResource(R.drawable.ic_close), contentDescription = "清除搜索")
                    }
                }
            } else {
                IconButton(onClick = { searchActive = true }) {
                    Icon(painterResource(R.drawable.ic_search), contentDescription = searchActionLabel())
                }
                OverflowActions(
                    state = state,
                    expanded = overflowOpen,
                    onExpandedChange = { overflowOpen = it },
                    actions = actions,
                    onRequestLogout = { confirmLogout = true },
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
    )

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text(confirmLogoutTitle()) },
            text = { Text(confirmLogoutMessage()) },
            confirmButton = {
                TextButton(onClick = {
                    confirmLogout = false
                    actions.logout()
                }) { Text("退出") }
            },
            dismissButton = {
                TextButton(onClick = { confirmLogout = false }) { Text("取消") }
            },
        )
    }
}

/** 位置标题：两行文字，点开是「空间 + 上级路径」的位置菜单。 */
@Composable
private fun LocationTitle(
    state: AppUiState,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    actions: BrowseActions,
) {
    val spaceName = currentSpaceName(state.spaces, state.currentSpaceId)
    Box {
        Column(
            modifier = Modifier
                .clickable { onExpandedChange(true) }
                .padding(vertical = 4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = browserTitle(state.providerName, spaceName, state.trail),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(
                    painter = painterResource(R.drawable.ic_expand_more),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
            val location = browserLocation(state.providerName, spaceName, state.trail)
            if (location.isNotEmpty()) {
                Text(
                    text = location,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        LocationMenu(
            state = state,
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) },
            actions = actions,
        )
    }
}

/** 位置菜单：上面是可切换的空间，下面是可跳回的上级目录。 */
@Composable
private fun LocationMenu(
    state: AppUiState,
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    actions: BrowseActions,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismissRequest) {
        if (state.spaces.size > 1) {
            MenuSectionLabel("空间")
            state.spaces.forEach { space ->
                DropdownMenuItem(
                    text = { Text(spaceMenuLabel(space)) },
                    trailingIcon = {
                        if (space.id == state.currentSpaceId) {
                            Icon(painterResource(R.drawable.ic_check), contentDescription = null)
                        }
                    },
                    onClick = {
                        onDismissRequest()
                        actions.selectSpace(space.id)
                    },
                )
            }
            if (state.trail.size > 1) {
                HorizontalDivider()
            }
        }
        if (state.trail.size > 1) {
            MenuSectionLabel("位置")
            state.trail.forEachIndexed { index, path ->
                val last = index == state.trail.lastIndex
                DropdownMenuItem(
                    text = {
                        Text(
                            text = breadcrumbLabel(path, isRoot = index == 0),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    enabled = !last,
                    trailingIcon = {
                        if (last) {
                            Icon(painterResource(R.drawable.ic_check), contentDescription = null)
                        }
                    },
                    onClick = {
                        onDismissRequest()
                        actions.jumpTo(index)
                    },
                )
            }
        }
    }
}

@Composable
private fun MenuSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

/** 搜索输入态：顶栏原位替换标题，不新建第二条栏。 */
@Composable
private fun SearchInput(state: AppUiState, actions: BrowseActions) {
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    // 等一帧再抢焦点：同一次组合里 modifier 还没挂上，直接 requestFocus 会抛
    // 「FocusRequester is not initialized」。
    LaunchedEffect(Unit) {
        withFrameNanos { }
        focus.requestFocus()
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_search),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        BasicTextField(
            value = state.query,
            onValueChange = actions::queryChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
            modifier = Modifier
                .weight(1f)
                .focusRequester(focus),
            decorationBox = { inner ->
                Box {
                    if (state.query.isEmpty()) {
                        Text(
                            text = searchHint(),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                }
            },
        )
    }
}

/** 溢出菜单：排序 / 刷新 / 退出。排序是辅助操作，不占列表上方空间。 */
@Composable
private fun OverflowActions(
    state: AppUiState,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    actions: BrowseActions,
    onRequestLogout: () -> Unit,
) {
    Box {
        IconButton(onClick = { onExpandedChange(true) }) {
            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = moreActionsLabel())
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { onExpandedChange(false) }) {
            SortOption.values().forEach { option ->
                val selected = option == state.sortOption
                DropdownMenuItem(
                    text = { Text(sortMenuItemLabel(option, selected, state.sortAscending)) },
                    trailingIcon = {
                        if (selected) {
                            Icon(painterResource(R.drawable.ic_check), contentDescription = null)
                        }
                    },
                    onClick = {
                        onExpandedChange(false)
                        actions.sort(option)
                    },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(refreshActionLabel(state.listLoading)) },
                leadingIcon = {
                    if (state.listLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(painterResource(R.drawable.ic_refresh), contentDescription = null)
                    }
                },
                enabled = !state.listLoading,
                onClick = {
                    onExpandedChange(false)
                    actions.refresh()
                },
            )
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(logoutMenuItem()) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_exit), contentDescription = null) },
                onClick = {
                    onExpandedChange(false)
                    onRequestLogout()
                },
            )
        }
    }
}