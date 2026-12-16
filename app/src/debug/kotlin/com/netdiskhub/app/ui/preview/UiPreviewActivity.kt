package com.netdiskhub.app.ui.preview

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.netdiskhub.app.ui.AppUiState
import com.netdiskhub.app.ui.BrowseActions
import com.netdiskhub.app.ui.BrowseScreen
import com.netdiskhub.app.ui.BrowseTopBar
import com.netdiskhub.app.ui.LoginActions
import com.netdiskhub.app.ui.LoginScreen
import com.netdiskhub.app.ui.NavState
import com.netdiskhub.app.ui.RemoteEntry
import com.netdiskhub.app.ui.SortOption
import com.netdiskhub.app.ui.SpaceEntry
import com.netdiskhub.app.ui.TopBarPreview
import com.netdiskhub.app.ui.theme.NetdiskTheme

/**
 * 仅 debug 变体存在的预览壳：用固定状态渲染真实页面，供仪器测试截图。
 *
 * 为什么需要它：界面是否符合 Material 3 只能靠真实渲染判断，宿主机上的
 * Compose 单测不会输出像素。这个 Activity 不参与 release 构建，也不含业务逻辑。
 */
class UiPreviewActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val case = intent?.getStringExtra(EXTRA_CASE) ?: PreviewCaseHolder.CASE_BROWSE
        setContent {
            NetdiskTheme(darkTheme = PreviewCaseHolder.isDark(case)) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    if (PreviewCaseHolder.isLogin(case)) {
                        // 登录页在生产里位于 Scaffold 内容区，Scaffold 会为状态栏留出 insets；
                        // 预览没有 Scaffold，这里补同样的顶部 insets，截图才与真机一致。
                        // 浏览预览不需要：TopAppBar 自带 windowInsets，会自己延伸到状态栏下方。
                        LoginScreen(
                            state = loginState(),
                            actions = NoopLoginActions,
                            modifier = Modifier.statusBarsPadding(),
                        )
                    } else {
                        BrowsePreview(case)
                    }
                }
            }
        }
    }

    companion object {
        /** 预览用例名，由仪器测试通过 Intent 传入；Activity 本身不对外导出。 */
        const val EXTRA_CASE: String = "preview_case"
    }

    @Composable
    private fun BrowsePreview(case: String) {
        val state = browseState(case)
        Column(Modifier.fillMaxSize()) {
            BrowseTopBar(
                state = state,
                actions = NoopBrowseActions,
                preview = PreviewCaseHolder.topBarPreview(case),
            )
            BrowseScreen(
                state = state,
                actions = NoopBrowseActions,
                modifier = Modifier.weight(1f),
            )
        }
    }

    /**
     * 预览状态。
     *
     * 导航态（[NavState]）与旧的 spaces / currentSpaceId / trail 同时给值：
     * 重构期间界面可能读其中任一套，两套不一致会让截图看起来自相矛盾。
     * [PreviewCaseHolder.CASE_HUB_ROOT] 是唯一停在虚拟根目录的用例。
     */
    private fun browseState(case: String): AppUiState {
        val base = AppUiState(
            loggedIn = true,
            providerName = "坚果云",
            // 三个空间：虚拟根目录截图要能看出「列的是多个空间，不是一个空间的内部」，
            // 两个也可能被误读成一主一次，故取三项；默认空间带标记（isDefault）。
            spaces = listOf(
                SpaceEntry(id = "space-default", name = "我的坚果云", isDefault = true),
                SpaceEntry(id = "space-team", name = "团队空间", isDefault = false),
                SpaceEntry(id = "space-shared", name = "共享给我的", isDefault = false),
            ),
            currentSpaceId = "space-default",
            trail = listOf("/"),
            nav = NavState.SpaceRoot("space-default"),
        )
        return when (case) {
            // 虚拟根目录：列出全部空间，每个空间以文件夹条目呈现。这里不带任何远端
            // 条目，也不应出现搜索入口（docs/design/UI_DIRECTION.md 3.2、3.6）。
            PreviewCaseHolder.CASE_HUB_ROOT -> base.copy(nav = NavState.HubRoot, trail = listOf("/"))
            PreviewCaseHolder.CASE_EMPTY -> base.copy(entries = emptyList())
            PreviewCaseHolder.CASE_LOADING -> base.copy(entries = emptyList(), listLoading = true)
            PreviewCaseHolder.CASE_ERROR -> base.copy(
                entries = emptyList(),
                listError = "网络请求失败，请检查网络后重试",
            )
            PreviewCaseHolder.CASE_SEARCH -> base.copy(query = "report", entries = sampleEntries())
            PreviewCaseHolder.CASE_SUBDIRECTORY -> base.copy(
                trail = listOf("/", "/documents"),
                entries = subdirectoryEntries(),
                nav = NavState.RemoteDirectory("space-default", "/documents"),
            )
            // 位置菜单必须停在有祖先的目录里才拍得到内容：根目录下没有可跳回的上层，
            // 菜单会是空的。T-208 之后这里只应有「位置」小节，不再有「空间」小节。
            PreviewCaseHolder.CASE_LOCATION_MENU -> base.copy(
                trail = listOf("/", "/documents"),
                entries = subdirectoryEntries(),
                nav = NavState.RemoteDirectory("space-default", "/documents"),
            )
            else -> base.copy(entries = sampleEntries())
        }
    }

    private fun loginState(): AppUiState = AppUiState(
        account = "someone@example.test",
        providerName = "坚果云",
    )

    private fun sampleEntries(): List<RemoteEntry> = listOf(
        entry("documents", isDirectory = true, size = 0L),
        entry("photos", isDirectory = true, size = 0L),
        entry("report.pdf", isDirectory = false, size = 1_468_006L),
        entry("notes.md", isDirectory = false, size = 2_048L),
        entry("budget.xlsx", isDirectory = false, size = 88_123L),
        entry("meeting.mp4", isDirectory = false, size = 24_117_248L),
        entry("voice.mp3", isDirectory = false, size = 3_145_728L),
        entry("bundle.zip", isDirectory = false, size = 5_242_880L),
        entry("main.kt", isDirectory = false, size = 1_024L),
    )

    /** 子目录样本：包含一个没有修改时间的条目，用来确认辅助行会整行省略而不是留占位。 */
    private fun subdirectoryEntries(): List<RemoteEntry> = listOf(
        remote("/documents/2026", true, 0L, 1_773_000_000_000L),
        remote("/documents/合同扫描件.pdf", false, 2_621_440L, 1_772_900_000_000L),
        remote("/documents/会议记录.docx", false, 45_056L, null),
        remote("/documents/项目预算-2026年度最终修订版.xlsx", false, 188_743L, 1_772_800_000_000L),
        remote("/documents/README", false, 512L, 1_772_700_000_000L),
    )

    private fun entry(name: String, isDirectory: Boolean, size: Long): RemoteEntry =
        remote("/" + name, isDirectory, size, 1_773_000_000_000L)

    private fun remote(
        path: String,
        isDirectory: Boolean,
        size: Long,
        modifiedMs: Long?,
    ): RemoteEntry = RemoteEntry(
        name = path.trimEnd('/').substringAfterLast('/'),
        path = path,
        isDirectory = isDirectory,
        sizeBytes = size,
        modifiedMs = modifiedMs,
    )

    /**
     * 预览不做任何跳转，点下去只当没发生。
     *
     * 新增的 enterSpace / goHubRoot 同样是空实现：预览只负责把三种导航态渲染出来，
     * 真正的状态搬运在 AppController 里，由 JVM 用例断言。
     */
    private object NoopBrowseActions : BrowseActions {
        override fun back() = Unit
        override fun refresh() = Unit
        override fun logout() = Unit
        override fun selectSpace(spaceId: String) = Unit
        override fun enterSpace(spaceId: String) = Unit
        override fun goHubRoot() = Unit
        override fun queryChange(value: String) = Unit
        override fun clearQuery() = Unit
        override fun jumpTo(index: Int) = Unit
        override fun sort(option: SortOption) = Unit
        override fun open(entry: RemoteEntry) = Unit
        override fun loadMore() = Unit
    }

    private object NoopLoginActions : LoginActions {
        override fun account(value: String) = Unit
        override fun password(value: String) = Unit
        override fun submit() = Unit
    }
}

