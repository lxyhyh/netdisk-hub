package com.netdiskhub.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.netdiskhub.app.ui.verification.VerificationPanel

/**
 * 应用根界面：未登录显示登录页，已登录显示目录页。
 *
 * 这个文件里没有任何网络调用，也没有 Provider 协议细节 —— 所有事件都交给
 * [AppViewModel]，所有阻塞工作都在 controller 的后台 worker 上。
 */
@Composable
fun NetdiskHubApp(
    viewModel: AppViewModel,
    onRequestSave: (RemoteEntry) -> Unit,
) {
    val state by viewModel.uiState

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            NoticeBanner(state.notice, viewModel::clearNotice)
            when {
                // 人机验证占满登录页：WebView 高度固定，叠在登录表单下面会撑出屏幕。
                // 验证结束后要么已登录进目录页，要么回到登录页。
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

@Composable
private fun LoginScreen(state: AppUiState, viewModel: AppViewModel) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(text = "坚果云登录", style = MaterialTheme.typography.headlineSmall)
        Text(
            text = "账号密码只用于本次登录，登录结束后立即从界面状态中清空。",
            style = MaterialTheme.typography.bodySmall,
        )
        OutlinedTextField(
            value = state.account,
            onValueChange = viewModel::onAccountChanged,
            label = { Text("账号") },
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
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (state.loginInProgress) "登录中…" else "登录")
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
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = state.providerName.ifEmpty { "网盘" } + " · " + state.currentPath,
                style = MaterialTheme.typography.titleMedium,
            )
            TextButton(onClick = viewModel::logout) { Text("退出") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.canGoUp) {
                TextButton(onClick = viewModel::up) { Text("返回上级") }
            }
            TextButton(onClick = viewModel::refresh, enabled = !state.listLoading) { Text("刷新") }
        }
        DirectoryBody(state, viewModel, onRequestSave)
        PagingFooter(state, viewModel)
    }
}

@Composable
private fun DirectoryBody(
    state: AppUiState,
    viewModel: AppViewModel,
    onRequestSave: (RemoteEntry) -> Unit,
) {
    if (state.listLoading) {
        LoadingRow("正在读取目录")
        return
    }
    if (state.entries.isNotEmpty()) {
        EntryList(state, viewModel, onRequestSave)
        return
    }
    if (state.listError != null) {
        ErrorText(state.listError)
        return
    }
    Text(text = "这个目录是空的", style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun PagingFooter(state: AppUiState, viewModel: AppViewModel) {
    if (state.loadingMore) {
        LoadingRow("正在加载更多")
        return
    }
    if (state.hasMore) {
        TextButton(onClick = viewModel::loadMore) { Text("加载更多") }
    }
    if (state.entries.isNotEmpty() && state.listError != null) {
        ErrorText(state.listError)
    }
}
@Composable
private fun EntryList(
    state: AppUiState,
    viewModel: AppViewModel,
    onRequestSave: (RemoteEntry) -> Unit,
) {
    LazyColumn(modifier = Modifier.fillMaxWidth()) {
        items(state.entries) { entry ->
            EntryRow(
                entry = entry,
                busy = state.downloadingPath == entry.path,
                onOpen = { openEntry(entry, viewModel, onRequestSave) },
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !busy) { onOpen() }
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = entryLabel(entry), style = MaterialTheme.typography.bodyLarge)
        Text(text = trailingText(entry, busy), style = MaterialTheme.typography.bodySmall)
    }
}
@Composable
private fun LoadingRow(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(modifier = Modifier.width(18.dp).height(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = text, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ErrorText(message: String) {
    Text(
        text = message,
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun NoticeBanner(notice: UiNotice?, onDismiss: () -> Unit) {
    if (notice == null) {
        return
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = notice.text,
            color = if (notice.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.bodyMedium,
        )
        TextButton(onClick = onDismiss) { Text("知道了") }
    }
}
