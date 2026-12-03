package com.netdiskhub.app.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** 目录行右侧与左侧的显示文案：纯函数，不依赖 Compose 运行时。 */
class EntryLabelTest {

    @Test
    fun directoryGetsAFolderPrefix() {
        val dir = RemoteEntry("documents", "/documents", true, 0L)
        assertEquals("\uD83D\uDCC1 documents", entryLabel(dir))
    }

    @Test
    fun fileKeepsItsPlainName() {
        val file = RemoteEntry("readme.md", "/readme.md", false, 1024L)
        assertEquals("readme.md", entryLabel(file))
    }

    @Test
    fun downloadingTakesPriorityOverSize() {
        val file = RemoteEntry("photo.png", "/photo.png", false, 2048L)
        assertEquals("下载中…", trailingText(file, true))
    }

    @Test
    fun fileShowsFormattedSize() {
        val file = RemoteEntry("photo.png", "/photo.png", false, 2048L)
        assertEquals(formatByteSize(2048L), trailingText(file, false))
    }

    @Test
    fun directoryHasNoTrailingText() {
        val dir = RemoteEntry("documents", "/documents", true, 4096L)
        assertEquals("", trailingText(dir, false))
    }
}