/** 预览用例名常量。只存在于 debug 变体。 */
object PreviewCaseHolder {
    /** 空间根目录：`browse` 一直是根 trail，T-208 之后它就是「进入某个空间后的首屏」。 */
    const val CASE_BROWSE: String = "browse"
    /** 虚拟根目录：列出全部空间，每个空间以文件夹条目呈现。 */
    const val CASE_HUB_ROOT: String = "hub_root"
    const val CASE_SUBDIRECTORY: String = "subdirectory"
    const val CASE_EMPTY: String = "empty"
    const val CASE_LOADING: String = "loading"
    const val CASE_ERROR: String = "error"
    const val CASE_SEARCH: String = "search"
    const val CASE_LOCATION_MENU: String = "location_menu"
    const val CASE_OVERFLOW_MENU: String = "overflow_menu"
    const val CASE_LOGOUT_CONFIRM: String = "logout_confirm"
    const val CASE_DARK: String = "dark"
    const val CASE_LOGIN: String = "login"

    /** 截图用例的固定顺序：新增用例必须同时改这里与 build.yml 的两处清单。 */
    val ALL: List<String> = listOf(
        CASE_HUB_ROOT,
        CASE_BROWSE,
        CASE_SUBDIRECTORY,
        CASE_SEARCH,
        CASE_LOCATION_MENU,
        CASE_OVERFLOW_MENU,
        CASE_LOGOUT_CONFIRM,
        CASE_DARK,
        CASE_EMPTY,
        CASE_LOADING,
        CASE_ERROR,
        CASE_LOGIN,
    )

    fun isLogin(case: String): Boolean = case == CASE_LOGIN

    /** 深色用例显式切换主题，其余跟随系统（仪器测试环境是浅色）。 */
    fun isDark(case: String): Boolean = case == CASE_DARK

    /**
     * 需要展开顶栏浮层的用例。用映射表而不是 when 链：debug 源集在宿主机上
     * 覆盖率恒为 0，每多一个分支都会成倍抬高 CRAP，而这里本来只是查表。
     */
    private val TOP_BAR_PREVIEWS: Map<String, TopBarPreview> = mapOf(
        CASE_SEARCH to TopBarPreview.SEARCH,
        CASE_LOCATION_MENU to TopBarPreview.LOCATION_MENU,
        CASE_OVERFLOW_MENU to TopBarPreview.OVERFLOW_MENU,
        CASE_LOGOUT_CONFIRM to TopBarPreview.LOGOUT_CONFIRM,
    )

    fun topBarPreview(case: String): TopBarPreview = TOP_BAR_PREVIEWS[case] ?: TopBarPreview.NONE
}
