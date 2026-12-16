package com.netdiskhub.app

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.ViewModelProvider
import com.netdiskhub.app.ui.AndroidSaveTarget
import com.netdiskhub.app.ui.AppViewModel
import com.netdiskhub.app.ui.NetdiskHubApp
import com.netdiskhub.app.ui.RemoteEntry
import com.netdiskhub.app.ui.theme.NetdiskTheme

/**
 * 唯一的 Activity。它按 T-202 的架构待在 Compose 与 ViewModel 之间：
 * 只负责把系统的「另存为」结果交回 ViewModel，自身不做任何网络或协议处理。
 *
 * 这里只有启动界面和转交结果两件事，所以每个方法都只有一个分支。
 */
class MainActivity : ComponentActivity() {

    // 只用 activity（annotation 依赖链里有它），不用 activity-ktx 的 viewModels()
    // 委托：那样会多一个依赖，而这里只有一处取 ViewModel 的地方。
    private val viewModel: AppViewModel by lazy {
        ViewModelProvider(this, AppViewModel.Factory(application))[AppViewModel::class.java]
    }

    private var pendingSaveEntry: RemoteEntry? = null

    private val createDocument = registerForActivityResult(
        ActivityResultContracts.CreateDocument(SAVE_MIME_TYPE),
    ) { uri -> uri?.let(::onSaveTargetChosen) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            NetdiskTheme {
                NetdiskHubApp(viewModel = viewModel, onRequestSave = ::onSaveRequested)
            }
        }
    }

    /** 用户点了某个远程文件：先记住它，再让系统去要点保存位置。 */
    private fun onSaveRequested(entry: RemoteEntry) {
        pendingSaveEntry = entry
        createDocument.launch(entry.name)
    }

    /** 系统回来了：有目标才开始下载，否则用户取消了。 */
    private fun onSaveTargetChosen(uri: Uri) {
        val entry = pendingSaveEntry ?: return
        pendingSaveEntry = null
        viewModel.download(entry, AndroidSaveTarget(contentResolver, uri))
    }

    private companion object {
        const val SAVE_MIME_TYPE: String = "application/octet-stream"
    }
}
