package com.netdiskhub.app.ui

import com.netdiskhub.app.usecase.FilePage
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
import java.util.concurrent.Executors

/**
 * T-208：状态层真的按 [backTarget] / [NavState] 走。
 *
 * NavigationContractTest 断言的是契约（纯函数对不对）；
 * 这里断言的是接线（用户点了之后 nav 与 trail 到底变成什么），
 * 也就是 compose-ui 报的「点空间进不去文件列表」那一类缺陷的回归防线。
 *
 * 全部跑在宿主机 JVM 上：网关是 FakeGateway，不发任何网络请求。
 */
@DisplayName("T-208 导航接线")
class AppNavigationTest {

    private fun withController(
        configure: FakeGateway.() -> Unit = {},
        block: (AppController, FakeGateway) -> Unit,
    ) {
        val gateway = FakeGateway().apply(configure)
        val workers = Executors.newSingleThreadExecutor()
        val temp = File(System.getProperty("java.io.tmpdir"), "netdiskhub-nav-test-" + System.nanoTime())
        temp.mkdirs()
        val controller = AppController(gateway, workers, temp)
        try {
            block(controller, gateway)
        } finally {
            controller.close()
            workers.shutdown()
        }
    }

    /** 两个空间的账号：虚拟根目录下有两项可选，登录后停在虚拟根。 */
    private fun FakeGateway.twoSpaces() {
        spaces = listOf(SpaceView("space-0", "我的坚果云", true), SpaceView("space-1", "团队", false))
    }

    private fun login(controller: AppController) {
        controller.onAccountChanged("me@example.test")
        controller.onPasswordChanged("secret")
        controller.login()
        controller.awaitIdle()
    }

    // ---- 登录落在虚拟根目录 ----

    @Test
    fun loginLandsOnTheHubRoot() = withController({ twoSpaces() }) { controller, gateway ->
        login(controller)
        val state = controller.state()
        assertEquals(NavState.HubRoot, state.nav)
        assertEquals(rootTrail(), state.trail)
        // 虚拟根目录列的是空间，不是某个目录的内容：登录不该先替用户挑一个空间。
        assertTrue(state.navEntries.all { it is SpaceEntry }, state.navEntries.toString())
        assertFalse(gateway.calls.any { it.startsWith("listFiles") }, gateway.calls.toString())
    }

    @Test
    fun singleSpaceProviderEntersItsRootAutomatically() = withController { controller, gateway ->
        // FakeGateway 默认没有任何空间：Provider 没有空间概念时正是这种形态。
        login(controller)
        val state = controller.state()
        assertEquals(NavState.SpaceRoot(AppController.SINGLE_SPACE_ID), state.nav)
        // 停在空根目录就是死路：必须直接列出它自己的根目录内容。
        assertTrue(gateway.calls.contains("listFiles:/:-"), gateway.calls.toString())
    }

    // ---- 进入空间 ----

    @Test
    fun enteringASpaceMovesToItsSpaceRoot() = withController({ twoSpaces() }) { controller, gateway ->
        login(controller)
        controller.enterSpace("space-1")
        controller.awaitIdle()

        val state = controller.state()
        assertTrue(gateway.calls.contains("selectSpace:space-1"), gateway.calls.toString())
        assertEquals(NavState.SpaceRoot("space-1"), state.nav)
        assertEquals("space-1", state.currentSpaceId)
        assertEquals(rootTrail(), state.trail)
        assertTrue(gateway.calls.contains("listFiles:/:-"), gateway.calls.toString())
    }

    @Test
    fun enteringTheSpaceAlreadySelectedStillMovesIn() = withController({ twoSpaces() }) { controller, gateway ->
        login(controller)
        // 登录后 currentSpaceId 已经是默认空间：点它不能「点了没反应」。
        controller.enterSpace("space-0")
        controller.awaitIdle()

        assertEquals(NavState.SpaceRoot("space-0"), controller.state().nav)
        assertFalse(gateway.calls.any { it.startsWith("selectSpace") }, gateway.calls.toString())
        assertTrue(gateway.calls.contains("listFiles:/:-"), gateway.calls.toString())
    }

    @Test
    fun unknownSpaceIsReportedWithoutMoving() = withController({ twoSpaces() }) { controller, gateway ->
        login(controller)
        controller.enterSpace("space-404")
        controller.awaitIdle()

        val state = controller.state()
        assertEquals(NavState.HubRoot, state.nav)
        assertEquals(AppController.UNKNOWN_SPACE, state.navError)
        // 导航失败与目录加载失败是两种提示，不能互相顶替。
        assertNull(state.listError)
        assertFalse(gateway.calls.any { it.startsWith("selectSpace") }, gateway.calls.toString())
    }

    // ---- 回到虚拟根目录 ----

