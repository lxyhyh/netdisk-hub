package com.netdiskhub.app.ui

import com.netdiskhub.app.usecase.ErrorKind
import com.netdiskhub.app.usecase.FilePage
import com.netdiskhub.app.usecase.SessionHandle
import com.netdiskhub.app.usecase.SpaceView
import com.netdiskhub.app.usecase.UseCaseResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 刷新状态机（refreshing）：下拉刷新必须立刻有反馈，且刷新期间保留旧列表。
 *
 * 用「能卡住的网关」把刷新请求停在后台线程里，这样「同步置位」不是靠调度运气，
 * 而是可以确定地断言：refresh() 返回后 refreshing 已经是 true、旧 entries / spaces 还在。
 */
@DisplayName("刷新状态 refreshing")
class RefreshStateTest {

    /**
     * 可以在指定请求上卡住的假网关。
     *
     * 只有测试显式打开 blockLoads / blockSpaces 后，下一次 listFiles / spaces 才会停在
     * 闩上；登录与首屏加载不受影响。
     */
    private class GatedGateway : FakeGateway() {
        var blockLoads: Boolean = false
        var blockSpaces: Boolean = false
        var loadEntered: CountDownLatch? = null
        var loadRelease: CountDownLatch? = null
        var spacesEntered: CountDownLatch? = null
        var spacesRelease: CountDownLatch? = null

        override fun listFiles(
            handle: SessionHandle,
            path: String,
            pageSize: UInt,
            cursor: String?,
        ): UseCaseResult<FilePage> {
            if (blockLoads) {
                loadEntered?.countDown()
                loadRelease?.await(10, TimeUnit.SECONDS)
            }
            return super.listFiles(handle, path, pageSize, cursor)
        }

        override fun spaces(handle: SessionHandle): UseCaseResult<List<SpaceView>> {
            if (blockSpaces) {
                spacesEntered?.countDown()
                spacesRelease?.await(10, TimeUnit.SECONDS)
            }
            return super.spaces(handle)
        }
    }

    private fun withController(
        configure: GatedGateway.() -> Unit = {},
        block: (AppController, GatedGateway) -> Unit,
    ) {
        val gateway = GatedGateway().apply(configure)
        val workers = Executors.newSingleThreadExecutor()
        val temp = File(System.getProperty("java.io.tmpdir"), "netdiskhub-refresh-test-" + System.nanoTime())
        temp.mkdirs()
        val controller = AppController(gateway, workers, temp)
        try {
            block(controller, gateway)
        } finally {
            // 先放行被卡住的后台请求，否则 close() 的关闭任务会排在它后面等不到。
            gateway.loadRelease?.countDown()
            gateway.spacesRelease?.countDown()
            controller.close()
            workers.shutdown()
        }
    }

    private fun login(controller: AppController) {
        controller.onAccountChanged("me@example.test")
        controller.onPasswordChanged("secret")
        controller.login()
        controller.awaitIdle()
    }

    private fun FakeGateway.twoSpaces() {
        spaces = listOf(SpaceView("space-0", "我的坚果云", true), SpaceView("space-1", "团队", false))
    }

    // ---- 空间内刷新 ----

    @Test
    fun refreshShowsIndicatorSynchronouslyAndKeepsOldEntries() = withController { controller, gateway ->
        gateway.pages["/|"] = UseCaseResult.Success(
            FilePage(listOf(remoteFile("old.txt", "/old.txt", size = 1)), null, false),
        )
        login(controller)
        assertEquals(listOf("old.txt"), controller.state().entries.map { it.name })

        // 下一次请求换成新数据，并把它卡在后台线程里。
        gateway.pages["/|"] = UseCaseResult.Success(
            FilePage(listOf(remoteFile("new.txt", "/new.txt", size = 2)), null, false),
        )
        gateway.loadEntered = CountDownLatch(1)
        gateway.loadRelease = CountDownLatch(1)
        gateway.blockLoads = true

        controller.refresh()

        // refresh() 返回的这一刻：指示器已置位、旧列表仍在、没有进入骨架屏。
        var state = controller.state()
        assertTrue(state.refreshing, "refresh() 必须同步把 refreshing 置成 true")
        assertEquals(listOf("old.txt"), state.entries.map { it.name })
        assertFalse(state.listLoading, "刷新期间不得显示骨架屏")
        assertTrue(gateway.loadEntered!!.await(10, TimeUnit.SECONDS), "刷新请求没有发到后台")

        gateway.loadRelease!!.countDown()
        controller.awaitIdle()

        state = controller.state()
        assertFalse(state.refreshing)
        assertEquals(listOf("new.txt"), state.entries.map { it.name })
        assertNull(state.listError)
        assertNull(state.notice)
    }

