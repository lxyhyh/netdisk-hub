package com.netdiskhub.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.netdiskhub.app.ui.verification.VerificationPanel

/**
 * 应用根界面：未登录显示登录页，已登录显示文件浏览页。
 *
 * 这个文件里没有任何网络调用，也没有 Provider 协议细节 —— 所有事件都交给
 * [AppViewModel]，所有阻塞工作都在 controller 的后台 worker 上。
 *
 * 目录页按「导航栏 + 路径面包屑 + 搜索/排序 + 计数 + 列表」五段组织：
 * 面包屑与计数让用户随时知道自己在哪、有多少项；搜索只在已加载条目里过滤，
 * 不发请求；排序由 [sortBy] 翻转，目录块恒在文件块之前。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NetdiskHubApp(
    viewModel: AppViewModel,
    onRequestSave: (RemoteEntry) -> Unit,
) {
    val state by viewModel.uiState
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            // 人机验证占据整页时不显示目录栏，避免上面还能点「刷新」。
            if (state.loggedIn) {
                DirectoryTopBar(state, viewModel)
            }
        },
    ) { padding ->
        Surface(
            modifier = Modifier.fillMaxSize().padding(padding),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                NoticeBanner(state.notice, viewModel::clearNotice)
                when {
                    state.verificationVisible -> VerificationPanel(
                        submitting = state.verificationSubmitting,
                        error = state.verificationError,
                        onSucceeded = viewModel::onVerificationSucceeded,
                        onDismissed = viewModel::onVerificationDismissed,
                        onFailed = viewModel::onVerificationFailed,
                    )
                    state.loggedIn -> DirectoryScreen(state, viewModel, onRequestSave)
                    else -> LoginScreen(state, viewModel)
                }
            }
        }
    }
}

/**
 * 空间切换入口。只在账号下有两个以上可读空间时出现。
 *
 * 切换只改客户端会话里指向的空间，不重新登录、不发网络请求；
 * 目录会回到根目录重新读取，因为不同空间的路径不通用。
 */
@Composable
private fun SpaceSwitcher(state: AppUiState, viewModel: AppViewModel) {
    val current = currentSpaceName(state) ?: return
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(
            onClick = { expanded = true },
            enabled = !state.listLoading,
            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
        ) {
            Text(
                text = current,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = " \u25BE",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            state.spaces.forEach { space ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = if (space.isDefault) space.name + "（默认）" else space.name,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (space.id == state.currentSpaceId) {
                                FontWeight.Medium
                            } else {
                                FontWeight.Normal
                            },
                        )
                    },
                    onClick = {
                        expanded = false
                        viewModel.selectSpace(space.id)
                    },
                )
            }
        }
    }
}

/**
 * 当前空间名。单空间账号（spaces 为空）不显示任何切换入口，
 * 避免在没有选择余地的账号上多出一个点不动的按钮。
 */
private fun currentSpaceName(state: AppUiState): String? {
    if (state.spaces.size < 2) {
        return null
    }
    val current = state.spaces.firstOrNull { it.id == state.currentSpaceId }
    return current?.name ?: state.spaces.first().name
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DirectoryTopBar(state: AppUiState, viewModel: AppViewModel) {
    TopAppBar(
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = state.providerName.ifEmpty { "网盘" },
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                SpaceSwitcher(state, viewModel)
            }
        },
        navigationIcon = {
            if (state.canGoUp) {
                TextButton(onClick = viewModel::up) { Text("\u2191 上一级") }
            }
        },
        actions = {
            TextButton(onClick = viewModel::refresh, enabled = !state.listLoading) {
                Text(if (state.listLoading) "刷新中" else "刷新")
            }
            TextButton(onClick = viewModel::logout) { Text("退出") }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    )
}

@Composable
private fun LoginScreen(state: AppUiState, viewModel: AppViewModel) {
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(text = "坚果云", style = MaterialTheme.typography.headlineMedium)
        Text(
            text = "用你的坚果云账号登录，密码只用于本次登录，登录结束后立即从界面状态中清空。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = state.account,
            onValueChange = viewModel::onAccountChanged,
            label = { Text("账号") },
            placeholder = { Text("手机号或邮箱") },
            singleLine = true,
            isError = state.accountError != null,
            supportingText = { state.accountError?.let { Text(it) } },
            enabled = !state.loginInProgress,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = state.password,
            onValueChange = viewModel::onPasswordChanged,
            label = { Text("密码") },
            singleLine = true,
            isError = state.passwordError != null,
            supportingText = { state.passwordError?.let { Text(it) } },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            enabled = !state.loginInProgress,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = viewModel::login,
            enabled = !state.loginInProgress,
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            Text(if (state.loginInProgress) "登录中\u2026" else "登录")
        }
        if (state.loginInProgress) {
            LoadingRow("正在连接，请稍候")
        }
        state.loginError?.let { ErrorText(it) }
    }
}

@Composable
private fun DirectoryScreen(
    state: AppUiState,
    viewModel: AppViewModel,
    onRequestSave: (RemoteEntry) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        BreadcrumbBar(state, viewModel)
        SearchAndSortBar(state, viewModel)
        // 列表吃掉剩余高度，底部「加载更多」才不会被 fillMaxSize 的列表顶出屏幕。
        Box(modifier = Modifier.weight(1f)) {
            DirectoryBody(state, viewModel, onRequestSave)
        }
        PagingFooter(state, viewModel)
    }
}

/**
 * 面包屑：从根到当前目录的每一段都是可点按钮，最后一段是当前位置（不可点）。
 *
 * 这里只回退到已访问过的层级，不额外请求父目录信息。
 */
