package com.netdiskhub.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.netdiskhub.app.ui.verification.VerificationPanel

/**
 * 应用外壳：只负责把状态与意图接到各个页面，自己不做布局。
 *
 * 这样拆开的直接收益是每个页面都能用固定状态单独渲染（debug 预览 Activity），
 * 也让纯 Compose 文件不承载可测逻辑，避免宿主机覆盖率门禁被无谓拉红。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NetdiskHubApp(viewModel: AppViewModel, onRequestSave: (RemoteEntry) -> Unit) {
    val state by viewModel.uiState
    val snackbarHostState = remember { SnackbarHostState() }

    val notice = state.notice
    LaunchedEffect(notice) {
        if (notice != null) {
            snackbarHostState.showSnackbar(
                message = notice.text,
                duration = if (notice.isError) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            viewModel.clearNotice()
        }
    }

    val browseActions = remember(viewModel, onRequestSave) { viewModel.browseActions(onRequestSave) }
    val loginActions = remember(viewModel) { viewModel.loginActions() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (state.loggedIn && !state.verificationVisible) {
                BrowseTopBar(state = state, actions = browseActions)
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(Modifier.fillMaxSize()) {
                when {
                    state.restoringSession && !state.loggedIn -> SessionRestoringPanel(
                        modifier = Modifier.weight(1f),
                    )
                    state.verificationVisible -> VerificationPanel(
                        submitting = state.verificationSubmitting,
                        error = state.verificationError,
                        onSucceeded = viewModel::onVerificationSucceeded,
                        onDismissed = viewModel::onVerificationDismissed,
                        onFailed = viewModel::onVerificationFailed,
                    )
                    state.loggedIn -> BrowseScreen(
                        state = state,
                        actions = browseActions,
                        modifier = Modifier.weight(1f),
                    )
                    else -> Column(Modifier.weight(1f)) {
                        // state 是 delegate 属性，直接判空无法智能转换，先取到局部常量。
                        val restoreError = state.restoreError
                        if (restoreError != null) {
                            RestoreErrorBanner(
                                message = restoreError,
                                onRetry = viewModel::retryRestore,
                                onDismiss = viewModel::dismissRestoreError,
                            )
                        }
                        LoginScreen(
                            state = state,
                            actions = loginActions,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

/** 把界面意图翻译成 ViewModel 调用；文件条目额外交给宿主的保存流程。 */
private class BrowseActionBridge(
    private val viewModel: AppViewModel,
    private val onRequestSave: (RemoteEntry) -> Unit,
) : BrowseActions {
    override fun back() = viewModel.up()
    override fun refresh() = viewModel.refresh()
    override fun logout() = viewModel.logout()
    override fun selectSpace(spaceId: String) = viewModel.selectSpace(spaceId)
    override fun enterSpace(spaceId: String) = viewModel.enterSpace(spaceId)
    override fun goHubRoot() = viewModel.goHubRoot()
    override fun queryChange(value: String) = viewModel.onQueryChanged(value)
    override fun clearQuery() = viewModel.clearQuery()
    override fun jumpTo(index: Int) = viewModel.jumpTo(index)
    override fun sort(option: SortOption) = viewModel.sortBy(option)
    override fun loadMore() = viewModel.loadMore()

    /** 目录进入下一层，文件交给宿主弹保存对话框 —— 与旧实现的语义保持一致。 */
    override fun open(entry: RemoteEntry) {
        if (entry.isDirectory) {
            viewModel.enter(entry)
        } else {
            onRequestSave(entry)
        }
    }
}

private class LoginActionBridge(private val viewModel: AppViewModel) : LoginActions {
    override fun account(value: String) = viewModel.onAccountChanged(value)
    override fun password(value: String) = viewModel.onPasswordChanged(value)
    override fun submit() = viewModel.login()
}

/** 供外壳组装意图桥；放在这个文件里，纯粹是避免再拆出一层无逻辑的中间类。 */
internal fun AppViewModel.browseActions(onRequestSave: (RemoteEntry) -> Unit): BrowseActions =
    BrowseActionBridge(this, onRequestSave)

internal fun AppViewModel.loginActions(): LoginActions = LoginActionBridge(this)