    @Test
    fun refreshFailureClearsIndicatorAndShowsAnErrorNotice() = withController { controller, gateway ->
        gateway.pages["/|"] = UseCaseResult.Success(
            FilePage(listOf(remoteFile("keep.txt", "/keep.txt", size = 1)), null, false),
        )
        login(controller)

        // 方案 A：刷新失败保留旧列表，错误走 Snackbar（notice），不写 listError。
        gateway.pages["/|"] = failure(ErrorKind.NETWORK)
        controller.refresh()
        controller.awaitIdle()

        val state = controller.state()
        assertFalse(state.refreshing)
        assertEquals(listOf("keep.txt"), state.entries.map { it.name }, "刷新失败不能清掉旧列表")
        assertNull(state.listError)
        val notice = state.notice
        assertNotNull(notice)
        assertTrue(notice!!.isError)
        assertEquals(messageFor(ErrorKind.NETWORK, ""), notice.text)
    }

    @Test
    fun emptyDirectoryRefreshStillShowsIndicator() = withController { controller, gateway ->
        // 空目录：entries 为空，仍然必须有「刷新中」的反馈，不能靠 entries 非空才转。
        login(controller)
        assertTrue(controller.state().entries.isEmpty())

        gateway.loadEntered = CountDownLatch(1)
        gateway.loadRelease = CountDownLatch(1)
        gateway.blockLoads = true

        controller.refresh()
        var state = controller.state()
        assertTrue(state.refreshing)
        assertFalse(state.listLoading)
        assertTrue(gateway.loadEntered!!.await(10, TimeUnit.SECONDS))

        gateway.loadRelease!!.countDown()
        controller.awaitIdle()
        state = controller.state()
        assertFalse(state.refreshing)
        assertTrue(state.entries.isEmpty())
        assertNull(state.listError)
        assertNull(state.notice)
    }

    // ---- 虚拟根目录刷新 ----

    @Test
    fun hubRootRefreshShowsIndicatorAndKeepsSpaces() = withController({ twoSpaces() }) { controller, gateway ->
        login(controller)
        assertEquals(NavState.HubRoot, controller.state().nav)
        val before = controller.state().spaces
        assertEquals(2, before.size)

        gateway.spaces = listOf(SpaceView("space-0", "我的坚果云（已更新）", true))
        gateway.spacesEntered = CountDownLatch(1)
        gateway.spacesRelease = CountDownLatch(1)
        gateway.blockSpaces = true

        controller.refresh()

        var state = controller.state()
        assertTrue(state.refreshing, "虚拟根目录刷新也必须同步置 refreshing")
        assertEquals(before, state.spaces, "刷新期间旧空间列表必须保留")
        assertFalse(state.listLoading)
        assertTrue(gateway.spacesEntered!!.await(10, TimeUnit.SECONDS))

        gateway.spacesRelease!!.countDown()
        controller.awaitIdle()
        state = controller.state()
        assertFalse(state.refreshing)
        assertEquals(listOf("我的坚果云（已更新）"), state.spaces.map { it.name })
        assertNull(state.navError)
    }

    @Test
    fun hubRootRefreshFailureClearsIndicatorAndKeepsSpaces() = withController({ twoSpaces() }) { controller, gateway ->
        login(controller)
        val before = controller.state().spaces

        gateway.nextSpaces = UseCaseResult.Failure(
            com.netdiskhub.app.usecase.UseCaseError(ErrorKind.NETWORK, ""),
        )
        controller.refresh()
        controller.awaitIdle()

        val state = controller.state()
        assertFalse(state.refreshing)
        assertEquals(before, state.spaces, "刷新失败不能清掉旧空间列表")
        assertEquals(messageFor(ErrorKind.NETWORK, ""), state.navError)
        assertEquals(NavState.HubRoot, state.nav)
    }

    // ---- 无会话出口 ----

    @Test
    fun refreshWithoutASessionDoesNotStickTheIndicator() = withController { controller, _ ->
        // 登录后 close 掉会话：刷新不能把 refreshing 留在 true，也不能静默吞掉。
        login(controller)
        controller.close()
        controller.awaitIdle()

        controller.refresh()
        controller.awaitIdle()

        val state = controller.state()
        assertFalse(state.refreshing)
        assertEquals(messageFor(ErrorKind.INVALID_SESSION, ""), state.listError)
    }
}