@Composable
private fun BreadcrumbBar(state: AppUiState, viewModel: AppViewModel) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        state.trail.forEachIndexed { index, path ->
            val isLast = index == state.trail.lastIndex
            Text(
                text = breadcrumbLabel(path, isRoot = index == 0),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isLast) FontWeight.Medium else FontWeight.Normal,
                color = if (isLast) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.primary
                },
                maxLines = 1,
                modifier = Modifier
                    .clickable(enabled = !isLast) { viewModel.jumpTo(index) }
                    .padding(horizontal = 6.dp, vertical = 6.dp),
            )
            if (!isLast) {
                Text(
                    text = "/",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchAndSortBar(state: AppUiState, viewModel: AppViewModel) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        OutlinedTextField(
            value = state.query,
            onValueChange = viewModel::onQueryChanged,
            placeholder = { Text("在当前目录里搜索文件名") },
            singleLine = true,
            trailingIcon = {
                if (state.searching) {
                    TextButton(onClick = viewModel::clearQuery) { Text("清除") }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = countLabel(state.entries.size, state.visibleEntries.size, state.searching),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            SortOption.values().forEach { option ->
                SortChip(option, state, viewModel)
            }
        }
        HorizontalDivider(modifier = Modifier.padding(top = 4.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SortChip(option: SortOption, state: AppUiState, viewModel: AppViewModel) {
    val selected = state.sortOption == option
    FilterChip(
        selected = selected,
        onClick = { viewModel.sortBy(option) },
        label = {
            Text(
                text = if (selected) {
                    sortLabel(option) + if (state.sortAscending) " \u2191" else " \u2193"
                } else {
                    sortLabel(option)
                },
            )
        },
    )
}

@Composable
private fun DirectoryBody(
    state: AppUiState,
    viewModel: AppViewModel,
    onRequestSave: (RemoteEntry) -> Unit,
) {
    when {
        state.listLoading && state.entries.isEmpty() -> SkeletonList()
        state.visibleEntries.isNotEmpty() -> EntryList(state, viewModel, onRequestSave)
        state.listError != null -> ErrorPanel(state.listError, viewModel::refresh)
        else -> EmptyPanel(state.query)
    }
}

/** 首次加载时的占位行，形状与真实条目一致，避免从空白直接跳到满屏。 */
@Composable
private fun SkeletonList() {
    Column(modifier = Modifier.fillMaxSize().padding(top = 8.dp)) {
        repeat(6) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(10.dp),
                        ),
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.5f)
                            .height(14.dp)
                            .background(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(4.dp),
                            ),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.3f)
                            .height(10.dp)
                            .background(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(4.dp),
                            ),
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyPanel(query: String) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(text = emptyMessage(query), style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = if (query.isBlank()) {
                "可以点右上角刷新重试，或换一个空间看看。"
            } else {
                "搜索只过滤当前目录，不会去其它目录找。"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ErrorPanel(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
        Spacer(modifier = Modifier.height(12.dp))
        Button(onClick = onRetry) { Text("重试") }
    }
}

@Composable
private fun PagingFooter(state: AppUiState, viewModel: AppViewModel) {
    if (state.loadingMore) {
        LoadingRow("正在加载更多", padded = true)
        return
    }
    if (state.hasMore) {
        Button(
            onClick = viewModel::loadMore,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        ) { Text("加载更多") }
    }
    if (state.entries.isNotEmpty() && state.listError != null) {
        NoticeBanner(UiNotice(state.listError, true), viewModel::clearNotice)
    }
}

@Composable
private fun EntryList(
    state: AppUiState,
    viewModel: AppViewModel,
    onRequestSave: (RemoteEntry) -> Unit,
) {
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(state.visibleEntries) { entry ->
            EntryRow(
                entry = entry,
                busy = state.downloadingPath == entry.path,
                onOpen = { openEntry(entry, viewModel, onRequestSave) },
            )
            HorizontalDivider(
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.padding(start = 68.dp),
            )
        }
    }
}

/** 目录项被点击：目录进去、文件交给系统的另存为。 */
private fun openEntry(
    entry: RemoteEntry,
    viewModel: AppViewModel,
    onRequestSave: (RemoteEntry) -> Unit,
) {
    if (entry.isDirectory) {
        viewModel.enter(entry)
    } else {
        onRequestSave(entry)
    }
}

@Composable
private fun EntryRow(entry: RemoteEntry, busy: Boolean, onOpen: () -> Unit) {
    val kind = kindOf(entry.name, entry.isDirectory)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !busy) { onOpen() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(color = badgeColor(kind), shape = RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = badgeLabel(kind),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = subtitleOf(entry, busy)
            if (subtitle.isNotEmpty()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp))
        } else if (entry.isDirectory) {
            Text(
                text = "\u203A",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 徽标底色。目录用主色容器，其它类型统一用次容器，保持列表视觉一致。 */
@Composable
private fun badgeColor(kind: FileKind): Color {
    return if (kind == FileKind.FOLDER) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
}

@Composable
private fun LoadingRow(text: String, padded: Boolean = false) {
    Row(
        modifier = if (padded) Modifier.fillMaxWidth().padding(24.dp) else Modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ErrorText(message: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Text(
            text = message,
            modifier = Modifier.padding(12.dp),
            color = MaterialTheme.colorScheme.onErrorContainer,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun NoticeBanner(notice: UiNotice?, onDismiss: () -> Unit) {
    if (notice == null) {
        return
    }
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (notice.isError) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.primaryContainer
            },
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = notice.text,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            TextButton(onClick = onDismiss) { Text("知道了") }
        }
    }
}
