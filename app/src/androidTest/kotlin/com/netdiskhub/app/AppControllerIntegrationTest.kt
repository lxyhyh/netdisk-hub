package com.netdiskhub.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.netdiskhub.app.ui.AppController
import com.netdiskhub.app.ui.AppUiState
import com.netdiskhub.app.ui.ROOT_PATH
import com.netdiskhub.app.ui.SaveTarget
import com.netdiskhub.app.usecase.UseCaseProviderGateway
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 界面状态机 + 真实 UseCase + 真实 UniFFI + Rust Mock Provider 的整链验证。
 *
 * 走 Rust 的 Mock Provider（mock-alpha），因此不会发出任何网络请求。它证明的是
 * "界面事件能一路走到 Rust 并带回目录与文件、下载能落盘"，不是坚果云服务端行为。
 *
 * 等待方式用状态轮询而不是内部的 awaitIdle，避免测试依赖非公开成员。
 */
@RunWith(AndroidJUnit4::class)
class AppControllerIntegrationTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun withController(block: (AppController) -> Unit) {
        val workers: ExecutorService = Executors.newSingleThreadExecutor()
        val temp = File(context.cacheDir, "t202-integration").apply { mkdirs() }
        val controller = AppController(UseCaseProviderGateway(), workers, temp, providerId = MOCK_PROVIDER)
        try {
            block(controller)
        } finally {
            controller.close()
            workers.shutdown()
        }
    }

    private fun awaitUntil(controller: AppController, description: String, predicate: (AppUiState) -> Boolean) {
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            if (predicate(controller.state())) {
                return
            }
            Thread.sleep(POLL_MS)
        }
        throw AssertionError("等待超时：" + description + "，当前状态=" + controller.state())
    }

    /**
     * 登录并等到首屏目录落地。
     *
     * 登录成功与目录加载是两件事：onLoginSuccess 先把 loginInProgress 置 false、
     * loggedIn 置 true，然后才提交 reload()，而 reload() 会把 entries 清空并把
     * listLoading 置 true。只等 loginInProgress 会落到中间态（hasMore=false、
     * entries 为空），断言 hasMore 就会随机失败。所以这里再等一次首屏。
     */
    private fun login(controller: AppController) {
        controller.onAccountChanged(ALPHA_ACCOUNT)
        controller.onPasswordChanged(ALPHA_PASSWORD)
        controller.login()
        awaitUntil(controller, "登录完成") { !it.loginInProgress && (it.loggedIn || it.loginError != null) }
        awaitUntil(controller, "首屏目录落地") { it.loginError != null || (!it.listLoading && it.entries.isNotEmpty()) }
    }

    @Test
    fun loginListsTheRootDirectoryAndKeepsTheSession() = withController { controller ->
        assertEquals("", controller.state().account)
        login(controller)
        val state = controller.state()
        assertTrue(state.loggedIn)
        assertNull(state.loginError)
        assertTrue("登录后密码必须立刻清空", state.password.isEmpty())
        assertEquals(ROOT_PATH, state.currentPath)
        assertTrue("第一页就该有内容", state.entries.isNotEmpty())
        assertTrue(state.entries.any { it.name == "documents" && it.isDirectory })

        // readme.md 在 Alpha 的第二页，翻完才有。
        loadAllPages(controller)
        assertTrue(controller.state().entries.any { it.name == "readme.md" && !it.isDirectory })
    }

    /**
     * 把当前目录翻到底。
     *
     * Mock Alpha 的默认页长是 2，而根目录有 4 项，所以"登录后第一页就能看到
     * 全部文件"这个假设是错的：要看 readme.md 必须先翻页。
     */
    private fun loadAllPages(controller: AppController) {
        var guard = 0
        while (controller.state().hasMore) {
            val before = controller.state().entries.size
            controller.loadMore()
            awaitUntil(controller, "分页加载") { !it.loadingMore && it.entries.size > before }
            guard += 1
            check(guard <= 10) { "分页没有收敛：翻页 10 次仍有 hasMore" }
        }
    }

    @Test
    fun pagingAppendsTheNextPageInsteadOfDroppingTheCursor() = withController { controller ->
        login(controller)
        var state = controller.state()
        assertTrue("Alpha 默认页长 2，根目录应有下一页", state.hasMore)
        assertNotNull(state.nextCursor)
        val firstPageCount = state.entries.size

        controller.loadMore()
        awaitUntil(controller, "第二页加载完成") { !it.loadingMore && it.entries.size > firstPageCount }
        state = controller.state()
        assertTrue(state.entries.size > firstPageCount)
    }

    @Test
    fun enteringAndLeavingADirectoryUsesProviderPaths() = withController { controller ->
        login(controller)
        val documents = controller.state().entries.first { it.name == "documents" }
        controller.enter(documents)
        awaitUntil(controller, "进入 documents") { !it.listLoading && it.currentPath.endsWith("documents") }
        val inside = controller.state()
        assertTrue(inside.canGoUp)
        assertEquals("documents", inside.currentPath.substringAfterLast('/'))
        assertTrue(inside.entries.any { it.name == "report.txt" })

        controller.up()
        awaitUntil(controller, "返回根目录") { !it.listLoading && it.currentPath == ROOT_PATH }
        assertEquals(ROOT_PATH, controller.state().currentPath)
    }

    @Test
    fun downloadCopiesTheRemoteFileIntoTheSaveTarget() = withController { controller ->
        login(controller)
        loadAllPages(controller)
        val file = controller.state().entries.first { it.name == "readme.md" }
        val sink = BufferTarget()
        controller.download(file, sink)
        awaitUntil(controller, "下载完成") { it.notice != null && it.downloadingPath == null }

        val state = controller.state()
        assertNull(state.downloadingPath)
        assertNotNull(state.notice)
        assertFalse(state.notice!!.isError)
        assertTrue("保存目标里必须有内容", sink.bytes().isNotEmpty())
    }

    @Test
    fun downloadingADirectoryIsIgnored() = withController { controller ->
        login(controller)
        val dir = controller.state().entries.first { it.isDirectory }
        controller.download(dir, BufferTarget())
        Thread.sleep(SETTLE_MS)
        assertNull(controller.state().notice)
        assertNull(controller.state().downloadingPath)
    }

    @Test
    fun wrongPasswordIsReportedAndLeavesNoSession() = withController { controller ->
        controller.onAccountChanged(ALPHA_ACCOUNT)
        controller.onPasswordChanged("definitely-not-the-password")
        controller.login()
        awaitUntil(controller, "登录失败返回") { !it.loginInProgress && it.loginError != null }

        val state = controller.state()
        assertFalse(state.loggedIn)
        assertNotNull(state.loginError)
        assertTrue("失败后密码同样必须清空", state.password.isEmpty())
        assertTrue(state.entries.isEmpty())
    }

    @Test
    fun blankFieldsFailWithoutTouchingTheProvider() = withController { controller ->
        controller.login()
        val state = controller.state()
        assertNotNull(state.accountError)
        assertNotNull(state.passwordError)
        assertFalse(state.loggedIn)
    }

    @Test
    fun logoutReturnsToTheLoginScreenAndDropsTheListing() = withController { controller ->
        login(controller)
        controller.logout()
        val state = controller.state()
        assertFalse(state.loggedIn)
        assertTrue(state.entries.isEmpty())
        assertEquals(ROOT_PATH, state.currentPath)
    }

    private class BufferTarget : SaveTarget {
        private val buffer = ByteArrayOutputStream()
        fun bytes(): ByteArray = buffer.toByteArray()
        override fun openOutputStream(): OutputStream = buffer
    }

    private companion object {
        const val MOCK_PROVIDER: String = "mock-alpha"
        const val ALPHA_ACCOUNT: String = "alpha@example.test"
        const val ALPHA_PASSWORD: String = "alpha-pass-123"
        const val TIMEOUT_MS: Long = 30_000L
        const val POLL_MS: Long = 50L
        const val SETTLE_MS: Long = 700L
    }
}
