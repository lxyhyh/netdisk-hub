package com.netdiskhub.app.ui

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 目录项的纯展示逻辑：类型判定、排序、过滤、时间格式化。
 *
 * 全部不依赖 Compose 运行时，因此能在宿主机 JVM 上被单测覆盖，
 * 也让 CRAP 门禁如实统计它们（界面文件本身在门禁里被排除）。
 */

/** 文件类型。用于决定左侧徽标的缩写与配色。 */
enum class FileKind {
    FOLDER,
    PDF,
    IMAGE,
    VIDEO,
    AUDIO,
    DOCUMENT,
    SHEET,
    SLIDE,
    ARCHIVE,
    CODE,
    TEXT,
    OTHER,
}

/** 排序维度。目录永远排在文件前面，排序只在同类内生效。 */
enum class SortOption { NAME, SIZE, MODIFIED }

private val EXTENSION_KINDS: Map<String, FileKind> = mapOf(
    "pdf" to FileKind.PDF,
    "doc" to FileKind.DOCUMENT,
    "docx" to FileKind.DOCUMENT,
    "rtf" to FileKind.DOCUMENT,
    "pages" to FileKind.DOCUMENT,
    "xls" to FileKind.SHEET,
    "xlsx" to FileKind.SHEET,
    "csv" to FileKind.SHEET,
    "numbers" to FileKind.SHEET,
    "ppt" to FileKind.SLIDE,
    "pptx" to FileKind.SLIDE,
    "key" to FileKind.SLIDE,
    "zip" to FileKind.ARCHIVE,
    "rar" to FileKind.ARCHIVE,
    "7z" to FileKind.ARCHIVE,
    "tar" to FileKind.ARCHIVE,
    "gz" to FileKind.ARCHIVE,
    "apk" to FileKind.ARCHIVE,
    "jpg" to FileKind.IMAGE,
    "jpeg" to FileKind.IMAGE,
    "png" to FileKind.IMAGE,
    "gif" to FileKind.IMAGE,
    "webp" to FileKind.IMAGE,
    "bmp" to FileKind.IMAGE,
    "heic" to FileKind.IMAGE,
    "svg" to FileKind.IMAGE,
    "mp4" to FileKind.VIDEO,
    "mkv" to FileKind.VIDEO,
    "avi" to FileKind.VIDEO,
    "mov" to FileKind.VIDEO,
    "webm" to FileKind.VIDEO,
    "flv" to FileKind.VIDEO,
    "mp3" to FileKind.AUDIO,
    "flac" to FileKind.AUDIO,
    "wav" to FileKind.AUDIO,
    "aac" to FileKind.AUDIO,
    "m4a" to FileKind.AUDIO,
    "ogg" to FileKind.AUDIO,
    "txt" to FileKind.TEXT,
    "md" to FileKind.TEXT,
    "log" to FileKind.TEXT,
    "kt" to FileKind.CODE,
    "java" to FileKind.CODE,
    "rs" to FileKind.CODE,
    "py" to FileKind.CODE,
    "js" to FileKind.CODE,
    "ts" to FileKind.CODE,
    "json" to FileKind.CODE,
    "xml" to FileKind.CODE,
    "html" to FileKind.CODE,
    "css" to FileKind.CODE,
    "sh" to FileKind.CODE,
)

private val KIND_LABELS: Map<FileKind, String> = mapOf(
    FileKind.PDF to "PDF",
    FileKind.IMAGE to "IMG",
    FileKind.VIDEO to "VID",
    FileKind.AUDIO to "AUD",
    FileKind.DOCUMENT to "DOC",
    FileKind.SHEET to "XLS",
    FileKind.SLIDE to "PPT",
    FileKind.ARCHIVE to "ZIP",
    FileKind.CODE to "</>",
    FileKind.TEXT to "TXT",
    FileKind.OTHER to "FILE",
)

