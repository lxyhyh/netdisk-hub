package com.netdiskhub.app.ui

import com.netdiskhub.app.ui.icons.supportedFileKinds
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 浏览页纯文本规则与图标映射的宿主机断言。
 *
 * 这些规则决定顶栏显示什么、排序按钮写什么、什么时候显示路径条，
 * 属于「不看截图也能判断对错」的部分，所以在 JVM 上直接测。
 */
@DisplayName("浏览页文本规则")
class BrowseLabelsTest {

    private fun space(id: String, name: String, isDefault: Boolean = false) =
        SpaceEntry(id = id, name = name, isDefault = isDefault)

    private fun entry(name: String, isDirectory: Boolean = false) =
        RemoteEntry(
            name = name,
            path = "/" + name,
            isDirectory = isDirectory,
            sizeBytes = 1024L,
            modifiedMs = null,
        )

    @Test
    fun titlePrefersTheSpaceName() {
        assertEquals("我的坚果云", topBarTitle("坚果云", "我的坚果云"))
        // 标题被空间名占用时，副标题负责说明是哪个网盘。
        assertEquals("坚果云", topBarSubtitle("坚果云", "我的坚果云"))
    }

    @Test
    fun titleFallsBackToTheProviderName() {
        assertEquals("坚果云", topBarTitle("坚果云", null))
        assertEquals("", topBarSubtitle("坚果云", null))
        assertEquals("坚果云", topBarTitle("坚果云", "   "))
    }

    @Test
    fun emptyNamesProduceADefaultTitle() {
        assertEquals("网盘", topBarTitle("", null))
        assertEquals("网盘", topBarTitle("  ", ""))
    }

    @Test
    fun subtitleOnlyAppearsWhenTheTitleIsTheSpaceName() {
        assertEquals("坚果云", topBarSubtitle(" 坚果云 ", "工作空间"))
        assertEquals("", topBarSubtitle("坚果云", null))
    }

    @Test
    fun defaultSpaceIsMarkedInTheMenu() {
        assertEquals("我的坚果云（默认）", spaceMenuLabel(space("s1", "我的坚果云", true)))
        assertEquals("团队空间", spaceMenuLabel(space("s2", "团队空间")))
    }

    @Test
    fun onlyTheSelectedSortOptionCarriesADirection() {
        assertEquals("名称 \u2191", sortButtonLabel(SortOption.NAME, true, true))
        assertEquals("名称 \u2193", sortButtonLabel(SortOption.NAME, true, false))
        assertEquals("大小", sortButtonLabel(SortOption.SIZE, false, true))
        assertEquals("时间", sortButtonLabel(SortOption.MODIFIED, false, false))
    }

    @Test
    fun directionSuffixMatchesAscending() {
        assertEquals(" \u2191", sortDirectionSuffix(true))
        assertEquals(" \u2193", sortDirectionSuffix(false))
    }

    @Test
    fun pathTrailIsHiddenAtTheRoot() {
        assertFalse(shouldShowTrail(false))
        assertTrue(shouldShowTrail(true))
    }

    @Test
    fun refreshLabelReflectsProgress() {
        assertEquals("刷新", refreshActionLabel(false))
        assertEquals("正在刷新", refreshActionLabel(true))
    }

    @Test
    fun everyFileKindHasAnIcon() {
        assertEquals(FileKind.values().toSet(), supportedFileKinds())
    }

    @Test
    fun fileNameMapsToAKindThatHasAnIcon() {
        val kind = kindOf(entry("report.pdf").name, isDirectory = false)
        assertEquals(FileKind.PDF, kind)
        assertTrue(supportedFileKinds().contains(kind))
        assertEquals(FileKind.FOLDER, kindOf("documents", isDirectory = true))
    }

    @Test
    fun trimmedSpaceNameTreatsBlankAsAbsent() {
        assertNull(trimmedSpaceName(null))
        assertNull(trimmedSpaceName("   "))
        assertEquals("我的坚果云", trimmedSpaceName("  我的坚果云  "))
    }

    @Test
    fun providerFallbackNeverReturnsAnEmptyTitle() {
        assertEquals("坚果云", providerFallback(" 坚果云 "))
        assertEquals("网盘", providerFallback("   "))
    }
}