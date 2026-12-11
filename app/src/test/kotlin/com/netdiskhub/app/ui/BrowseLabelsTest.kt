package com.netdiskhub.app.ui

import com.netdiskhub.app.ui.icons.supportedFileKinds
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 浏览页纯文本规则的宿主机断言。
 *
 * 这些规则决定顶栏两行写什么、位置菜单怎么分组、溢出菜单每项叫什么，
 * 属于「不看截图也能判断对错」的部分，所以在 JVM 上直接测。
 */
@DisplayName("浏览页文本规则")
class BrowseLabelsTest {

    private fun space(id: String, name: String, isDefault: Boolean = false) =
        SpaceEntry(id = id, name = name, isDefault = isDefault)

    private val spaces = listOf(
        space("s1", "我的坚果云", isDefault = true),
        space("s2", "团队空间"),
    )

    @Test
    fun rootTitleUsesTheSpaceName() {
        assertEquals("我的坚果云", browserTitle("坚果云", "我的坚果云", listOf("/")))
    }

    @Test
    fun subdirectoryTitleUsesTheDirectoryName() {
        // 进入子目录后主行改成目录名，空间名退到副行，位置只在这一条顶栏表达。
        assertEquals("documents", browserTitle("坚果云", "我的坚果云", listOf("/", "/documents")))
        assertEquals("archive", browserTitle("坚果云", null, listOf("/", "/documents", "/documents/archive")))
    }

    @Test
    fun titleFallsBackToTheProviderName() {
        assertEquals("坚果云", browserTitle("坚果云", null, listOf("/")))
        assertEquals("坚果云", browserTitle("坚果云", "   ", listOf("/")))
    }

    @Test
    fun emptyNamesProduceADefaultTitle() {
        assertEquals("网盘", browserTitle("", null, listOf("/")))
        assertEquals("网盘", browserTitle("  ", "", listOf("/")))
    }

    @Test
    fun rootLocationShowsTheProviderNameOnce() {
        // 主行是空间名时副行补网盘名；主行已经就是网盘名时不重复。
        assertEquals("坚果云", browserLocation("坚果云", "我的坚果云", listOf("/")))
        assertEquals("", browserLocation("坚果云", null, listOf("/")))
    }

    @Test
    fun subdirectoryLocationListsAncestors() {
        assertEquals("坚果云 / 全部文件", browserLocation("坚果云", "我的坚果云", listOf("/", "/documents")))
        assertEquals("坚果云 / 全部文件 / documents", browserLocation("坚果云", null, listOf("/", "/documents", "/documents/archive")))
    }

    @Test
    fun onlyOneSpaceMeansNoSpaceSelector() {
        assertNull(currentSpaceName(listOf(spaces.first()), "s1"))
        assertEquals("我的坚果云", currentSpaceName(spaces, "s1"))
    }

    @Test
    fun unknownCurrentSpaceFallsBackToTheFirstOne() {
        assertEquals("我的坚果云", currentSpaceName(spaces, "missing"))
        assertEquals("我的坚果云", currentSpaceName(spaces, null))
    }

    @Test
    fun defaultSpaceIsMarkedInTheMenu() {
        assertEquals("我的坚果云（默认）", spaceMenuLabel(space("s1", "我的坚果云", true)))
        assertEquals("团队空间", spaceMenuLabel(space("s2", "团队空间")))
    }

    @Test
    fun onlyTheSelectedSortOptionCarriesADirection() {
        assertEquals("按名称排序 \u2191", sortMenuItemLabel(SortOption.NAME, true, true))
        assertEquals("按名称排序 \u2193", sortMenuItemLabel(SortOption.NAME, true, false))
        assertEquals("按大小排序", sortMenuItemLabel(SortOption.SIZE, false, true))
        assertEquals("按时间排序", sortMenuItemLabel(SortOption.MODIFIED, false, false))
    }

    @Test
    fun directionSuffixMatchesAscending() {
        assertEquals(" \u2191", sortDirectionSuffix(true))
        assertEquals(" \u2193", sortDirectionSuffix(false))
    }

    @Test
    fun everySortOptionHasAMenuLabel() {
        SortOption.values().forEach { option ->
            assertTrue(sortMenuItemLabel(option, false, true).startsWith("按"))
        }
    }

    @Test
    fun logoutIsConfirmedBeforeItHappens() {
        assertEquals("退出登录", logoutMenuItem())
        assertEquals("退出登录？", confirmLogoutTitle())
        assertTrue(confirmLogoutMessage().isNotEmpty())
    }

    @Test
    fun searchLabelsAreDistinct() {
        assertEquals("搜索当前目录", searchHint())
        assertEquals("搜索文件", searchActionLabel())
        assertEquals("退出搜索", closeSearchLabel())
        assertEquals("更多操作", moreActionsLabel())
    }

    @Test
    fun refreshLabelReflectsProgress() {
        assertEquals("刷新", refreshActionLabel(false))
        assertEquals("正在刷新", refreshActionLabel(true))
    }

    @Test
    fun loadMoreLabelReflectsProgress() {
        assertEquals("加载更多", loadMoreLabel(false))
        assertEquals("正在加载更多", loadMoreLabel(true))
    }

    @Test
    fun everyFileKindHasAnIcon() {
        assertEquals(FileKind.values().toSet(), supportedFileKinds())
    }

    @Test
    fun fileNameMapsToAKindThatHasAnIcon() {
        val kind = kindOf("report.pdf", isDirectory = false)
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