/** 名字里的扩展名（小写，不含点）。没有扩展名时返回空串。 */
fun extensionOf(name: String): String {
    val dot = name.lastIndexOf('.')
    if (dot <= 0 || dot == name.length - 1) {
        return ""
    }
    return name.substring(dot + 1).lowercase()
}

/** 目录项的类型。目录不看扩展名。 */
fun kindOf(name: String, isDirectory: Boolean): FileKind {
    if (isDirectory) {
        return FileKind.FOLDER
    }
    return EXTENSION_KINDS[extensionOf(name)] ?: FileKind.OTHER
}

/** 徽标上的缩写。目录返回空串：目录用图形而不是文字区分。 */
fun badgeLabel(kind: FileKind): String = KIND_LABELS[kind] ?: ""

/**
 * 过滤：按文件名做大小写不敏感的子串匹配。
 * 空白查询视为不过滤，避免用户清空搜索框后列表变空。
 */
fun filterEntries(entries: List<RemoteEntry>, query: String): List<RemoteEntry> {
    val needle = query.trim()
    if (needle.isEmpty()) {
        return entries
    }
    return entries.filter { it.name.contains(needle, ignoreCase = true) }
}

/**
 * 排序：目录块与文件块各自独立排序，目录永远在前。
 *
 * 相同键的条目保持原有相对顺序（稳定排序），避免刷新后顺序乱跳。
 */
fun sortEntries(entries: List<RemoteEntry>, option: SortOption, ascending: Boolean = true): List<RemoteEntry> {
    val comparator = comparatorOf(option)
    val effective = if (ascending) comparator else comparator.reversed()
    val folders = entries.filter { it.isDirectory }.sortedWith(effective)
    val files = entries.filterNot { it.isDirectory }.sortedWith(effective)
    return folders + files
}

private fun comparatorOf(option: SortOption): Comparator<RemoteEntry> = when (option) {
    SortOption.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
    SortOption.SIZE -> compareBy { it.sizeBytes }
    SortOption.MODIFIED -> compareBy { it.modifiedMs ?: 0L }
}

private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/**
 * 修改时间。取不到时返回空串 —— 界面不编造时间。
 *
 * 用本机时区呈现：同一份网盘在旅行后显示本地时间比显示 UTC 更符合直觉。
 */
fun formatModified(ms: Long?): String {
    if (ms == null || ms <= 0L) {
        return ""
    }
    return TIME_FORMAT.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
}

/**
 * 条目第二行：下载中显示状态，其余情况只显示修改时间。
 * 时间取不到时返回空串，界面据此隐藏这一行，不补占位符。
 */
fun metaLine(entry: RemoteEntry, busy: Boolean): String {
    if (busy) {
        return "下载中…"
    }
    return formatModified(entry.modifiedMs)
}

/**
 * 条目右侧的大小。目录没有大小概念，返回空串让右侧留白，
 * 这样目录与文件的行宽与对齐仍然一致。
 */
fun sizeLabel(entry: RemoteEntry): String = if (entry.isDirectory) "" else formatByteSize(entry.sizeBytes)

/**
 * 面包屑的分段名。根目录固定显示「全部文件」，其余取路径最后一段。
 *
 * 传入的是 Provider 返回的完整路径，Kotlin 不拼接任何远程路径规则，
 * 这里只是把最后一段切出来给导航栏显示。
 */
fun breadcrumbLabel(path: String, isRoot: Boolean): String {
    if (isRoot) {
        return "全部文件"
    }
    val trimmed = path.trimEnd('/')
    val slash = trimmed.lastIndexOf('/')
    val name = if (slash >= 0) trimmed.substring(slash + 1) else trimmed
    return name.ifEmpty { path }
}

/** 列表为空时的说明：无搜索词与有搜索词要区分，避免用户以为目录真的空了。 */
fun emptyMessage(query: String): String {
    return if (query.isBlank()) {
        "这个目录还没有文件"
    } else {
        "没有找到匹配「" + query.trim() + "」的文件"
    }
}

