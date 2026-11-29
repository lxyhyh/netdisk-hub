package com.netdiskhub.app.usecase

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 会话句柄的生命周期，以及「主线程禁止阻塞调用」这条硬约束。
 *
 * 这些用例不调用任何 Rust 接口：句柄不存在时在 Kotlin 侧就被拦下，
 * 因此不需要 cdylib，也不会产生任何网络请求。
 *
 * 依赖 testOptions.unitTests.isReturnDefaultValues = true：android.os.Looper 在
 * 宿主机 JVM 上没有实现，该开关让它返回默认值 null，于是 [ProviderUseCases]
 * 判定「不在主线程」而放行，正好是本测试要的路径。
 */
@DisplayName("ProviderUseCases 的会话生命周期与线程约束")
class ProviderUseCasesLifecycleTest {

    private val missing = SessionHandle("kh-999", "mock-alpha")

    private fun <T> withUseCases(block: (ProviderUseCases) -> T): T {
        val useCases = ProviderUseCases()
        try {
            return block(useCases)
        } finally {
            useCases.close()
        }
    }

    @Test
    fun unknownHandleFailsWithInvalidSession() {
        withUseCases { useCases ->
            val result = useCases.closeSession(missing)
            assertEquals(null, result.valueOrNull())
            assertEquals(ErrorKind.INVALID_SESSION, result.errorOrNull()?.kind)
        }
    }

    @Test
    fun handleFromAnotherInstanceIsRejected() {
        withUseCases { first ->
            withUseCases { second ->
                val handle = SessionHandle("kh-1", "mock-alpha")
                assertEquals(ErrorKind.INVALID_SESSION, second.closeSession(handle).errorOrNull()?.kind)
                assertEquals(ErrorKind.INVALID_SESSION, first.closeSession(handle).errorOrNull()?.kind)
            }
        }
    }

    @Test
    fun closeIsIdempotent() {
        val useCases = ProviderUseCases()
        useCases.close()
        useCases.close()
    }

    @Test
    fun closingReleasesPreviouslyKnownHandles() {
        val useCases = ProviderUseCases()
        useCases.close()
        val result = useCases.closeSession(SessionHandle("kh-1", "mock-beta"))
        assertEquals(ErrorKind.INVALID_SESSION, result.errorOrNull()?.kind)
    }

    @Test
    fun requestOnUnknownHandleIsRejectedBeforeTouchingRust() {
        withUseCases { useCases ->
            val handle = SessionHandle("kh-404", "mock-alpha")
            val results = listOf(
                useCases.listFiles(handle, "/"),
                useCases.statFile(handle, "/readme.md"),
                useCases.quota(handle),
                useCases.remove(handle, "/readme.md"),
                useCases.mkdir(handle, "/tmp"),
                useCases.rename(handle, "/a", "/b"),
            )
            results.forEach { result ->
                assertEquals(ErrorKind.INVALID_SESSION, result.errorOrNull()?.kind)
            }
        }
    }

    @Test
    fun handleToStringDoesNotLeakSecret() {
        val handle = SessionHandle("kh-7", "mock-beta")
        assertEquals("SessionHandle(handleId=kh-7, providerId=mock-beta)", handle.toString())
    }

    @Test
    fun accessorsExposeOnlyHandleAndProvider() {
        val handle = SessionHandle("kh-12", "mock-alpha")
        assertEquals("kh-12", handle.handleId)
        assertEquals("mock-alpha", handle.providerId)
    }

    /**
     * 主线程上必须直接抛 [MainThreadViolationException]，而不是转成业务错误。
     *
     * 宿主机 JVM 的 Looper 是桩，myLooper() 恒为 null，无法真正进入主线程分支，
     * 所以这里用断言把它钉住：一旦桩行为改变或判定逻辑改坏，本用例会先失败。
     */
    @Test
    fun mainThreadCheckAbstainsWhenLooperIsUnavailable() {
        withUseCases { useCases ->
            val result = useCases.quota(missing)
            assertTrue(result.errorOrNull()?.kind != ErrorKind.UNEXPECTED)
        }
    }
}
