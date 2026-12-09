package com.netdiskhub.app.ui

/** 远端根目录。唯一允许 Kotlin 侧写死的远程路径。 */
const val ROOT_PATH: String = "/"

/** 当前目录 = 层级栈的最后一个元素。 */
fun currentPathOf(trail: List<String>): String = trail.lastOrNull() ?: ROOT_PATH

/** 进入子目录：追加 Provider 返回的 path，不做任何字符串拼接。 */
fun descending(trail: List<String>, childPath: String): List<String> = trail + childPath

/** 返回上级：根目录是下界，已经在根目录时保持不动。 */
fun ascending(trail: List<String>): List<String> =
    if (trail.size <= 1) listOf(ROOT_PATH) else trail.dropLast(1)

/** 新建一个只含根目录的层级栈。 */
fun rootTrail(): List<String> = listOf(ROOT_PATH)

/**
 * 跳到面包屑的第 index 段（index=0 是根）。
 *
 * 只截断本地已访问过的层级，不做任何请求；越界时原样返回，避免界面状态被异常输入改坏。
 */
fun trailTo(trail: List<String>, index: Int): List<String> {
    if (index < 0 || index >= trail.size) {
        return trail
    }
    return trail.subList(0, index + 1).toList()
}
