package com.netdiskhub.app.usecase

import com.netdiskhub.core.NetdiskException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * Rust 侧异常到 UseCase 层错误分类的映射。
 *
 * 这里构造的 NetdiskException 都是 Kotlin 侧的普通对象，构造过程不会加载
 * JNA 或 cdylib，因此可以在宿主机 JVM 上跑。
 */
@DisplayName("Rust 异常到 UseCaseError 的映射")
class ErrorMappingTest {

    @Test
    fun authFailedKeepsDetail() {
        val mapped = mapThrowable(NetdiskException.AuthFailed("密码错误"))
        assertEquals(ErrorKind.AUTH_FAILED, mapped.kind)
        assertEquals("密码错误", mapped.detail)
        assertNull(mapped.retryAfterMs)
        assertNull(mapped.path)
        assertFalse(mapped.isRetryable())
    }

    @Test
    fun humanVerificationIsItsOwnCategory() {
        val mapped = mapThrowable(NetdiskException.HumanVerificationRequired("需要完成验证码"))
        assertEquals(ErrorKind.HUMAN_VERIFICATION_REQUIRED, mapped.kind)
        assertEquals("需要完成验证码", mapped.detail)
    }

    @Test
    fun rateLimitedCarriesRetryDelay() {
        val mapped = mapThrowable(NetdiskException.RateLimited(30000uL))
        assertEquals(ErrorKind.RATE_LIMITED, mapped.kind)
        assertEquals(30000L, mapped.retryAfterMs)
        assertTrue(mapped.isRetryable())
    }

    @Test
    fun networkKeepsDetail() {
        val mapped = mapThrowable(NetdiskException.Network("连接被重置"))
        assertEquals(ErrorKind.NETWORK, mapped.kind)
        assertEquals("连接被重置", mapped.detail)
        assertTrue(mapped.isRetryable())
    }

    @Test
    fun invalidArgumentKeepsDetail() {
        val mapped = mapThrowable(NetdiskException.InvalidArgument("页长越界"))
        assertEquals(ErrorKind.INVALID_ARGUMENT, mapped.kind)
        assertEquals("页长越界", mapped.detail)
    }

    @Test
    fun unsupportedKeepsDetail() {
        val mapped = mapThrowable(NetdiskException.Unsupported("不支持该认证方式"))
        assertEquals(ErrorKind.UNSUPPORTED, mapped.kind)
    }

    @Test
    fun notFoundKeepsPath() {
        val mapped = mapThrowable(NetdiskException.NotFound("/documents/missing.md"))
        assertEquals(ErrorKind.NOT_FOUND, mapped.kind)
        assertEquals("/documents/missing.md", mapped.path)
        assertEquals("路径不存在", mapped.detail)
    }

    @Test
    fun alreadyExistsKeepsPath() {
        val mapped = mapThrowable(NetdiskException.AlreadyExists("/documents/report.txt"))
        assertEquals(ErrorKind.ALREADY_EXISTS, mapped.kind)
        assertEquals("/documents/report.txt", mapped.path)
    }

    @Test
    fun invalidSessionKeepsDetail() {
        val mapped = mapThrowable(NetdiskException.InvalidSession("句柄已失效"))
        assertEquals(ErrorKind.INVALID_SESSION, mapped.kind)
        assertEquals("句柄已失效", mapped.detail)
    }

    @Test
    fun internalMapsToUnexpected() {
        val mapped = mapThrowable(NetdiskException.Internal("未知内部错误"))
        assertEquals(ErrorKind.UNEXPECTED, mapped.kind)
        assertEquals("未知内部错误", mapped.detail)
    }

    @Test
    fun illegalArgumentMapsToInvalidArgument() {
        val mapped = mapThrowable(IllegalArgumentException("路径不能为空"))
        assertEquals(ErrorKind.INVALID_ARGUMENT, mapped.kind)
        assertEquals("路径不能为空", mapped.detail)
    }

    @Test
    fun illegalStateMapsToUnexpected() {
        val mapped = mapThrowable(IllegalStateException("状态非法"))
        assertEquals(ErrorKind.UNEXPECTED, mapped.kind)
        assertEquals("状态非法", mapped.detail)
    }

    @Test
    fun genericThrowableKeepsClassName() {
        val mapped = mapThrowable(IllegalAccessException("没有权限"))
        assertEquals(ErrorKind.UNEXPECTED, mapped.kind)
        assertTrue(mapped.detail.startsWith("IllegalAccessException: "))
        assertTrue(mapped.detail.contains("没有权限"))
    }

    @Test
    fun throwableWithoutMessageStillDescribesItself() {
        val mapped = mapThrowable(SecurityException())
        assertEquals(ErrorKind.UNEXPECTED, mapped.kind)
        assertNotNull(mapped.detail)
        assertTrue(mapped.detail.isNotEmpty())
    }

    @Test
    fun allTenRustVariantsMapToDistinctCategories() {
        val samples: List<NetdiskException> = listOf(
            NetdiskException.AuthFailed("a"),
            NetdiskException.HumanVerificationRequired("b"),
            NetdiskException.RateLimited(1uL),
            NetdiskException.Network("c"),
            NetdiskException.InvalidArgument("d"),
            NetdiskException.Unsupported("e"),
            NetdiskException.NotFound("f"),
            NetdiskException.AlreadyExists("g"),
            NetdiskException.InvalidSession("h"),
            NetdiskException.Internal("i"),
        )
        assertEquals(10, samples.size)
        val kinds = samples.map { mapThrowable(it).kind }
        assertEquals(ErrorKind.entries.size, kinds.toSet().size)
    }
}
