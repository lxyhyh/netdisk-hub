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
 * 导航态对应的 Provider 路径；虚拟根目录不属于任何网盘，返回 null。
 *
 * 列目录时用它取 path，避免再从 trail 取一次——两处取路径就会有两份真相。
 */
fun providerPathOf(navState: NavState): String? = when (navState) {
    NavState.HubRoot -> null
    is NavState.SpaceRoot -> ROOT_PATH
    is NavState.RemoteDirectory -> navState.path
}

/**
 * 由层级栈推出导航态：栈只有根就是这个空间的根目录，否则是栈顶那个目录。
 *
 * 只用于位置菜单跳转（跳回某级祖先）；spaceId 缺失时不猜一个空间，返回 null 让调用方保持原状。
 */
fun navStateForTrail(trail: List<String>, spaceId: String?): NavState? {
    if (spaceId == null) {
        return null
    }
    val path = trail.lastOrNull() ?: ROOT_PATH
    return if (trail.size <= 1) {
        NavState.SpaceRoot(spaceId)
    } else {
        NavState.RemoteDirectory(spaceId, path)
    }
}

/**
 * 导航态对应的层级栈。
 *
 * 层级栈只服务位置菜单的祖先跳转，它必须与导航态一致，否则菜单会少一层或错一层。
 * 因此它由导航态派生，而不是各操作各写一份：
 * - 虚拟根目录 / 空间根目录：只有根；
 * - 空间内目录：保留到该目录为止的层级，栈顶就是该目录的 path。
 *
 * 已经在栈里就截断，不在栈里（例如从别处直接跳进来）就补上，保证栈顶永远等于当前目录。
 */
fun trailFor(navState: NavState, currentTrail: List<String>): List<String> {
    val path = providerPathOf(navState) ?: return rootTrail()
    if (path == ROOT_PATH) {
        return rootTrail()
    }
    val depth = currentTrail.indexOf(path)
    if (depth > 0) {
        return currentTrail.subList(0, depth + 1).toList()
    }
    // 栈里没有这个目录（例如从别的位置直接跳进来）：按路径本身补齐各级祖先，
    // 而不是把它追加到栈顶——追加会让「父目录」排在自己的子目录后面。
    return ancestorsOf(path) + path
}

/** 路径之前的各级祖先，按由浅到深排列；只切分 Provider 返回的路径，不生成新路径。 */
internal fun ancestorsOf(path: String): List<String> {
    val prefix = mutableListOf<String>()
    var cut = path.lastIndexOf('/')
    while (cut > 0) {
        prefix.add(0, path.substring(0, cut))
        cut = path.lastIndexOf('/', cut - 1)
    }
    return listOf(ROOT_PATH) + prefix
}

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