    @Test
    fun goHubRootReturnsToTheSpaceList() = withController({ twoSpaces() }) { controller, _ ->
        login(controller)
        controller.enterSpace("space-0")
        controller.awaitIdle()
        controller.enter(RemoteEntry("documents", "/documents", true, 0L))
        controller.awaitIdle()
        controller.onQueryChanged("doc")

        controller.goHubRoot()

        val state = controller.state()
        assertEquals(NavState.HubRoot, state.nav)
        assertEquals(rootTrail(), state.trail)
        assertEquals("", state.query, "虚拟根目录没有搜索入口，搜索词必须清掉")
        assertTrue(state.entries.isEmpty(), "上一个目录的条目不能留在虚拟根目录")
        assertTrue(state.navEntries.all { it is SpaceEntry })
    }

    // ---- 目录进出 ----

    @Test
    fun openingADirectoryMovesIntoIt() = withController { controller, _ ->
        login(controller)
        controller.enter(RemoteEntry("documents", "/documents", true, 0L))
        controller.awaitIdle()

        val state = controller.state()
        assertEquals(NavState.RemoteDirectory(AppController.SINGLE_SPACE_ID, "/documents"), state.nav)
        // trail 与 nav 必须同步：位置菜单的祖先项就是从 trail 派生的。
        assertEquals(listOf(ROOT_PATH, "/documents"), state.trail)
    }

    @Test
    fun backFromADirectoryReturnsToItsParent() = withController { controller, _ ->
        login(controller)
        controller.enter(RemoteEntry("documents", "/documents", true, 0L))
        controller.awaitIdle()
        controller.enter(RemoteEntry("archive", "/documents/archive", true, 0L))
        controller.awaitIdle()

        controller.up()
        controller.awaitIdle()
        assertEquals(
            NavState.RemoteDirectory(AppController.SINGLE_SPACE_ID, "/documents"),
            controller.state().nav,
        )
        assertEquals(listOf(ROOT_PATH, "/documents"), controller.state().trail)

        controller.up()
        controller.awaitIdle()
        assertEquals(NavState.SpaceRoot(AppController.SINGLE_SPACE_ID), controller.state().nav)
        assertEquals(rootTrail(), controller.state().trail)
    }

    @Test
    fun backFromASpaceRootReturnsToTheHubRoot() = withController({ twoSpaces() }) { controller, _ ->
        login(controller)
        controller.enterSpace("space-0")
        controller.awaitIdle()

        controller.up()

        val state = controller.state()
        assertEquals(NavState.HubRoot, state.nav)
        assertEquals(rootTrail(), state.trail)
    }

    @Test
    fun backAtTheHubRootIsANoOp() = withController({ twoSpaces() }) { controller, gateway ->
        login(controller)
        val before = gateway.calls.size

        controller.up()
        controller.awaitIdle()

        assertEquals(NavState.HubRoot, controller.state().nav)
        // 虚拟根目录下的返回等于「退出应用」，那是界面的事；状态层不得自己乱动。
        assertEquals(before, gateway.calls.size, gateway.calls.toString())
    }

    // ---- 刷新与位置菜单 ----

    @Test
    fun refreshAtTheHubRootReloadsTheSpaces() = withController({ twoSpaces() }) { controller, gateway ->
        login(controller)
        val spacesBefore = gateway.calls.count { it == "spaces" }

        controller.refresh()
        controller.awaitIdle()

        assertEquals(spacesBefore + 1, gateway.calls.count { it == "spaces" }, gateway.calls.toString())
        // 虚拟根目录刷新的是空间列表，不该顺手列某个目录的内容。
        assertFalse(gateway.calls.any { it.startsWith("listFiles") }, gateway.calls.toString())
    }

    @Test
    fun refreshAtTheHubRootReportsASpaceFailureAsNavigationError() =
        withController({ twoSpaces() }) { controller, gateway ->
            login(controller)
            gateway.nextSpaces = UseCaseResult.Failure(
                com.netdiskhub.app.usecase.UseCaseError(
                    com.netdiskhub.app.usecase.ErrorKind.NETWORK,
                    "",
                ),
            )
            controller.refresh()
            controller.awaitIdle()

            val state = controller.state()
            assertNotNull(state.navError)
            assertEquals(NavState.HubRoot, state.nav)
        }

    @Test
    fun jumpingToAnAncestorMovesTheNavState() = withController { controller, _ ->
        login(controller)
        controller.enter(RemoteEntry("documents", "/documents", true, 0L))
        controller.awaitIdle()
        controller.enter(RemoteEntry("archive", "/documents/archive", true, 0L))
        controller.awaitIdle()

        controller.jumpTo(1)
        controller.awaitIdle()
        assertEquals(
            NavState.RemoteDirectory(AppController.SINGLE_SPACE_ID, "/documents"),
            controller.state().nav,
        )

        controller.jumpTo(0)
        controller.awaitIdle()
        assertEquals(NavState.SpaceRoot(AppController.SINGLE_SPACE_ID), controller.state().nav)
        assertEquals(rootTrail(), controller.state().trail)
    }

