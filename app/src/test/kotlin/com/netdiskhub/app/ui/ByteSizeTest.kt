package com.netdiskhub.app.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("文件大小格式化")
class ByteSizeTest {

    @Test
    fun smallValuesUseBytes() {
        assertEquals("0 B", formatByteSize(0))
        assertEquals("1023 B", formatByteSize(1023))
    }

    @Test
    fun largerValuesUseBinaryUnits() {
        assertEquals("1.0 KB", formatByteSize(1024))
        assertEquals("1.0 MB", formatByteSize(1024L * 1024L))
        assertEquals("2.5 GB", formatByteSize((2.5 * 1024 * 1024 * 1024).toLong()))
    }

    @Test
    fun negativesCollapseToZero() {
        assertEquals("0 B", formatByteSize(-42))
    }
}
