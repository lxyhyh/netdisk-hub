package com.netdiskhub.app.data

/**
 * 文件名里只留安全字符：providerId 来自内部常量，仍然不直接拼进路径。
 *
 * 单独放在这个文件里，是因为它是纯函数、能在宿主机 JVM 上直接测；
 * 放在 KeystoreSessionStore.kt 里会和 Android Keystore 的导入混在一起，
 * 宿主机覆盖率拿不到（CRAP 会把未覆盖的分支算成风险）。
 */
internal fun sanitized(providerId: String): String =
    providerId.map { if (it.isSafeFileNameChar()) it else '_' }.joinToString("")

/**
 * 只接受 ASCII 字母数字与连字符、下划线。
 *
 * 不用 Char.isLetterOrDigit()：它对中文、全角字母、罗马数字都返回 true，
 * 会让文件名落进 Unicode 归一化（NFC/NFD）的坑里 —— 同一 providerId 在不同
 * 输入法下可能产生两个不同的文件名。providerId 本身都是 ASCII 常量，收窄没有代价。
 *
 * 用集合查表而不是一串或运算：分支不增加圈复杂度，也不会因为漏一个字符就静默放行。
 */
private fun Char.isSafeFileNameChar(): Boolean = this in SAFE_FILE_NAME_CHARS

/** 允许原样保留的字符集合。 */
private val SAFE_FILE_NAME_CHARS: Set<Char> = buildSet {
    addAll('a'..'z')
    addAll('A'..'Z')
    addAll('0'..'9')
    add('-')
    add('_')
}
