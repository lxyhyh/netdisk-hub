package com.netdiskhub.app.ui.icons

import androidx.annotation.DrawableRes
import com.netdiskhub.app.R
import com.netdiskhub.app.ui.FileKind

/**
 * 文件类型到图标资源的映射。
 *
 * 为什么用 Map 查表而不是 when：每种类型都写一支 when 会让圈复杂度直接等于分支数，
 * 覆盖率再高也过不了 CRAP 门禁。查表本身的复杂度恒为 1，类型增加也不变。
 */
private val KIND_ICONS: Map<FileKind, Int> = mapOf(
    FileKind.FOLDER to R.drawable.ic_folder,
    FileKind.PDF to R.drawable.ic_file_pdf,
    FileKind.IMAGE to R.drawable.ic_file_image,
    FileKind.VIDEO to R.drawable.ic_file_video,
    FileKind.AUDIO to R.drawable.ic_file_audio,
    FileKind.DOCUMENT to R.drawable.ic_file_doc,
    FileKind.SHEET to R.drawable.ic_file_sheet,
    FileKind.SLIDE to R.drawable.ic_file_slide,
    FileKind.ARCHIVE to R.drawable.ic_file_archive,
    FileKind.CODE to R.drawable.ic_file_code,
    FileKind.TEXT to R.drawable.ic_file_text,
    FileKind.OTHER to R.drawable.ic_file_generic,
)

/** 通用文件图标：映射缺项时的兜底，必须是合法资源。 */
@DrawableRes
val GENERIC_FILE_ICON: Int = R.drawable.ic_file_generic

/** 取某类文件的图标资源；映射缺项时返回通用图标而不是 0。 */
@DrawableRes
// getOrDefault 而不是 elvis：elvis 在字节码里是一个分支，
// 没有测试真去构造缺项时只会覆盖半边分支，反而把 CRAP 抬起来。
fun fileKindIcon(kind: FileKind): Int = KIND_ICONS.getOrDefault(kind, GENERIC_FILE_ICON)

/** 供测试断言映射完整：返回受支持的类型集合快照。 */
fun supportedFileKinds(): Set<FileKind> = KIND_ICONS.keys.toSet()