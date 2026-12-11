package com.netdiskhub.app.ui

/**
 * 浏览页的纯文本规则，全部是纯函数，便于在宿主机 JVM 上直接断言。
 * 单独成文件是为了让 Compose 文件只做组装，不承载可测逻辑。
 */

/**
 * 顶栏主行：子目录显示当前目录名，根目录显示空间名，没有空间名时退回网盘名。
 *
 * 位置只在顶栏表达一次：主行是「现在在哪」，副行是「从哪一层下来的」。
 */
fun browserTitle(providerName: String, spaceName: String?, trail: List<String>): String {
    val last = trail.lastOrNull()
    if (last != null && trail.size > 1) {
        return breadcrumbLabel(last, isRoot = false)
    }
    return trimmedSpaceName(spaceName) ?: providerFallback(providerName)
}

/**
 * 顶栏副行：从网盘名到当前目录的上一级，用「/」连起来。
 *
 * 根目录下副行只有网盘名；若主行已经是同一个词（没有空间名），副行留空，避免重复表达。
 */
fun browserLocation(providerName: String, spaceName: String?, trail: List<String>): String {
    val head = providerFallback(providerName)
    if (trail.size <= 1) {
        return if (browserTitle(providerName, spaceName, trail) == head) "" else head
    }
    val ancestors = trail.dropLast(1).mapIndexed { index, path -> breadcrumbLabel(path, isRoot = index == 0) }
    return (listOf(head) + ancestors).joinToString(" / ")
}

/** 当前空间名：只有一个空间时切换没有意义，返回 null 让主行退回网盘名。 */
fun currentSpaceName(spaces: List<SpaceEntry>, currentSpaceId: String?): String? {
    if (spaces.size < 2) {
        return null
    }
    val current = spaces.firstOrNull { it.id == currentSpaceId } ?: spaces.first()
    return current.name
}

/** 去掉首尾空白后仍为空的空间名视为「没有空间信息」。 */
internal fun trimmedSpaceName(spaceName: String?): String? =
    spaceName?.trim()?.takeIf { it.isNotEmpty() }

/** 连网盘名都没有时的最终兜底文字。 */
internal fun providerFallback(providerName: String): String = providerName.trim().ifEmpty { "网盘" }

/** 位置菜单里的一项：默认空间加后缀，避免和同名空间混淆。 */
fun spaceMenuLabel(space: SpaceEntry): String =
    if (space.isDefault) space.name + "（默认）" else space.name

/** 排序方向后缀；只给当前选中的维度用。 */
fun sortDirectionSuffix(ascending: Boolean): String = if (ascending) " \u2191" else " \u2193"

/** 溢出菜单里的排序项：文字写全「按 X 排序」，选中项才带方向箭头。 */
fun sortMenuItemLabel(option: SortOption, selected: Boolean, ascending: Boolean): String {
    val prefix = "按" + sortLabel(option) + "排序"
    return if (selected) prefix + sortDirectionSuffix(ascending) else prefix
}

/** 退出登录的菜单项与二次确认文案。 */
fun logoutMenuItem(): String = "退出登录"

fun confirmLogoutTitle(): String = "退出登录？"

fun confirmLogoutMessage(): String = "退出后需要重新输入账号和密码。"

/** 搜索态顶栏的占位文字与无障碍描述。 */
fun searchHint(): String = "搜索当前目录"

fun searchActionLabel(): String = "搜索文件"

fun closeSearchLabel(): String = "退出搜索"

fun moreActionsLabel(): String = "更多操作"

/** 刷新按钮的无障碍描述：加载中要能读出状态变化。 */
fun refreshActionLabel(refreshing: Boolean): String = if (refreshing) "正在刷新" else "刷新"

/** 列表尾部的加载更多按钮文字。 */
fun loadMoreLabel(loading: Boolean): String = if (loading) "正在加载更多" else "加载更多"

