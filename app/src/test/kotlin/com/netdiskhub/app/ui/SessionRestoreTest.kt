package com.netdiskhub.app.ui

import com.netdiskhub.app.data.SessionStore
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
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** 内存里的会话存储；记录每次调用，用来验证「什么时候存、什么时候删」。 */
internal class FakeSessionStore(var blob: ByteArray? = null) : SessionStore {

    val calls: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())

    /** 让 save 假装失败（磁盘满 / Keystore 不可用）。 */
    var failSave: Boolean = false

    /** 留给断言：save 收到的字节被清零前拷贝一份。 */
    var lastSaved: ByteArray? = null

    override fun save(providerId: String, blob: ByteArray): Boolean {
        calls += "save:" + blob.size
        if (failSave) {
            return false
        }
        lastSaved = blob.copyOf()
        this.blob = blob.copyOf()
        return true
    }

    override fun exists(providerId: String): Boolean {
        calls += "exists"
        return blob != null
    }

    override fun load(providerId: String): ByteArray? {
        calls += "load"
        return blob?.copyOf()
    }

    override fun clear(providerId: String) {
        calls += "clear"
        blob = null
    }
}

/** 恢复请求会卡住，直到测试放行：用来构造「恢复中用户点了退出」。 */
private class BlockingRestoreGateway(
    private val entered: CountDownLatch,
    private val release: CountDownLatch,
) : FakeGateway() {
    override fun restoreSession(providerId: String, secret: ByteArray): UseCaseResult<SessionHandle> {
        calls += "restoreSession:" + secret.size
        entered.countDown()
        release.await(10, TimeUnit.SECONDS)
        return UseCaseResult.Success(SessionHandle("kh-restored", PROVIDER_ID))
    }
}

/**
 * 会话持久化（任务 B / ADR-007）的状态机行为。
 *
 * 全部在宿主机 JVM 上跑：网关是假实现，存储也是内存假实现，
 * 因此既不加载 cdylib，也不碰真实 Keystore 与网络。
 */
@DisplayName("会话持久化")
class SessionRestoreTest {

    private fun withController(
        store: FakeSessionStore = FakeSessionStore(),
        gateway: FakeGateway = FakeGateway(),
        block: (AppController, FakeGateway, FakeSessionStore) -> Unit,
    ) {
        val workers = Executors.newSingleThreadExecutor()
        val temp = File(System.getProperty("java.io.tmpdir"), "netdiskhub-restore-test-" + System.nanoTime())
        temp.mkdirs()
        val controller = AppController(gateway, workers, temp, sessionStore = store)
        try {
            block(controller, gateway, store)
        } finally {
            controller.close()
            workers.shutdown()
        }
    }

    @Test
    fun savedSessionIsRestoredOnStartupAndLoadsTheFirstDirectory() {
        val store = FakeSessionStore(byteArrayOf(1, 2, 3))
        withController(store) { controller, gateway, _ ->
            controller.restoreNow()
            controller.awaitIdle()
            val state = controller.state()
            assertTrue(state.loggedIn)
            assertFalse(state.restoringSession)
            assertNull(state.restoreError)
            assertTrue(gateway.calls.contains("restoreSession:3"), gateway.calls.toString())
            assertTrue(
                gateway.calls.any { it.startsWith("listFiles:/") },
                "恢复后必须走正常首屏目录加载：" + gateway.calls,
            )
            // 恢复不该再走一次账号密码登录。
            assertFalse(gateway.calls.contains("openSession"), gateway.calls.toString())
        }
    }

    @Test
    fun restoreRunsOnlyOnceEvenIfCalledRepeatedly() {
        val store = FakeSessionStore(byteArrayOf(9))
        withController(store) { controller, gateway, _ ->
            controller.restoreNow()
            controller.awaitIdle()
            controller.restoreNow()
            controller.restoreNow()
            controller.awaitIdle()
            assertEquals(1, gateway.calls.count { it.startsWith("restoreSession") }, gateway.calls.toString())
        }
    }

    @Test
    fun withoutASavedSessionNothingHappens() {
        val store = FakeSessionStore(null)
        withController(store) { controller, gateway, _ ->
            controller.restoreNow()
            controller.awaitIdle()
            assertFalse(controller.state().loggedIn)
            assertFalse(controller.state().restoringSession)
            assertTrue(store.calls.contains("exists"), store.calls.toString())
            // 没有会话时连解密都不该做。
            assertFalse(store.calls.contains("load"), store.calls.toString())
            assertFalse(gateway.calls.any { it.startsWith("restoreSession") }, gateway.calls.toString())
        }
    }

    @Test
    fun networkFailureKeepsTheSavedSessionAndAllowsRetry() {
        val store = FakeSessionStore(byteArrayOf(5))
        val gateway = FakeGateway().apply { nextRestore = failure(ErrorKind.NETWORK) }
        withController(store, gateway) { controller, gateway2, store2 ->
            controller.restoreNow()
            controller.awaitIdle()
            val state = controller.state()
            assertFalse(state.loggedIn)
            assertFalse(state.restoringSession)
            assertNotNull(state.restoreError)
            // 网络失败绝不允许删掉本地会话。
            assertFalse(store2.calls.contains("clear"), store2.calls.toString())
            assertNotNull(store2.blob, "网络失败后加密会话必须保留")

            gateway2.nextRestore = UseCaseResult.Success(SessionHandle("kh-back", FakeGateway.PROVIDER_ID))
            controller.retryRestore()
            controller.awaitIdle()
            assertTrue(controller.state().loggedIn)
            assertNull(controller.state().restoreError)
        }
    }

