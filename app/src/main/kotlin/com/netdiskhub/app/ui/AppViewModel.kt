package com.netdiskhub.app.ui

import android.app.Application
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.netdiskhub.app.data.KeystoreSessionStore
import com.netdiskhub.app.platform.AndroidClientEnvironment
import com.netdiskhub.app.usecase.ProviderUseCases
import com.netdiskhub.app.usecase.UseCaseProviderGateway
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 界面与 [AppController] 之间唯一的一层。
 *
 * 它只做三件事：把 Activity 重建时的状态留住、把状态搬给 Compose、把事件转给 controller。
 * 这里不出现任何坚果云协议、URL、请求头或签名逻辑。
 */
class AppViewModel internal constructor(
    private val controller: AppController,
    private val workers: ExecutorService,
) : ViewModel() {

    private val state = mutableStateOf(controller.state())

    val uiState: State<AppUiState> = state

    init {
        controller.observe { latest -> state.value = latest }
        // 只在这里尝试一次自动恢复。controller 内部还有一道一次性保护，
        // 因此 Activity 重建、Compose 重组都不会重复发起。
        controller.restoreNow()
    }

    fun onAccountChanged(value: String) = controller.onAccountChanged(value)

    fun onPasswordChanged(value: String) = controller.onPasswordChanged(value)

    fun login() = controller.login()

    fun onQueryChanged(value: String) = controller.onQueryChanged(value)

    fun clearQuery() = controller.clearQuery()

    fun sortBy(option: SortOption) = controller.sortBy(option)

    fun refresh() = controller.refresh()

    fun enter(entry: RemoteEntry) = controller.enter(entry)

    fun up() = controller.up()

    fun jumpTo(index: Int) = controller.jumpTo(index)

    fun loadMore() = controller.loadMore()

    fun selectSpace(spaceId: String) = controller.selectSpace(spaceId)

    fun enterSpace(spaceId: String) = controller.enterSpace(spaceId)

    fun goHubRoot() = controller.goHubRoot()

    fun download(entry: RemoteEntry, target: SaveTarget) = controller.download(entry, target)

    fun onVerificationSucceeded(ticket: String, token: String) =
        controller.onVerificationSucceeded(ticket, token)

    fun onVerificationDismissed() = controller.onVerificationDismissed()

    fun onVerificationFailed(message: String) = controller.onVerificationFailed(message)

    fun retryRestore() = controller.retryRestore()

    fun dismissRestoreError() = controller.dismissRestoreError()

    fun logout() = controller.logout()

    fun clearNotice() = controller.clearNotice()

    override fun onCleared() {
        controller.close()
        workers.shutdown()
        super.onCleared()
    }

    /**
     * 生产构造：真实网关 + 单线程 worker + 应用私有缓存目录 + 真实设备环境。
     *
     * 设备环境在构造时读一次：Build / Locale / 时区不会在进程生命周期内变化，
     * 每请求重读既没必要，也会让 UA 与 machine_name 有机会不一致。
     */
    class Factory(private val application: Application) : ViewModelProvider.Factory {

        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val workers = Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "netdiskhub-work").apply { isDaemon = true }
            }
            val tempDir: File = File(application.cacheDir, "downloads").apply { mkdirs() }
            val env = AndroidClientEnvironment.load(application)
            val gateway = UseCaseProviderGateway(ProviderUseCases(env))
            val sessionStore = KeystoreSessionStore(application)
            return AppViewModel(
                AppController(gateway, workers, tempDir, sessionStore = sessionStore),
                workers,
            ) as T
        }
    }
}
