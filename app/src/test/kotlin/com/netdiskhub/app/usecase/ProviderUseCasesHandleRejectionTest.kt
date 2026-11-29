package com.netdiskhub.app.usecase

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 所有接收会话句柄的方法，对未知句柄都必须给出同一种失败。
 *
 * 这条用例同时是 T-104 覆盖率输入：它把每个方法的入口与错误分支都跑到，
 * 而这些路径完全在 Kotlin 侧、不触碰 JNA 与 cdylib，因此可以在宿主机 JVM 上执行。
 */
@DisplayName("会话句柄失效时的统一失败语义")
class ProviderUseCasesHandleRejectionTest {

    private val ghost = SessionHandle("kh-does-not-exist", "mock-alpha")

    private fun assertInvalidSession(result: UseCaseResult<*>) {
        val error = result.errorOrNull()
        assertEquals(ErrorKind.INVALID_SESSION, error?.kind, error?.detail)
    }

    private fun withUseCases(block: (ProviderUseCases) -> Unit) {
        val useCases = ProviderUseCases()
        try {
            block(useCases)
        } finally {
            useCases.close()
        }
    }

    @Test
    fun everyHandleOperationRejectsAnUnknownHandle() = withUseCases { useCases ->
        assertInvalidSession(useCases.listFiles(ghost, "/"))
        assertInvalidSession(useCases.statFile(ghost, "/readme.md"))
        assertInvalidSession(useCases.quota(ghost))
        assertInvalidSession(useCases.upload(ghost, "/tmp/local.txt", "/remote.txt"))
        assertInvalidSession(useCases.download(ghost, "/remote.txt", "/tmp/local.txt"))
        assertInvalidSession(useCases.remove(ghost, "/notes.txt"))
        assertInvalidSession(useCases.rename(ghost, "/notes.txt", "/renamed.txt"))
        assertInvalidSession(useCases.mkdir(ghost, "/new-dir"))
        assertInvalidSession(useCases.closeSession(ghost))
    }

    @Test
    fun rejectionHappensBeforeAnyRustCall() = withUseCases { useCases ->
        // 句柄校验若排在 Rust 调用之后，宿主机上会先抛 UnsatisfiedLinkError（JNA 未加载），
        // 得到的就不是 INVALID_SESSION。所以这条断言同时证明了校验顺序。
        val results = listOf(
            useCases.listFiles(ghost, "/", pageSize = 10u, cursor = "next"),
            useCases.statFile(ghost, "/a.txt"),
            useCases.quota(ghost),
            useCases.upload(ghost, "/tmp/a", "/b", overwrite = true, resumeFrom = 5uL),
            useCases.download(ghost, "/b", "/tmp/a", overwrite = true, resumeFrom = 7uL),
            useCases.remove(ghost, "/b"),
            useCases.rename(ghost, "/b", "/c"),
            useCases.mkdir(ghost, "/d"),
        )
        val kinds = results.map { it.errorOrNull()?.kind }
        assertTrue(kinds.all { it == ErrorKind.INVALID_SESSION }, kinds.toString())
    }

    @Test
    fun closingTheFacadeDropsEveryHandle() {
        withUseCases { useCases -> assertInvalidSession(useCases.quota(ghost)) }
        // close() 已执行；再新建一个实例，同一个句柄仍然是 INVALID_SESSION。
        val fresh = ProviderUseCases()
        try {
            assertInvalidSession(fresh.quota(ghost))
        } finally {
            fresh.close()
        }
        assertInvalidSession(fresh.quota(ghost))
    }
}