    @Test
    fun revokedCredentialsClearTheSavedSession() {
        val store = FakeSessionStore(byteArrayOf(8))
        val gateway = FakeGateway().apply { nextRestore = failure(ErrorKind.AUTH_FAILED) }
        withController(store, gateway) { controller, _, store2 ->
            controller.restoreNow()
            controller.awaitIdle()
            assertTrue(store2.calls.contains("clear"), store2.calls.toString())
            assertNull(store2.blob)
            // 失败要留在登录页，不能弹完就吞掉。
            assertNotNull(controller.state().restoreError)
        }
    }

    @Test
    fun invalidSessionClearsTheSavedSession() {
        val store = FakeSessionStore(byteArrayOf(8))
        val gateway = FakeGateway().apply { nextRestore = failure(ErrorKind.INVALID_SESSION) }
        withController(store, gateway) { controller, _, store2 ->
            controller.restoreNow()
            controller.awaitIdle()
            assertTrue(store2.calls.contains("clear"), store2.calls.toString())
        }
    }

    @Test
    fun nonAuthFailuresKeepTheSavedSession() {
        // 只有 AUTH_FAILED / INVALID_SESSION 才清本地数据；其余错误都不能一刀切删掉，
        // 否则一次参数异常或限流就会让「自动恢复」变成「每次都要重输密码」。
        for (kind in listOf(ErrorKind.INVALID_ARGUMENT, ErrorKind.NETWORK, ErrorKind.RATE_LIMITED)) {
            val store = FakeSessionStore(byteArrayOf(1))
            val gateway = FakeGateway().apply { nextRestore = failure(kind) }
            withController(store, gateway) { controller, _, store2 ->
                controller.restoreNow()
                controller.awaitIdle()
                assertFalse(
                    store2.calls.contains("clear"),
                    kind.name + " 不得清除本地会话：" + store2.calls,
                )
                assertNotNull(store2.blob, kind.name + " 之后必须保留加密会话")
            }
        }
    }

    @Test
    fun loginSuccessSavesTheSession() {
        val store = FakeSessionStore(null)
        withController(store) { controller, gateway, _ ->
            controller.onAccountChanged("me@example.test")
            controller.onPasswordChanged("secret")
            controller.login()
            controller.awaitIdle()
            assertTrue(controller.state().loggedIn)
            assertTrue(gateway.calls.contains("resumeBlob"), gateway.calls.toString())
            assertTrue(store.calls.any { it.startsWith("save:") }, store.calls.toString())
            assertNotNull(store.blob)
        }
    }

    @Test
    fun failedSaveIsReportedInsteadOfPretended() {
        val store = FakeSessionStore(null).apply { failSave = true }
        withController(store) { controller, _, _ ->
            controller.onAccountChanged("me@example.test")
            controller.onPasswordChanged("secret")
            controller.login()
            controller.awaitIdle()
            val state = controller.state()
            // 登录本身成功，但必须明确告诉用户「下次还要重新登录」。
            assertTrue(state.loggedIn)
            assertNotNull(state.notice)
            assertEquals(AppController.NOT_SAVED, state.notice?.text)
        }
    }

    @Test
    fun logoutClearsTheSavedSession() {
        val store = FakeSessionStore(byteArrayOf(1, 2))
        withController(store) { controller, _, store2 ->
            controller.restoreNow()
            controller.awaitIdle()
            assertTrue(controller.state().loggedIn)
            controller.logout()
            controller.awaitIdle()
            assertTrue(store2.calls.contains("clear"), store2.calls.toString())
            assertNull(store2.blob)
            assertFalse(controller.state().loggedIn)
        }
    }

    @Test
    fun loggingOutDuringRestoreDiscardsTheLateResult() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val gateway = BlockingRestoreGateway(entered, release)
        val store = FakeSessionStore(byteArrayOf(4))
        withController(store, gateway) { controller, gateway2, _ ->
            controller.restoreNow()
            assertTrue(entered.await(10, TimeUnit.SECONDS), "恢复请求没有开始")
            // 用户在恢复还没返回时点了退出。
            controller.logout()
            release.countDown()
            controller.awaitIdle()
            assertFalse(controller.state().loggedIn, "退出后后台恢复不得把用户拉回已登录状态")
            // 迟到的会话必须被关掉，不能悄悄留着（否则 Rust 侧还握着一份凭据）。
            assertTrue(gateway2.calls.contains("closeSession"), gateway2.calls.toString())
            // 也不能把凭据重新写回去。
            assertFalse(gateway2.calls.count { it.startsWith("save:") } > 0, gateway2.calls.toString())
        }
    }
}

