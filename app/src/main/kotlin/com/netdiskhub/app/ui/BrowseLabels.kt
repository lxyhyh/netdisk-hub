package com.netdiskhub.app.ui

/**
 * 浏览页顶部与列表的纯文本规则，全部是纯函数，便于在宿主机 JVM 上直接断言。
 * 单独成文件是为了让 Compose 文件只做组装，不承载可测逻辑。
 */

/** 顶栏标题：优先显示当前空间名，没有空间信息时退回网盘名。 */
fun topBarTitle(providerName: String, spaceName: String?): String =
    trimmedSpaceName(spaceName) ?: providerFallback(providerName)

/** 去掉首尾空白后仍为空的空间名视为「没有空间信息」。 */
internal fun trimmedSpaceName(spaceName: String?): String? =
    spaceName?.trim()?.takeIf { it.isNotEmpty() }

/** 连网盘名都没有时的最终兜底文字。 */
internal fun providerFallback(providerName: String): String = providerName.trim().ifEmpty { "网盘" }

/** 顶栏副标题：只在标题已经显示空间名时才需要区分网盘。 */
fun topBarSubtitle(providerName: String, spaceName: String?): String =
    if (spaceName.isNullOrBlank()) "" else providerName.trim()

/** 空间菜单里的一项：默认空间加后缀，避免和同名空间混淆。 */
fun spaceMenuLabel(space: SpaceEntry): String =
    if (space.isDefault) space.name + "（默认）" else space.name

/** 排序方向后缀；根目录与空目录也用得上，所以只认布尔值。 */
fun sortDirectionSuffix(ascending: Boolean): String = if (ascending) " \u2191" else " \u2193"

/** 排序按钮的文字：选中项才带方向，未选中项保持纯文字。 */
fun sortButtonLabel(option: SortOption, selected: Boolean, ascending: Boolean): String =
    if (selected) sortLabel(option) + sortDirectionSuffix(ascending) else sortLabel(option)

/** 是否显示路径条：根目录不显示，避免与顶栏标题重复表达同一个位置。 */
fun shouldShowTrail(canGoUp: Boolean): Boolean = canGoUp

/** 刷新按钮的无障碍描述：加载中要能读出状态变化。 */
fun refreshActionLabel(refreshing: Boolean): String = if (refreshing) "正在刷新" else "刷新"