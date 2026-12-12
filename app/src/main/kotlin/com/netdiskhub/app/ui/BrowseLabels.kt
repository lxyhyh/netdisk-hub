package com.netdiskhub.app.ui

/**
 * 浏览页的纯文本规则，全部是纯函数，便于在宿主机 JVM 上直接断言。
 * 单独成文件是为了让 Compose 文件只做组装，不承载可测逻辑。
 */

/**
 * 虚拟根目录在界面上的名字。
 *
 * 它是展示层虚构的根节点（docs/design/UI_DIRECTION.md 3.1），不属于任何网盘，
 * 所以名称由界面给出，不取 Provider 返回的任何字段。
 */
const val HUB_ROOT_NAME: String = "我的文件"

/** 顶栏的两行位置文字：主行是「现在在哪」，副行是「从哪一层下来的」。 */
data class LocationText(val title: String, val subtitle: String)

/**
 * 三态顶栏文案。
 *
 * 位置只在顶栏表达一次：页面里不再有路径条，也没有空间下拉
 * （docs/design/UI_REDESIGN_PROPOSAL.md 4.1）。
 * - 虚拟根目录：主行「我的文件」，副行留空，不重复同一个词；
 * - 空间根目录：主行空间名，副行「我的文件 / 空间名」；
 * - 空间内目录：主行当前目录名，副行「我的文件 / 空间名 / 各级祖先」，不含当前目录。
 */
fun locationText(state: AppUiState): LocationText = when (val nav = state.nav) {
    NavState.HubRoot -> LocationText(HUB_ROOT_NAME, "")
    is NavState.SpaceRoot -> {
        val space = spaceDisplayName(state, nav.spaceId)
        LocationText(space, HUB_ROOT_NAME + " / " + space)
    }
    is NavState.RemoteDirectory -> {
        val space = spaceDisplayName(state, nav.spaceId)
        val ancestors = listOf(HUB_ROOT_NAME, space) + ancestorNamesOf(nav.path)
        LocationText(directoryTitle(nav.path, space), ancestors.joinToString(" / "))
    }
}

/**
 * 目录路径在顶栏主行上的名字。
 *
 * 只取 Provider 返回路径的最后一段；路径没有可用段时退回空间名，主行不留空、也不显示裸斜杠。
 */
internal fun directoryTitle(path: String, fallback: String): String {
    val name = breadcrumbLabel(path, isRoot = false)
    return if (name == "/" || name.trim().isEmpty()) fallback else name
}

/**
 * 导航态所属空间的名字。
 *
 * 空间列表还没到、或该空间已被移除时退回网盘名，避免顶栏出现空标题；
 * 这是取「当前位置的上文」，不改变任何导航状态。
 */
internal fun spaceDisplayName(state: AppUiState, spaceId: String): String {
    val name = state.spaces.firstOrNull { it.id == spaceId }?.name
    return trimmedSpaceName(name) ?: providerFallback(state.providerName)
}

/** 路径里当前目录之前的各级名字（不含当前目录本身），只做切分，不拼新路径。 */
internal fun ancestorNamesOf(path: String): List<String> =
    path.split('/').filter { it.isNotEmpty() }.dropLast(1)

/** 位置菜单的一项。 */
data class LocationMenuItem(val label: String, val target: LocationTarget)

/** 点位置菜单某一项要去的地方。 */
sealed interface LocationTarget {

    /** 虚拟根目录。 */
    data object HubRoot : LocationTarget

    /** 空间内某一级祖先目录；index 是层级栈里的下标，交给 jumpTo。 */
    data class Ancestor(val index: Int) : LocationTarget
}

/**
 * 位置菜单的内容：只有「我的文件」+ 各级祖先目录。
 *
 * 空间是虚拟根目录下的文件夹条目，不是与目录并列的第二个导航轴
 * （docs/design/UI_DIRECTION.md 3.1），所以菜单里不再有「空间」小节。
 * 虚拟根目录没有更上层，返回空列表——界面据此不弹菜单、也不画尾部小三角。
 */
fun locationMenuItems(state: AppUiState): List<LocationMenuItem> {
    if (state.nav is NavState.HubRoot) {
        return emptyList()
    }
    val space = spaceDisplayName(state, spaceIdOf(state.nav).orEmpty())
    val ancestors = state.trail.dropLast(1).mapIndexed { index, path ->
        LocationMenuItem(
            label = if (index == 0) space else breadcrumbLabel(path, isRoot = false),
            target = LocationTarget.Ancestor(index),
        )
    }
    return listOf(LocationMenuItem(HUB_ROOT_NAME, LocationTarget.HubRoot)) + ancestors
}

/** 顶栏返回箭头的无障碍描述：回虚拟根目录与回上一级是两个不同的去向，要分别说清。 */
fun backActionLabel(navState: NavState): String = when (val target = backTarget(navState)) {
    // 虚拟根目录不显示返回箭头，这条文案只作兜底，不会出现在界面上。
    BackTarget.ExitApp -> "退出应用"
    is BackTarget.Navigate ->
        if (target.navState is NavState.HubRoot) "返回" + HUB_ROOT_NAME else "返回上一级"
}

/** 去掉首尾空白后仍为空的空间名视为「没有空间信息」。 */
internal fun trimmedSpaceName(spaceName: String?): String? =
    spaceName?.trim()?.takeIf { it.isNotEmpty() }

/** 连网盘名都没有时的最终兜底文字。 */
internal fun providerFallback(providerName: String): String = providerName.trim().ifEmpty { "网盘" }

/**
 * 虚拟根目录里一个空间条目的名字：默认空间带后缀，避免和同名空间混淆。
 *
 * 它是列表条目的文字，不是菜单项——空间不再是可切换的菜单项。
 */
fun hubEntryLabel(space: SpaceEntry): String =
    if (space.isDefault) space.name + "（默认）" else space.name

/**
 * 列表空态的第一行。
 *
 * 三种位置各说各的：虚拟根目录「没有空间」不等于「这个目录没有文件」，
 * 用错文案会让用户以为当前目录是空的、也看不出自己其实在根目录。
 */
fun emptyTitle(navState: NavState, query: String): String =
    if (navState is NavState.HubRoot) "还没有可用的网盘空间" else emptyMessage(query)

/**
 * 空态的补充说明。
 *
 * 两种位置能给用户的下一步不同：虚拟根目录里没有目录可下拉，只能说「刷新」；
 * 目录里有下拉刷新，就明确写出来。
 */
fun emptyDetail(navState: NavState): String =
    if (navState is NavState.HubRoot) {
        "登录的账号暂时没有可读的网盘空间，可以点右上角刷新重新读取。"
    } else {
        "可以下拉或点右上角刷新重新读取。"
    }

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
