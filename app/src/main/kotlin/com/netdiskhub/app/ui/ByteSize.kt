package com.netdiskhub.app.ui

import java.util.Locale

private const val UNIT: Double = 1024.0
private const val KILO: Double = UNIT
private const val MEGA: Double = KILO * UNIT
private const val GIGA: Double = MEGA * UNIT

/**
 * 人类可读的文件大小。
 *
 * 负值与溢出值一律收敛到 0：视图层不该看到负的大小。
 */
fun formatByteSize(bytes: Long): String {
    val value = bytes.coerceAtLeast(0L).toDouble()
    return when {
        value < KILO -> value.toLong().toString() + " B"
        value < MEGA -> withUnit(value / KILO, "KB")
        value < GIGA -> withUnit(value / MEGA, "MB")
        else -> withUnit(value / GIGA, "GB")
    }
}

private fun withUnit(value: Double, unit: String): String =
    String.format(Locale.US, "%.1f %s", value, unit)
