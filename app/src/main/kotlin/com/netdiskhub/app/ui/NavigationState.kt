package com.netdiskhub.app.ui

/**
 * 展示层的三种导航态。
 *
 * 虚拟根目录是展示层虚构的节点，不存在于任何网盘；空间根目录与空间内目录都来自
 * Provider 返回的路径。三者页面结构相同，只有信息量与返回目标不同
 * （docs/design/UI_DIRECTION.md 3.2）。
 *
 * 导航态必须是可测的状态类型，不得埋进 @Composable 里（docs/TASKS.md T-208 范围 1）。
 */
sealed interface NavState {

    /** 虚拟根目录：首屏列出全部空间，每个空间以文件夹条目呈现。返回键在此退出应用。 */
    data object HubRoot : NavState

    /** 空间根目录。没有 path 字段：列这个空间时传 [ROOT_PATH]，不拼任何远程路径。 */
    data class SpaceRoot(val spaceId: String) : NavState

    /** 空间内的某个目录。path 是 Provider 返回的原样路径，Kotlin 不改写。 */
    data class RemoteDirectory(val spaceId: String, val path: String) : NavState
}

/**
 * 返回键的目标。[ExitApp] 只在虚拟根目录出现。
 *
 * 用类型区分「退出应用」与「回到某个导航态」，界面不需要再判断当前在哪一层。
 */
sealed interface BackTarget {

    /** 退出应用：系统返回键与顶栏返回箭头在虚拟根目录都落到这里。 */
    data object ExitApp : BackTarget

    /** 回到应用内的某个导航态。 */
    data class Navigate(val navState: NavState) : BackTarget
}

/**
 * 统一返回语义：目录 → 上一级；空间根目录 → 虚拟根目录；虚拟根目录 → 退出应用。
 *
 * 纯函数，不读任何界面或 Provider 状态，可直接在宿主机 JVM 上断言。
 */
fun backTarget(navState: NavState): BackTarget = when (navState) {
    NavState.HubRoot -> BackTarget.ExitApp
    is NavState.SpaceRoot -> BackTarget.Navigate(NavState.HubRoot)
    is NavState.RemoteDirectory -> BackTarget.Navigate(parentOf(navState))
}

/**
 * 搜索范围按导航态固定。
 *
 * 虚拟根目录没有搜索入口：当前没有任何 Provider 支持跨空间搜索，给出局部结果
 * 却宣称全局搜索是伪造能力（docs/design/UI_DIRECTION.md 3.6）。
 */
fun canSearch(navState: NavState): Boolean = navState !is NavState.HubRoot

/**
 * 导航态所属的空间 id；虚拟根目录不属于任何空间，返回 null。
 *
 * 展示层与 AppController 都从这里取「当前在哪个空间」，避免各自再写一份 when。
 */
fun spaceIdOf(navState: NavState): String? = when (navState) {
    NavState.HubRoot -> null
    is NavState.SpaceRoot -> navState.spaceId
    is NavState.RemoteDirectory -> navState.spaceId
}

/** 上一级导航态：一级目录退回空间根目录，更深的目录退到父目录。 */
private fun parentOf(directory: NavState.RemoteDirectory): NavState {
    val parent = parentRemotePath(directory.path)
    return if (parent == null) {
        NavState.SpaceRoot(directory.spaceId)
    } else {
        NavState.RemoteDirectory(directory.spaceId, parent)
    }
}

/**
 * 路径的父目录；已经是根时返回 null。
 *
 * 只去掉 Provider 返回路径的最后一段，用于回到**已经访问过**的上级，
 * 不生成任何新的远程路径、不补斜杠、不做规范化改写。
 */
internal fun parentRemotePath(path: String): String? {
    val trimmed = path.trimEnd('/')
    if (trimmed.isEmpty()) {
        return null
    }
    val slash = trimmed.lastIndexOf('/')
    if (slash <= 0) {
        return null
    }
    return trimmed.substring(0, slash)
}
