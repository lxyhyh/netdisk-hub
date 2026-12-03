package com.netdiskhub.app.ui

/**
 * 目录项的纯展示文案。
 *
 * 这两个函数原本写在 Compose 文件里，会跟着一起落进「宿主机没有可执行路径」
 * 的区域；它们其实是纯字符串逻辑，能被单测完整覆盖，所以单独放在这里，
 * 让 CRAP 门禁如实统计它们，而界面文件只保留声明式的 UI 树。
 */

/** 目录项的显示名：目录加一个前缀，文件保持原名。 */
internal fun entryLabel(entry: RemoteEntry): String {
    if (entry.isDirectory) {
        return "\uD83D\uDCC1 " + entry.name
    }
    return entry.name
}

/** 目录项右侧文字：下载中优先，目录不显示大小。 */
internal fun trailingText(entry: RemoteEntry, busy: Boolean): String {
    if (busy) {
        return "下载中…"
    }
    if (entry.isDirectory) {
        return ""
    }
    return formatByteSize(entry.sizeBytes)
}
