package com.netdiskhub.app.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 「加载更多」的判定与参数：从 AppController.loadMore 里抽出来的纯函数。
 *
 * 这里只断言 [pagingRequestOf]：什么时候不该发、路径从哪来、游标原样带走。
 * 真正触发请求的接线在 AppNavigationTest / AppControllerTest。
 */
@DisplayName("加载更多的请求判定")
class PagingTest {

    /** 一个「空间内目录、可以翻页」的标准状态。 */
    private fun pageableState(
        nav: NavState = NavState.RemoteDirectory("space-a", "/documents"),
        hasMore: Boolean = true,
        loadingMore: Boolean = false,
        nextCursor: String? = "cursor-1",
    ): AppUiState = AppUiState(
        nav = nav,
        trail = listOf(ROOT_PATH, "/documents"),
        hasMore = hasMore,
        loadingMore = loadingMore,
        nextCursor = nextCursor,
    )

    @Test
    fun hubRootNeverPages() {
        // 虚拟根目录列的是空间，没有分页：即使状态里残留了游标也不许翻页。
        val state = pageableState(nav = NavState.HubRoot)
        assertNull(pagingRequestOf(state))
    }

    @Test
    fun noMorePagesMeansNoRequest() {
        assertNull(pagingRequestOf(pageableState(hasMore = false)))
    }

    @Test
    fun alreadyLoadingMoreMeansNoRequest() {
        assertNull(pagingRequestOf(pageableState(loadingMore = true)))
    }

    @Test
    fun missingCursorMeansNoRequest() {
        assertNull(pagingRequestOf(pageableState(nextCursor = null)))
    }

    @Test
    fun spaceRootPagesTheRootPath() {
        val request = pagingRequestOf(
            pageableState(nav = NavState.SpaceRoot("space-b"), nextCursor = "c-root"),
        )
        assertEquals(PagingRequest(ROOT_PATH, "c-root"), request)
    }

    @Test
    fun directoryPagesTheNavigationPathNotTheTrail() {
        // trail 故意给一个别的值：请求路径必须来自 nav，不能来自 trail。
        val state = pageableState().copy(trail = listOf(ROOT_PATH, "/stale"))
        val request = pagingRequestOf(state)
        assertEquals("/documents", request?.path)
        assertEquals("cursor-1", request?.cursor)
    }

    @Test
    fun blankCursorIsStillPassedVerbatim() {
        // 游标是 Provider 给的，Kotlin 不改写也不猜：只有 null 才视为「没有游标」。
        val request = pagingRequestOf(pageableState(nextCursor = ""))
        assertEquals("", request?.cursor)
    }
}
