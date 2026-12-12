package com.netdiskhub.app.ui

import com.netdiskhub.app.usecase.ErrorKind
import com.netdiskhub.app.usecase.SessionHandle
import com.netdiskhub.app.usecase.UseCaseResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 登录 / 浏览 / 下载的状态机行为。
 *
 * 全部跑在宿主机 JVM 上，网关是 [FakeGateway]，因此既不会加载 cdylib，
 * 也不可能发出任何真实网络请求。
 */
@DisplayName("T-202 应用状态机")
class AppControllerTest {

    private fun controller(gateway: FakeGateway): Pair<AppController, java.util.concurrent.ExecutorService> {
        val workers = Executors.newSingleThreadExecutor()
        val temp = File(System.getProperty("java.io.tmpdir"), "netdiskhub-ui-test-" + System.nanoTime())
        temp.mkdirs()
        return AppController(gateway, workers, temp) to workers
    }

    private fun withController(block: (AppController, FakeGateway) -> Unit) {
        val gateway = FakeGateway()
        val (controller, workers) = controller(gateway)
        try {
            block(controller, gateway)
        } finally {
            controller.close()
            workers.shutdown()
        }
    }

    @Test
    fun freshStateShowsTheLoginScreenAndSendsNothing() = withController { controller, gateway ->
        val state = controller.state()
        assertFalse(state.loggedIn)
        assertTrue(state.account.isEmpty())
        assertTrue(state.password.isEmpty())
        assertNull(state.loginError)
        controller.awaitIdle()
        assertTrue(gateway.calls.isEmpty(), gateway.calls.toString())
    }

    @Test
    fun blankAccountAndPasswordAreRejectedBeforeAnyRequest() = withController { controller, gateway ->
        controller.login()
        var state = controller.state()
        assertEquals(ACCOUNT_REQUIRED, state.accountError)
        assertEquals(PASSWORD_REQUIRED, state.passwordError)
        controller.awaitIdle()
        assertTrue(gateway.calls.isEmpty(), gateway.calls.toString())
        assertFalse(state.loginInProgress)

        controller.onAccountChanged("me@example.test")
        controller.login()
        state = controller.state()
        assertNull(state.accountError)
        assertEquals(PASSWORD_REQUIRED, state.passwordError)
        controller.awaitIdle()
        assertTrue(gateway.calls.isEmpty(), gateway.calls.toString())
    }