    @Test
    fun navigationFailureKeepsTheUserWhereTheyWere() = withController({ twoSpaces() }) { controller, gateway ->
        login(controller)
        controller.enterSpace("space-0")
        controller.awaitIdle()
        gateway.nextSelectSpace = UseCaseResult.Failure(
            com.netdiskhub.app.usecase.UseCaseError(com.netdiskhub.app.usecase.ErrorKind.NOT_FOUND, ""),
        )

        controller.enterSpace("space-1")
        controller.awaitIdle()

        val state = controller.state()
        // 空间没切成功，位置也不许推进：显示的空间与实际列目录的空间必须一致。
        assertEquals(NavState.SpaceRoot("space-0"), state.nav)
        assertEquals("space-0", state.currentSpaceId)
        assertNotNull(state.navError)
    }

    // ---- 不该动的操作真的不动 ----

    @Test
    fun loadMoreAtTheHubRootSendsNoDirectoryRequest() = withController({ twoSpaces() }) { controller, gateway ->
        login(controller)
        // 伪造一个「还有下一页」的游标：虚拟根目录列的是空间，不允许被它带着去列目录。
        gateway.pages["/|c1"] = UseCaseResult.Success(
            FilePage(listOf(remoteFile("a.txt", "/a.txt")), null, false),
        )
        controller.loadMore()
        controller.awaitIdle()

        assertEquals(NavState.HubRoot, controller.state().nav)
        assertFalse(gateway.calls.contains("listFiles:/:c1"), gateway.calls.toString())
    }

    @Test
    fun openingSomethingAtTheHubRootIsIgnored() = withController({ twoSpaces() }) { controller, gateway ->
        login(controller)
        val before = gateway.calls.count { it.startsWith("listFiles") }

        // 虚拟根目录里没有目录内容可进：即使有脏数据送来一个目录条目，也不许推进导航态。
        controller.enter(RemoteEntry("documents", "/documents", true, 0L))
        controller.awaitIdle()

        assertEquals(NavState.HubRoot, controller.state().nav)
        assertEquals(rootTrail(), controller.state().trail)
        assertEquals(before, gateway.calls.count { it.startsWith("listFiles") }, gateway.calls.toString())
    }

    @Test
    fun openingAFileDoesNotChangeTheDirectory() = withController { controller, _ ->
        login(controller)
        val before = controller.state().nav

        controller.enter(RemoteEntry("readme.md", "/readme.md", false, 12L))
        controller.awaitIdle()

        assertEquals(before, controller.state().nav)
    }

    @Test
    fun spacesWithoutADefaultFallBackToTheFirstOne() = withController(
        configure = {
            spaces = listOf(SpaceView("space-a", "个人", false), SpaceView("space-b", "团队", false))
        },
    ) { controller, _ ->
        login(controller)
        // 没有默认空间标记时取第一个：否则「进入空间」连一次 selectSpace 都省不掉，
        // 反而会在同一个空间上白切一次。
        assertEquals("space-a", controller.state().currentSpaceId)
        assertEquals(NavState.HubRoot, controller.state().nav)
    }

    @Test
    fun refreshAfterTheSessionIsClosedReportsAnInvalidSession() = withController { controller, gateway ->
        login(controller)
        controller.close()
        controller.awaitIdle()
        gateway.calls.clear()

        controller.refresh()
        controller.awaitIdle()

        // 会话已经关掉：既不许再发请求，也不能静默留一个空列表让用户自己猜。
        assertFalse(gateway.calls.any { it.startsWith("listFiles") }, gateway.calls.toString())
        assertEquals(messageFor(com.netdiskhub.app.usecase.ErrorKind.INVALID_SESSION, ""), controller.state().listError)
    }

    @Test
    fun emptyDirectoryInASpaceIsAStateNotAnError() = withController { controller, _ ->
        login(controller)
        controller.enter(RemoteEntry("empty", "/empty", true, 0L))
        controller.awaitIdle()

        val state = controller.state()
        assertTrue(state.navEntries.isEmpty())
        assertNull(state.listError)
        assertNull(state.navError)
    }

    @Test
    fun pagingUsesTheNavigationPathNotTheTrail() = withController { controller, gateway ->
        gateway.pages["/|"] = UseCaseResult.Success(
            FilePage(listOf(remoteFile("documents", "/documents", isDirectory = true)), null, false),
        )
        gateway.pages["/documents|"] = UseCaseResult.Success(
            FilePage(listOf(remoteFile("a.txt", "/documents/a.txt", size = 5)), "c1", true),
        )
        gateway.pages["/documents|c1"] = UseCaseResult.Success(
            FilePage(listOf(remoteFile("b.txt", "/documents/b.txt", size = 7)), null, false),
        )
        login(controller)
        controller.enter(RemoteEntry("documents", "/documents", true, 0L))
        controller.awaitIdle()

        controller.loadMore()
        controller.awaitIdle()

        assertEquals(
            listOf("a.txt", "b.txt"),
            controller.state().entries.map { it.name },
        )
        assertTrue(gateway.calls.contains("listFiles:/documents:c1"), gateway.calls.toString())
    }
}
