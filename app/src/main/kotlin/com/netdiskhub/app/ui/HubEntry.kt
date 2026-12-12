package com.netdiskhub.app.ui

/**
 * 统一文件树里的一个条目。
 *
 * 两类条目外观可能都像文件夹，但类型必须不同：虚拟根下的空间条目是展示层虚构节点，
 * 真实远端条目才是网盘里的目录 / 文件。操作权限由**类型**决定，禁止靠名称、图标
 * 或「看起来像文件夹」推断（docs/design/UI_DIRECTION.md 3.3、docs/TASKS.md 范围 7）。
 */
sealed interface HubEntry

/**
 * 远端目录里的一个条目（可能是目录，也可能是文件）。
 *
 * 与 [RemoteEntry] 的关系：字段同源，额外带上所属空间 [spaceId]。
 * 两者不是同一种数据：展示层按 [HubEntry] 分支判断，远端条目不再和虚拟根的空间条目
 * 混在同一个列表类型里。
 */
data class RemoteDirectoryEntry(
    val spaceId: String,
    /** 名称与路径都来自 Provider，Kotlin 不改写。 */
    val name: String,
    val path: String,
    /** true = 目录，false = 文件。类型判断只看这个字段，不看名称。 */
    val isDirectory: Boolean,
    val sizeBytes: Long = 0L,
    /** 服务端给出的修改时间（Unix 毫秒）；取不到时为 null，界面不编造。 */
    val modifiedMs: Long? = null,
) : HubEntry

/**
 * 把 Provider 返回的远端条目转成统一文件树里的远端条目，补上它所属的空间。
 *
 * 只搬运字段，不做任何路径改写：path 永远来自 Provider。
 */
fun RemoteEntry.asRemoteDirectoryEntry(spaceId: String): RemoteDirectoryEntry = RemoteDirectoryEntry(
    spaceId = spaceId,
    name = name,
    path = path,
    isDirectory = isDirectory,
    sizeBytes = sizeBytes,
    modifiedMs = modifiedMs,
)

/**
 * 一个条目在**当前界面**上可用的操作。
 *
 * 枚举里保留重命名 / 移动 / 删除，是因为它们属于协议已实现、界面尚未开放的操作
 * （docs/SCOPE.md 4.0）：[availableActions] 目前不会返回它们，界面因此也不得画出
 * 对应按钮。开放时只改 [availableActions] 的返回值，不改类型。
 */
enum class EntryAction {
    /** 进入：目录或空间条目。 */
    ENTER,

    /** 下载：文件条目。 */
    DOWNLOAD,

    /** 重命名：界面未开放，当前不会返回。 */
    RENAME,

    /** 移动：界面未开放，当前不会返回。 */
    MOVE,

    /** 删除：界面未开放，当前不会返回。 */
    DELETE,
}

/**
 * 条目可用操作集合。
 *
 * 规则：
 * - 空间条目（[SpaceEntry]）只有「进入」，不继承目录的重命名 / 移动 / 删除，
 *   因为它是展示层虚构节点，不属于任何网盘。
 * - 远端目录只有「进入」；远端文件只有「下载」。其余操作界面尚未开放，一律不返回。
 */
fun availableActions(entry: HubEntry): Set<EntryAction> = when (entry) {
    is SpaceEntry -> setOf(EntryAction.ENTER)
    is RemoteDirectoryEntry -> if (entry.isDirectory) {
        setOf(EntryAction.ENTER)
    } else {
        setOf(EntryAction.DOWNLOAD)
    }
}
