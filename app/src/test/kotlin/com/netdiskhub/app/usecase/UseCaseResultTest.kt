package com.netdiskhub.app.usecase

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/**
 * JVM 单元测试：只覆盖纯 Kotlin 逻辑，不触碰 Rust cdylib 与 JNA。
 * 设备侧行为由 build workflow 的 androidTest 覆盖，两者不互相替代。
 */
@DisplayName("UseCaseResult 与 UseCaseError 的统一语义")
class UseCaseResultTest {

    @Nested
    @DisplayName("成功与失败的取值")
    inner class ValueAccess {
        @Test
        fun successReturnsValue() {
            val result: UseCaseResult<Int> = UseCaseResult.Success(42)
            assertEquals(42, result.valueOrNull())
            assertNull(result.errorOrNull())
        }

        @Test
        fun failureReturnsError() {
            val error = UseCaseError(ErrorKind.NETWORK, "连接超时")
            val result: UseCaseResult<Int> = UseCaseResult.Failure(error)
            assertNull(result.valueOrNull())
            assertEquals(error, result.errorOrNull())
        }
    }

    @Nested
    @DisplayName("错误分类与可重试判定")
    inner class RetryPolicy {
        @Test
        fun networkIsRetryable() {
            assertTrue(UseCaseError(ErrorKind.NETWORK, "dns").isRetryable())
        }

        @Test
        fun rateLimitedIsRetryableAndCarriesDelay() {
            val error = UseCaseError(ErrorKind.RATE_LIMITED, "429", retryAfterMs = 5000L)
            assertTrue(error.isRetryable())
            assertEquals(5000L, error.retryAfterMs)
        }

        @Test
        fun everyOtherKindIsNotRetryable() {
            val retryable = setOf(ErrorKind.NETWORK, ErrorKind.RATE_LIMITED)
            val others = ErrorKind.entries.filterNot { it in retryable }
            assertEquals(8, others.size)
            others.forEach { kind ->
                assertFalse(
                    UseCaseError(kind, "x").isRetryable(),
                    kind.name + " 不应被判定为可重试",
                )
            }
        }

        @Test
        fun errorKindHasExactlyTenCategories() {
            assertEquals(10, ErrorKind.entries.size)
        }
    }
}
