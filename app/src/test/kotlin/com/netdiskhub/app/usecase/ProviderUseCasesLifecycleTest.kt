package com.netdiskhub.app.usecase

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 会话句柄的生命周期。
 *
 * 这些用例不调用任何 Rust 接口：句柄不存在时在 Kotlin 侧就被拦下，
 * 因此不需要 cdylib，也不会产生任何网络请求。
 *
 * 依赖 testOptions.unitTests.isReturnDefaultValues = true：
 * android.os.Looper 在宿主机 JVM 上没有实现，该开关让它返回默认值 null，
 * 于是 [ProviderUseCases] 判定「不在主线程」而放行，正好是本测试要的路径。
 */
@DisplayName("ProviderUseCases 的会话生命周期")
class ProviderUseCasesLifecycleTest {

    @Test
    fun unknownHandleFailsWithInvalidSession() {
        val useCases = ProviderUseCases()
        try {
            val result = useCases.closeSession(SessionHandle("kh-999", "mock-alpha"))
            assertNull(result.valueOrNull())
            val error = result.errorOrNull()
            assertNotNull(error)
            assertEquals(ErrorKind.INVALID_SESSION, error!!.kind)
        } finally {
            useCases.close()
        }
    }

    @Test
    fun handleFromAnotherInstanceIsRejected() {
        val first = ProviderUseCases()
        val second = ProviderUseCases()
        try {
            val result = second.closeSession(SessionHandle("kh-1", "mock-alpha"))
            assertEquals(ErrorKind.INVALID_SESSION, result.errorOrNull()!!.kind)
        } finally {
            first.close()
            second.close()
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
        assertEquals(ErrorKind.INVALID_SESSION, result.errorOrNull()!!.kind)
    }

    @Test
    fun requestOnUnknownHandleIsRejectedBeforeTouchingRust() {
        val useCases = ProviderUseCases()
        try {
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
                assertEquals(ErrorKind.INVALID_SESSION, result.errorOrNull()!!.kind)
            }
        } finally {
            useCases.close()
        }
    }

    @Test
    fun handleToStringDoesNotLeakSecret() {
        val handle = SessionHandle("kh-7", "mock-beta")
        assertEquals("SessionHandle(handleId=kh-7, providerId=mock-beta)", handle.toString())
    }
}
