package com.netdiskhub.app.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("文件列表展示逻辑")
class FilePresentationTest {

    private fun file(name: String, size: Long = 0L, modified: Long? = null) =
        RemoteEntry(name, "/" + name, false, size, modified)

    private fun dir(name: String, modified: Long? = null) =
        RemoteEntry(name, "/" + name, true, 0L, modified)

    @Test
    fun extensionIsLowercasedAndStripped() {
        assertEquals("pdf", extensionOf("Report.PDF"))
        assertEquals("tar", extensionOf("a.b.tar"))
    }

    @Test
    fun hiddenFileHasNoExtension() {
        assertEquals("", extensionOf(".bashrc"))
    }

    @Test
    fun trailingDotIsNotAnExtension() {
        assertEquals("", extensionOf("readme."))
    }

    @Test
    fun nameWithoutDotHasNoExtension() {
        assertEquals("", extensionOf("readme"))
    }

    @Test
    fun directoryIgnoresTheExtension() {
        assertEquals(FileKind.FOLDER, kindOf("a.pdf", true))
    }

    @Test
    fun knownExtensionMapsToItsKind() {
        assertEquals(FileKind.PDF, kindOf("a.pdf", false))
        assertEquals(FileKind.IMAGE, kindOf("a.PNG", false))
    }

    @Test
    fun unknownExtensionFallsBackToOther() {
        assertEquals(FileKind.OTHER, kindOf("a.unknownext", false))
        assertEquals(FileKind.OTHER, kindOf("noext", false))
    }

    @Test
    fun everyKindHasALabelExceptFolder() {
        FileKind.values().forEach { kind ->
            val label = badgeLabel(kind)
            if (kind == FileKind.FOLDER) {
                assertEquals("", label)
            } else {
                assertTrue(label.isNotEmpty(), "缺徽标文案：" + kind)
            }
        }
    }

    @Test
    fun blankQueryKeepsEveryEntry() {
        val entries = listOf(file("a.pdf"), dir("docs"))
        assertEquals(entries, filterEntries(entries, "   "))
    }

    @Test
    fun queryMatchesNameIgnoringCase() {
        val entries = listOf(file("Report.pdf"), file("notes.txt"))
        val matched = filterEntries(entries, "rep")
        assertEquals(1, matched.size)
        assertEquals("Report.pdf", matched.first().name)
    }

    @Test
    fun queryWithoutMatchReturnsEmpty() {
        assertTrue(filterEntries(listOf(file("a.pdf")), "zzz").isEmpty())
    }

    @Test
    fun foldersAlwaysComeFirst() {
        val entries = listOf(file("aaa.txt"), dir("zzz"), file("bbb.txt"), dir("yyy"))
        val sorted = sortEntries(entries, SortOption.NAME)
        assertEquals(listOf("yyy", "zzz", "aaa.txt", "bbb.txt"), sorted.map { it.name })
    }

    @Test
    fun descendingReversesWithinEachBlock() {
        val entries = listOf(file("aaa.txt"), dir("zzz"), dir("yyy"))
        val sorted = sortEntries(entries, SortOption.NAME, ascending = false)
        assertEquals(listOf("zzz", "yyy", "aaa.txt"), sorted.map { it.name })
    }

    @Test
    fun sizeOrderingUsesBytes() {
        val entries = listOf(file("big.txt", 900L), file("small.txt", 10L))
        assertEquals(listOf("small.txt", "big.txt"), sortEntries(entries, SortOption.SIZE).map { it.name })
    }

    @Test
    fun missingModifiedTimeSortsFirst() {
        val entries = listOf(file("later.txt", 1L, 2000L), file("unknown.txt", 1L, null))
        assertEquals(listOf("unknown.txt", "later.txt"), sortEntries(entries, SortOption.MODIFIED).map { it.name })
    }

    @Test
    fun missingModifiedTimeFormatsToEmpty() {
        assertEquals("", formatModified(null))
        assertEquals("", formatModified(0L))
        assertEquals("", formatModified(-1L))
    }

    @Test
    fun presentModifiedTimeFormatsToMinutes() {
        assertEquals(16, formatModified(1_700_000_000_000L).length)
    }

    @Test
    fun busyEntryShowsDownloadingState() {
        assertEquals("下载中…", metaLine(file("a.pdf"), true))
    }

    @Test
    fun metaLineIsTheModifiedTimeOnly() {
        // 辅助行只放时间：大小已经单独占在行尾，两处都写会让 320dp 屏更挤。
        assertEquals("", metaLine(dir("docs"), false))
        assertEquals(formatModified(1_700_000_000_000L), metaLine(dir("docs", 1_700_000_000_000L), false))
        assertEquals(formatModified(1_700_000_000_000L), metaLine(file("a.pdf", 2048L, 1_700_000_000_000L), false))
    }

    @Test
    fun missingModifiedTimeLeavesTheAuxiliaryLineEmpty() {
        // 取不到时间就整行省略，不补「未知」「--」这类占位。
        assertEquals("", metaLine(file("a.pdf", 2048L, null), false))
        assertEquals("", metaLine(file("a.pdf", 2048L, 0L), false))
    }

    @Test
    fun sizeLabelOnlyAppliesToFiles() {
        assertEquals("", sizeLabel(dir("docs")))
        assertEquals(formatByteSize(2048L), sizeLabel(file("a.pdf", 2048L)))
    }

    @Test
    fun rootBreadcrumbIsAllFiles() {
        assertEquals("全部文件", breadcrumbLabel("/", true))
    }

    @Test
    fun breadcrumbUsesTheLastSegment() {
        assertEquals("documents", breadcrumbLabel("/documents", false))
        assertEquals("archive", breadcrumbLabel("/documents/archive/", false))
    }

    @Test
    fun breadcrumbWithoutSlashKeepsTheWholePath() {
        assertEquals("documents", breadcrumbLabel("documents", false))
    }

    @Test
    fun emptyBreadcrumbFallsBackToThePath() {
        assertEquals("/", breadcrumbLabel("/", false))
    }

    @Test
    fun emptyMessageDependsOnTheQuery() {
        assertEquals("这个目录还没有文件", emptyMessage(""))
        assertEquals("没有找到匹配「abc」的文件", emptyMessage(" abc "))
    }

    @Test
    fun countLabelShowsMatchesWhileSearching() {
        assertEquals("共 5 项", countLabel(5, 5, false))
        assertEquals("匹配 2 项", countLabel(5, 2, true))
    }

    @Test
    fun emptyDirectoryHasNoCountLabel() {
        // 空目录已经有空态文案，再挂一行「共 0 项」只是噪音。
        assertEquals("", countLabel(0, 0, false))
        assertEquals("匹配 0 项", countLabel(0, 0, true))
    }

    @Test
    fun everySortOptionHasALabel() {
        SortOption.values().forEach { option ->
            assertTrue(sortLabel(option).isNotEmpty())
        }
    }
}