    /**
     * 重复点击只发一次登录。
     *
     * 用闩把第一次登录卡在后台线程里，再补两次点击，这样断言不依赖线程调度速度；
     * 早期版本直接 login() 后立刻读 loginInProgress，在慢机器上会因为后台线程已经跑完而假失败。
     */
    @Test
    fun repeatedClicksWhileLoggingInAreIgnored() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val gateway = object : FakeGateway() {
            override fun openSession(
                providerId: String,
                auth: com.netdiskhub.core.AuthInput,
            ): UseCaseResult<SessionHandle> {
                entered.countDown()
                release.await(10, TimeUnit.SECONDS)
                return super.openSession(providerId, auth)
            }
        }
        val workers = Executors.newSingleThreadExecutor()
        val temp = File(System.getProperty("java.io.tmpdir"), "netdiskhub-ui-test-" + System.nanoTime())
        temp.mkdirs()
        val controller = AppController(gateway, workers, temp)
        try {
            controller.onAccountChanged("me@example.test")
            controller.onPasswordChanged("secret")
            controller.login()
            assertTrue(entered.await(10, TimeUnit.SECONDS), "首次登录没有进入后台线程")
            assertTrue(controller.state().loginInProgress)
            controller.login()
            controller.login()
            release.countDown()
            controller.awaitIdle()
            assertEquals(1, gateway.calls.count { it == "openSession" }, gateway.calls.toString())
        } finally {
            release.countDown()
            controller.close()
            workers.shutdown()
        }
    }

    @Test
    fun successfulLoginKeepsTheSessionAndClearsThePassword() = withController { controller, _ ->
        login(controller)
        val state = controller.state()
        assertTrue(state.loggedIn)
        assertEquals("坚果云", state.providerName)
        assertTrue(state.password.isEmpty())
        assertFalse(state.loginInProgress)
        assertNull(state.loginError)
    }

    @Test
    fun successfulLoginLoadsTheRootDirectoryAutomatically() = withController { controller, gateway ->
        gateway.pages["/|"] = UseCaseResult.Success(
            com.netdiskhub.app.usecase.FilePage(
                listOf(remoteFile("documents", "/documents", isDirectory = true)),
                null,
                false,
            ),
        )
        login(controller)
        val state = controller.state()
        assertEquals(ROOT_PATH, state.currentPath)
        assertEquals(1, state.entries.size)
        assertTrue(state.entries[0].isDirectory)
        assertTrue(gateway.calls.contains("listFiles:/:-"), gateway.calls.toString())
    }

    @Test
    fun failedLoginShowsAMappedMessageAndClearsThePassword() = withController { controller, gateway ->
        gateway.nextLogin = failure(ErrorKind.AUTH_FAILED)
        login(controller)
        val state = controller.state()
        assertFalse(state.loggedIn)
        assertEquals(messageFor(ErrorKind.AUTH_FAILED, ""), state.loginError)
        assertTrue(state.password.isEmpty())
        assertFalse(state.loginInProgress)
    }

    @Test
    fun humanVerificationOpensTheChallengePanelWithoutBypass() = withController { controller, gateway ->
        gateway.nextLogin = failure(ErrorKind.HUMAN_VERIFICATION_REQUIRED)
        login(controller)
        val state = controller.state()
        assertFalse(state.loggedIn)
        // 需要人机验证不是「登录失败」：界面弹验证窗口，而不是直接丢掉这次尝试。
        assertTrue(state.verificationVisible)
        assertNull(state.loginError)
        assertTrue(state.password.isEmpty())
    }

    @Test
    fun challengeResultResumesTheSameLogin() = withController { controller, gateway ->
        gateway.nextLogin = failure(ErrorKind.HUMAN_VERIFICATION_REQUIRED)
        login(controller)
        gateway.nextChallengeLogin = UseCaseResult.Success(SessionHandle("kh-challenge", FakeGateway.PROVIDER_ID))
        controller.onVerificationSucceeded("t-1", "r-1")
        controller.awaitIdle()
        val state = controller.state()
        assertTrue(state.loggedIn)
        assertFalse(state.verificationVisible)
        assertTrue(gateway.calls.any { it.startsWith("openSessionWithChallenge") }, gateway.calls.toString())
    }

    @Test
    fun dismissingTheChallengeDoesNotRetryTheLogin() = withController { controller, gateway ->
        gateway.nextLogin = failure(ErrorKind.HUMAN_VERIFICATION_REQUIRED)
        login(controller)
        val before = gateway.calls.count { it == "openSession" }
        controller.onVerificationDismissed()
        controller.awaitIdle()
        val state = controller.state()
        assertFalse(state.verificationVisible)
        assertFalse(state.loggedIn)
        assertEquals(before, gateway.calls.count { it == "openSession" })
    }

    @Test
    fun challengeWithoutAPendingLoginIsIgnored() = withController { controller, gateway ->
        controller.onVerificationSucceeded("t", "r")
        controller.awaitIdle()
        assertTrue(gateway.calls.none { it.startsWith("openSessionWithChallenge") }, gateway.calls.toString())
    }

    @Test
    fun enteringAndLeavingDirectoriesKeepsProviderPathsVerbatim() = withController { controller, gateway ->
        gateway.pages["/|"] = UseCaseResult.Success(
            com.netdiskhub.app.usecase.FilePage(listOf(remoteFile("docs", "/docs", true)), null, false),
        )
        login(controller)
        controller.enter(controller.state().entries[0])
        controller.awaitIdle()
        assertEquals("/docs", controller.state().currentPath)
        assertTrue(controller.state().canGoUp)

        controller.up()
        controller.awaitIdle()
        assertEquals("/", controller.state().currentPath)
        assertFalse(controller.state().canGoUp)
    }

    /**
     * 空间内刷新按第一页重新取。
     *
     * FakeGateway 没有空间概念，登录后自动进入它的根目录（T-208），
     * 这里测的正是「刷新当前目录」这条原语义；虚拟根下的刷新由
     * AppNavigationTest.refreshAtTheHubRootReloadsTheSpaces 覆盖。
     */
    @Test
    fun refreshReloadsTheCurrentDirectoryFromTheFirstPage() = withController { controller, gateway ->
        login(controller)
        val before = gateway.calls.count { it == "listFiles:/:-" }
        controller.refresh()
        controller.awaitIdle()
        assertEquals(before + 1, gateway.calls.count { it == "listFiles:/:-" })
    }

    @Test
    fun pagingKeepsTheCursorAndAppendsEntries() = withController { controller, gateway ->
        gateway.pages["/|"] = UseCaseResult.Success(
            com.netdiskhub.app.usecase.FilePage(listOf(remoteFile("a.txt", "/a.txt", size = 5)), "c1", true),
        )
        gateway.pages["/|c1"] = UseCaseResult.Success(
            com.netdiskhub.app.usecase.FilePage(listOf(remoteFile("b.txt", "/b.txt", size = 7)), null, false),
        )
        login(controller)
        var state = controller.state()
        assertEquals("c1", state.nextCursor)
        assertTrue(state.hasMore)

        controller.loadMore()
        controller.awaitIdle()
        state = controller.state()
        assertEquals(listOf("a.txt", "b.txt"), state.entries.map { it.name })
        assertNull(state.nextCursor)
        assertFalse(state.hasMore)
    }

    @Test
    fun emptyDirectoryIsAStateNotAnError() = withController { controller, _ ->
        login(controller)
        val state = controller.state()
        assertTrue(state.entries.isEmpty())
        assertNull(state.listError)
        assertFalse(state.listLoading)
    }

    @Test
    fun directoryFailureIsSurfacedAsAMappedMessage() = withController { controller, gateway ->
        gateway.pages["/|"] = failure(ErrorKind.NETWORK)
        login(controller)
        val state = controller.state()
        assertNotNull(state.listError)
        assertEquals(messageFor(ErrorKind.NETWORK, ""), state.listError)
        assertFalse(state.listLoading)
    }

    @Test
    fun downloadCopiesTheTempFileIntoTheSaveTarget() = withController { controller, gateway ->
        gateway.pages["/|"] = UseCaseResult.Success(
            com.netdiskhub.app.usecase.FilePage(listOf(remoteFile("readme.md", "/readme.md", size = 4)), null, false),
        )
        gateway.downloadBytes = "data".toByteArray()
        login(controller)
        val sink = MemoryTarget()
        controller.download(controller.state().entries[0], sink)
        controller.awaitIdle()

        val state = controller.state()
        assertNull(state.downloadingPath)
        assertNotNull(state.notice)
        assertFalse(state.notice!!.isError)
        assertEquals("data", String(sink.bytes()))
    }

    @Test
    fun downloadFailureIsReportedAndLeavesNoNoticeOfSuccess() = withController { controller, gateway ->
        gateway.pages["/|"] = UseCaseResult.Success(
            com.netdiskhub.app.usecase.FilePage(listOf(remoteFile("readme.md", "/readme.md", size = 4)), null, false),
        )
        gateway.nextDownload = failure(ErrorKind.NETWORK)
        login(controller)
        controller.download(controller.state().entries[0], MemoryTarget())
        controller.awaitIdle()

        val notice = controller.state().notice
        assertNotNull(notice)
        assertTrue(notice!!.isError)
        assertEquals(messageFor(ErrorKind.NETWORK, ""), notice.text)
    }

    @Test
    fun copyFailureIsReportedSeparately() = withController { controller, gateway ->
        gateway.pages["/|"] = UseCaseResult.Success(
            com.netdiskhub.app.usecase.FilePage(listOf(remoteFile("readme.md", "/readme.md", size = 4)), null, false),
        )
        gateway.downloadBytes = "data".toByteArray()
        login(controller)
        controller.download(controller.state().entries[0], ThrowingTarget())
        controller.awaitIdle()

        val notice = controller.state().notice
        assertNotNull(notice)
        assertTrue(notice!!.isError)
        assertTrue(notice.text.startsWith(AppController.SAVE_COPY_FAILED), notice.text)
    }

    @Test
    fun missingSaveTargetIsReportedInsteadOfCrashing() = withController { controller, gateway ->
        gateway.pages["/|"] = UseCaseResult.Success(
            com.netdiskhub.app.usecase.FilePage(listOf(remoteFile("readme.md", "/readme.md", size = 4)), null, false),
        )
        login(controller)
        controller.download(controller.state().entries[0], SaveTarget { null })
        controller.awaitIdle()

        val notice = controller.state().notice
        assertNotNull(notice)
        assertEquals(AppController.SAVE_TARGET_UNAVAILABLE, notice!!.text)
    }

    @Test
    fun logoutClosesTheSessionAndReturnsToTheLoginScreen() = withController { controller, gateway ->
        login(controller)
        controller.logout()
        controller.awaitIdle()
        assertTrue(gateway.calls.contains("closeSession"))
        val state = controller.state()
        assertFalse(state.loggedIn)
        assertTrue(state.entries.isEmpty())
        assertEquals(ROOT_PATH, state.currentPath)
    }

    @Test
    fun closeReleasesTheSessionAndTheGateway() = withController { controller, gateway ->
        login(controller)
        controller.close()
        controller.awaitIdle()
        assertTrue(gateway.calls.contains("closeSession"))
        assertTrue(gateway.closed)
    }

    @Test
    fun blockingCallsRanOffTheCallingThread() {
        val caller = Thread.currentThread().name
        var seen: String? = null
        val probe = object : FakeGateway() {
            override fun openSession(
                providerId: String,
                auth: com.netdiskhub.core.AuthInput,
            ): UseCaseResult<SessionHandle> {
                seen = Thread.currentThread().name
                return super.openSession(providerId, auth)
            }
        }
        val temp = File(System.getProperty("java.io.tmpdir"), "netdiskhub-thread-test-" + System.nanoTime())
        temp.mkdirs()
        val workers = Executors.newSingleThreadExecutor()
        val ctrl = AppController(probe, workers, temp)
        try {
            ctrl.onAccountChanged("me@example.test")
            ctrl.onPasswordChanged("secret")
            ctrl.login()
            ctrl.awaitIdle()
            assertNotNull(seen)
            assertTrue(seen != caller)
        } finally {
            ctrl.close()
            workers.shutdown()
        }
    }

    /**
     * 没有会话时刷新不发请求，并把原因写进 listError。
     *
     * 登录前停在虚拟根目录：虚拟根与空间内的刷新都必须给出可读的失败原因，
     * 不能静默返回让界面停在一个没有解释的空列表上。
     */
    @Test
    fun listingWithoutASessionFailsInsteadOfCallingTheGateway() = withController { controller, gateway ->
        controller.refresh()
        controller.awaitIdle()
        assertFalse(gateway.calls.any { it.startsWith("listFiles") }, gateway.calls.toString())
        assertEquals(messageFor(ErrorKind.INVALID_SESSION, ""), controller.state().listError)
    }

    @Test
    fun spacesAreLoadedAfterLoginWithoutBlockingTheListing() = withController { controller, gateway ->
        gateway.spaces = listOf(
            com.netdiskhub.app.usecase.SpaceView("space-0", "我的坚果云", true),
            com.netdiskhub.app.usecase.SpaceView("space-1", "团队", false),
        )
        gateway.pages["/|"] = UseCaseResult.Success(com.netdiskhub.app.usecase.FilePage(emptyList(), null, false))
        login(controller)
        val state = controller.state()
        assertEquals(2, state.spaces.size)
        assertEquals("space-0", state.currentSpaceId)
    }

    @Test
    fun spaceListingFailureDoesNotBlockTheDirectory() = withController { controller, gateway ->
        gateway.nextSpaces = UseCaseResult.Failure(
            com.netdiskhub.app.usecase.UseCaseError(ErrorKind.UNSUPPORTED, ""),
        )
        login(controller)
        val state = controller.state()
        assertTrue(state.spaces.isEmpty())
        assertNull(state.currentSpaceId)
        assertTrue(state.loggedIn)
    }

    @Test
    fun selectingASpaceReloadsTheRootDirectory() = withController { controller, gateway ->
        gateway.spaces = listOf(
            com.netdiskhub.app.usecase.SpaceView("space-0", "我的坚果云", true),
            com.netdiskhub.app.usecase.SpaceView("space-1", "团队", false),
        )
        login(controller)
        controller.selectSpace("space-1")
        controller.awaitIdle()
        val state = controller.state()
        assertEquals("space-1", state.currentSpaceId)
        assertEquals(listOf("/"), state.trail)
        assertTrue(gateway.calls.contains("selectSpace:space-1"), gateway.calls.toString())
    }

    /**
     * 点已经选中的空间：不重复切 sandbox，但必须真的进入它。
     *
     * 登录后 currentSpaceId 就是默认空间，若这里直接 return，用户点自己那个空间
     * 会「点了没反应」——T-208 打回条件 1、2 正是这种形态。
     */
    @Test
    fun selectingTheCurrentSpaceDoesNothing() = withController { controller, gateway ->
        gateway.spaces = listOf(
            com.netdiskhub.app.usecase.SpaceView("space-0", "我的坚果云", true),
        )
        login(controller)
        gateway.calls.clear()
        controller.selectSpace("space-0")
        controller.awaitIdle()
        assertTrue(gateway.calls.none { it.startsWith("selectSpace") }, gateway.calls.toString())
        assertEquals(NavState.SpaceRoot("space-0"), controller.state().nav)
        assertTrue(gateway.calls.contains("listFiles:/:-"), gateway.calls.toString())
    }

    @Test
    fun failedSpaceSelectionKeepsTheCurrentSpace() = withController { controller, gateway ->
        gateway.spaces = listOf(
            com.netdiskhub.app.usecase.SpaceView("space-0", "我的坚果云", true),
            com.netdiskhub.app.usecase.SpaceView("space-1", "团队", false),
        )
        gateway.nextSelectSpace = UseCaseResult.Failure(
            com.netdiskhub.app.usecase.UseCaseError(ErrorKind.NOT_FOUND, ""),
        )
        login(controller)
        controller.selectSpace("space-1")
        controller.awaitIdle()
        val state = controller.state()
        assertEquals("space-0", state.currentSpaceId)
        // 「进入这个空间」没走成，是导航失败，不是某个目录加载失败：提示不能混用。
        assertNotNull(state.navError)
        assertEquals(NavState.HubRoot, state.nav)
    }

    @Test
    fun searchingFiltersLocallyWithoutAnyRequest() = withController { controller, gateway ->
        gateway.pages["/|"] = UseCaseResult.Success(
            com.netdiskhub.app.usecase.FilePage(
                listOf(
                    remoteFile("report.pdf", "/report.pdf"),
                    remoteFile("notes.txt", "/notes.txt"),
                ),
                null,
                false,
            ),
        )
        login(controller)
        val before = gateway.calls.size
        controller.onQueryChanged("rep")
        controller.awaitIdle()
        val state = controller.state()
        assertEquals(2, state.entries.size)
        assertEquals(1, state.visibleEntries.size)
        assertEquals("report.pdf", state.visibleEntries.first().name)
        assertTrue(state.searching)
        assertEquals(before, gateway.calls.size, gateway.calls.toString())
    }

    @Test
    fun clearingTheQueryRestoresEveryEntry() = withController { controller, gateway ->
        gateway.pages["/|"] = UseCaseResult.Success(
            com.netdiskhub.app.usecase.FilePage(listOf(remoteFile("a.pdf", "/a.pdf")), null, false),
        )
        login(controller)
        controller.onQueryChanged("zzz")
        assertTrue(controller.state().visibleEntries.isEmpty())
        controller.clearQuery()
        val state = controller.state()
        assertEquals("", state.query)
        assertEquals(1, state.visibleEntries.size)
        assertFalse(state.searching)
    }

    @Test
    fun sortingByTheSameOptionFlipsTheDirection() = withController { controller, _ ->
        controller.sortBy(SortOption.NAME)
        assertFalse(controller.state().sortAscending)
        controller.sortBy(SortOption.NAME)
        assertTrue(controller.state().sortAscending)
    }

    @Test
    fun sortingByAnotherOptionStartsAscending() = withController { controller, _ ->
        controller.sortBy(SortOption.NAME)
        controller.sortBy(SortOption.SIZE)
        val state = controller.state()
        assertEquals(SortOption.SIZE, state.sortOption)
        assertTrue(state.sortAscending)
    }

    @Test
    fun breadcrumbJumpReturnsToAnEarlierLevel() = withController { controller, gateway ->
        gateway.pages["/|"] = UseCaseResult.Success(
            com.netdiskhub.app.usecase.FilePage(listOf(remoteFile("documents", "/documents", isDirectory = true)), null, false),
        )
        login(controller)
        controller.enter(entry("documents", "/documents", isDirectory = true))
        controller.awaitIdle()
        assertEquals(listOf("/", "/documents"), controller.state().trail)
        controller.jumpTo(0)
        controller.awaitIdle()
        assertEquals(listOf("/"), controller.state().trail)
        assertEquals("/", controller.state().currentPath)
    }

    @Test
    fun breadcrumbJumpToTheCurrentLevelDoesNotReload() = withController { controller, _ ->
        login(controller)
        val before = controller.state().trail
        controller.jumpTo(before.lastIndex)
        controller.awaitIdle()
        assertEquals(before, controller.state().trail)
    }

    private fun login(controller: AppController) {
        controller.onAccountChanged("me@example.test")
        controller.onPasswordChanged("secret")
        controller.login()
        controller.awaitIdle()
    }

    private class MemoryTarget : SaveTarget {
        private val buffer = ByteArrayOutputStream()
        fun bytes(): ByteArray = buffer.toByteArray()
        override fun openOutputStream(): OutputStream = buffer
    }

    private class ThrowingTarget : SaveTarget {
        override fun openOutputStream(): OutputStream = object : OutputStream() {
            override fun write(b: Int) = throw IOException("disk is full")
        }
    }
}