/**
 * 列表上方的条目计数。搜索时给出匹配数，其余情况给出目录条目数。
 * 目录为空时不显示计数：空态本身已经把话说清楚了，再挂一行「共 0 项」只是噪音。
 */
fun countLabel(total: Int, visible: Int, searching: Boolean): String {
    if (searching) {
        return "匹配 " + visible + " 项"
    }
    if (total == 0) {
        return ""
    }
    return "共 " + total + " 项"
}

/** 排序维度在界面上的中文名。 */
fun sortLabel(option: SortOption): String {
    return when (option) {
        SortOption.NAME -> "名称"
        SortOption.SIZE -> "大小"
        SortOption.MODIFIED -> "时间"
    }
}

/**
 * 统一文件树的远端条目转回界面条目。
 *
 * 用于把行渲染交给已有的纯函数（[metaLine] / [sizeLabel] / [kindOf]），
 * 不引入第二套展示规则。只搬运字段，path 原样来自 Provider。
 */
fun RemoteDirectoryEntry.asRemoteEntry(): RemoteEntry = RemoteEntry(
    name = name,
    path = path,
    isDirectory = isDirectory,
    sizeBytes = sizeBytes,
    modifiedMs = modifiedMs,
)

/**
 * 统一文件树一行需要的全部文字与判定结果。
 *
 * 空间条目与远端条目共用同一套行结构，差异只在文字：空间条目带「（默认）」标记，
 * 且没有大小与时间可显示。
 */
data class HubRow(
    val label: String,
    val isDirectory: Boolean,
    val meta: String,
    val size: String,
)

/** 列表项的稳定身份：空间用 id，远端条目用 Provider 返回的 path，两者不共用命名空间。 */
fun entryKey(entry: HubEntry): String = when (entry) {
    is SpaceEntry -> "space:" + entry.id
    is RemoteDirectoryEntry -> "remote:" + entry.path
}

/** 这一行对应的远端路径；空间条目是展示层虚构节点，没有远端路径。 */
fun entryPathOf(entry: HubEntry): String? = when (entry) {
    is SpaceEntry -> null
    is RemoteDirectoryEntry -> entry.path
}

/**
 * 点一个条目之后要做什么。
 *
 * 用类型把「进入空间 / 打开远端条目」分开，界面只做一次分派，不判断名称或图标：
 * 空间条目只出现在虚拟根目录，唯一去向是进入该空间；远端目录进入下一层、
 * 远端文件交给外层执行下载（docs/design/UI_DIRECTION.md 3.3）。
 */
sealed interface EntryIntent {

    /** 进入某个空间的根目录。 */
    data class EnterSpace(val spaceId: String) : EntryIntent

    /** 打开远端条目：目录进下一层，文件执行主操作。 */
    data class OpenRemote(val entry: RemoteEntry) : EntryIntent
}

/** 点击条目的去向，纯函数。 */
fun entryIntentOf(entry: HubEntry): EntryIntent = when (entry) {
    is SpaceEntry -> EntryIntent.EnterSpace(entry.id)
    is RemoteDirectoryEntry -> EntryIntent.OpenRemote(entry.asRemoteEntry())
}

/**
 * 一个 [HubEntry] 在列表里怎么显示。
 *
 * 规则：
 * - 空间条目（[SpaceEntry]）：文件夹外观，名称走 [hubEntryLabel]，没有大小与时间；
 * - 远端条目：沿用 [metaLine] / [sizeLabel]，不另写一套展示规则。
 *
 * 全部是纯函数，界面上不留任何「这是不是目录」的分支。
 */
fun hubRowOf(entry: HubEntry, busy: Boolean): HubRow = when (entry) {
    is SpaceEntry -> HubRow(
        label = hubEntryLabel(entry),
        isDirectory = true,
        meta = "",
        size = "",
    )
    is RemoteDirectoryEntry -> {
        val remote = entry.asRemoteEntry()
        HubRow(
            label = entry.name,
            isDirectory = entry.isDirectory,
            meta = metaLine(remote, busy),
            size = sizeLabel(remote),
        )
    }
}
