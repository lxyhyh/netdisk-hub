package com.netdiskhub.app.ui

/**
 * 一次「加载更多」所需的请求参数：在哪个目录、用哪个游标。
 *
 * 游标与 hasMore 都原样来自上一页响应，这里不做任何猜测或改写。
 */
data class PagingRequest(
    val path: String,
    val cursor: String,
)

/**
 * 判断当前状态该不该、以及怎么发「加载更多」；不该发时返回 null。
 *
 * 纯函数，不碰会话也不发请求，因此可以在宿主机 JVM 上直接断言。
 * 路径一律从导航态取：虚拟根目录列的是空间，没有分页，[providerPathOf] 在 HubRoot 返回 null，
 * 这里自然就拦下了，不需要再单独判一次导航态。
 */
fun pagingRequestOf(state: AppUiState): PagingRequest? {
    val path = providerPathOf(state.nav) ?: return null
    if (!state.hasMore || state.loadingMore) return null
    val cursor = state.nextCursor ?: return null
    return PagingRequest(path, cursor)
}
