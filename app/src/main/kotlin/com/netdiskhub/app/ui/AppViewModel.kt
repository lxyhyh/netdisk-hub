package com.netdiskhub.app.ui

import android.app.Application
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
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
    }

    fun onAccountChanged(value: String) = controller.onAccountChanged(value)

    fun onPasswordChanged(value: String) = controller.onPasswordChanged(value)

    fun login() = controller.login()

    fun refresh() = controller.refresh()

    fun enter(entry: RemoteEntry) = controller.enter(entry)

    fun up() = controller.up()

    fun loadMore() = controller.loadMore()

    fun download(entry: RemoteEntry, target: SaveTarget) = controller.download(entry, target)

    fun logout() = controller.logout()

    fun clearNotice() = controller.clearNotice()

    override fun onCleared() {
        controller.close()
        workers.shutdown()
        super.onCleared()
    }

    /** 生产构造：真实网关 + 单线程 worker + 应用私有缓存目录。 */
    class Factory(private val application: Application) : ViewModelProvider.Factory {

        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val workers = Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "netdiskhub-work").apply { isDaemon = true }
            }
            val tempDir: File = File(application.cacheDir, "downloads").apply { mkdirs() }
            return AppViewModel(AppController(UseCaseProviderGateway(), workers, tempDir), workers) as T
        }
    }
}
