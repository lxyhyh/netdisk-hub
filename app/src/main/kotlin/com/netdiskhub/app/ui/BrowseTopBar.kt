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
 * 唯一的顶栏，也是唯一的位置表达。
 *
 * 三件事都收在这一条里，不再往下堆控件：
 * 1. 位置 —— 主行是当前目录（虚拟根目录下是「我的文件」），副行是它的祖先路径。
 *    点标题弹出位置菜单，里面只有「我的文件」+ 各级祖先，没有空间小节。
 * 2. 搜索 —— 点放大镜后同一条顶栏变成输入态，退出即恢复，不另建第二条栏。
 *    虚拟根目录没有搜索入口：当前没有任何 Provider 支持跨空间搜索。
 * 3. 辅助操作 —— 排序、刷新、退出全部收进溢出菜单，不与位置信息抢注意力。
 *
 * 空间不再有下拉或切换器：它是虚拟根目录下的文件夹条目（docs/design/UI_DIRECTION.md 3.1）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseTopBar(
    state: AppUiState,
    actions: BrowseActions,
    preview: TopBarPreview = TopBarPreview.NONE,
) {
    // 虚拟根目录没有搜索入口，因此搜索态在这里恒为关：从空间内退出搜索再回根目录时，
    // 残留的 searchActive 不会把根目录顶栏变成输入框。
    val searchAvailable = canSearch(state.nav)
    var searchActive by rememberSaveable { mutableStateOf(preview == TopBarPreview.SEARCH && searchAvailable) }
    val searching = searchActive && searchAvailable
    // 从空间内带着搜索态回到虚拟根目录时，把搜索态一并收起来：根目录没有搜索入口，
    // 下次进入空间从干净的浏览态开始，不会突然弹出输入框。
    LaunchedEffect(searchAvailable) {
        if (!searchAvailable) {
            searchActive = false
            // 搜索词也要清掉：根目录不显示匹配数，留着只会让进入空间后看到一个空列表。
            if (state.query.isNotEmpty()) {
                actions.clearQuery()
            }
        }
    }
    var locationOpen by remember { mutableStateOf(preview == TopBarPreview.LOCATION_MENU) }
    var overflowOpen by remember { mutableStateOf(preview == TopBarPreview.OVERFLOW_MENU) }
    var confirmLogout by remember { mutableStateOf(preview == TopBarPreview.LOGOUT_CONFIRM) }

    TopAppBar(
        title = {
            if (searching) {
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
            if (searching) {
                IconButton(onClick = {
                    actions.clearQuery()
                    searchActive = false
                }) {
                    Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = closeSearchLabel())
                }
            } else {
                BackAction(state = state, actions = actions)
            }
        },
        actions = {
            if (searching) {
                if (state.searching) {
                    IconButton(onClick = actions::clearQuery) {
                        Icon(painterResource(R.drawable.ic_close), contentDescription = "清除搜索")
                    }
                }
            } else {
                if (searchAvailable) {
                    IconButton(onClick = { searchActive = true }) {
                        Icon(painterResource(R.drawable.ic_search), contentDescription = searchActionLabel())
                    }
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

/**
 * 返回箭头。
 *
 * 去向由 [backTarget] 决定，界面不自己判层级：
 * - 空间内目录 → 上一级目录（[BrowseActions.back]）；
 * - 空间根目录 → 虚拟根目录（[BrowseActions.goHubRoot]）；
 * - 虚拟根目录 → 无处可返，不画箭头（退出应用交给系统返回键）。
 */
@Composable
private fun BackAction(state: AppUiState, actions: BrowseActions) {
    when (val target = backTarget(state.nav)) {
        BackTarget.ExitApp -> Unit
        is BackTarget.Navigate -> IconButton(
            onClick = {
                if (target.navState is NavState.HubRoot) {
                    actions.goHubRoot()
                } else {
                    actions.back()
                }
            },
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_arrow_back),
                contentDescription = backActionLabel(state.nav),
            )
        }
    }
}

/** 位置标题：两行文字，点开是只含祖先层级的位置菜单。 */
@Composable
private fun LocationTitle(
    state: AppUiState,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    actions: BrowseActions,
) {
    val location = locationText(state)
    val items = locationMenuItems(state)
    // 虚拟根目录没有更上层：不弹菜单，也不画尾部小三角，避免暗示「还能往上」。
    val expandable = items.isNotEmpty()
    Box {
        Column(
            modifier = Modifier
                .clickable(enabled = expandable) { onExpandedChange(true) }
                .padding(vertical = 4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = location.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (expandable) {
                    Icon(
                        painter = painterResource(R.drawable.ic_expand_more),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            if (location.subtitle.isNotEmpty()) {
                Text(
                    text = location.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        LocationMenu(
            items = items,
            expanded = expanded && expandable,
            onDismissRequest = { onExpandedChange(false) },
            actions = actions,
        )
    }
}

/**
 * 位置菜单：只做分层跳转。
 *
 * 内容由 [locationMenuItems] 给出（「我的文件」+ 各级祖先，当前目录不列），
 * 空间不再是这里的菜单项——它是虚拟根目录下的文件夹条目。
 */
@Composable
private fun LocationMenu(
    items: List<LocationMenuItem>,
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    actions: BrowseActions,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismissRequest) {
        if (items.isNotEmpty()) {
            MenuSectionLabel("位置")
        }
        items.forEach { item ->
            DropdownMenuItem(
                text = {
                    Text(text = item.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                onClick = {
                    onDismissRequest()
                    when (val target = item.target) {
                        LocationTarget.HubRoot -> actions.goHubRoot()
                        is LocationTarget.Ancestor -> actions.jumpTo(target.index)
                    }
                },
            )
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
