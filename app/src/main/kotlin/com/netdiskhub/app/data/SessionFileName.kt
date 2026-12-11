package com.netdiskhub.app.data

/**
 * 文件名里只留安全字符：providerId 来自内部常量，仍然不直接拼进路径。
 *
 * 单独放在这个文件里，是因为它是纯函数、能在宿主机 JVM 上直接测；
 * 放在 KeystoreSessionStore.kt 里会和 Android Keystore 的导入混在一起，
 * 宿主机覆盖率拿不到（CRAP 会把未覆盖的分支算成风险）。
 */
internal fun sanitized(providerId: String): String =
    providerId.map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '_' }.joinToString("")
