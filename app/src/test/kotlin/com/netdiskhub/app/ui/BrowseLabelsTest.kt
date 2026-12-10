package com.netdiskhub.app.ui

import com.netdiskhub.app.ui.icons.supportedFileKinds
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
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
    @DisplayName("有空间名时标题显示空间名")
    fun titlePrefersTheSpaceName() {
        assertEquals("我的坚果云", topBarTitle("坚果云", "我的坚果云"))
        // 标题被空间名占用时，副标题负责说明是哪个网盘。
        assertEquals("坚果云", topBarSubtitle("坚果云", "我的坚果云"))
    }

    @Test
    @DisplayName("没有空间名时标题退回网盘名，且不再重复副标题")
    fun titleFallsBackToTheProviderName() {
        assertEquals("坚果云", topBarTitle("坚果云", null))
        assertEquals("", topBarSubtitle("坚果云", null))
        assertEquals("坚果云", topBarTitle("坚果云", "   "))
    }

    @Test
    @DisplayName("网盘名与空间名都为空时给出默认标题")
    fun emptyNamesProduceADefaultTitle() {
        assertEquals("网盘", topBarTitle("", null))
        assertEquals("网盘", topBarTitle("  ", ""))
    }

    @Test
    @DisplayName("副标题只在标题被空间名占用时出现，避免重复表达")
    fun subtitleOnlyAppearsWhenTheTitleIsTheSpaceName() {
        assertEquals("坚果云", topBarSubtitle(" 坚果云 ", "工作空间"))
        assertEquals("", topBarSubtitle("坚果云", null))
    }

    @Test
    @DisplayName("空间菜单把默认空间标出来")
    fun defaultSpaceIsMarkedInTheMenu() {
        assertEquals("我的坚果云（默认）", spaceMenuLabel(space("s1", "我的坚果云", true)))
        assertEquals("团队空间", spaceMenuLabel(space("s2", "团队空间")))
    }

    @Test
    @DisplayName("排序按钮只在选中项上带方向箭头")
    fun onlyTheSelectedSortOptionCarriesADirection() {
        assertEquals("名称 \u2191", sortButtonLabel(SortOption.NAME, true, true))
        assertEquals("名称 \u2193", sortButtonLabel(SortOption.NAME, true, false))
        assertEquals("大小", sortButtonLabel(SortOption.SIZE, false, true))
        assertEquals("时间", sortButtonLabel(SortOption.MODIFIED, false, false))
    }

    @Test
    @DisplayName("方向后缀与升降序一一对应")
    fun directionSuffixMatchesAscending() {
        assertEquals(" \u2191", sortDirectionSuffix(true))
        assertEquals(" \u2193", sortDirectionSuffix(false))
    }

    @Test
    @DisplayName("根目录不显示路径条，避免与顶栏标题重复")
    fun pathTrailIsHiddenAtTheRoot() {
        assertFalse(shouldShowTrail(false))
        assertTrue(shouldShowTrail(true))
    }

    @Test
    @DisplayName("刷新按钮的无障碍描述随加载状态变化")
    fun refreshLabelReflectsProgress() {
        assertEquals("刷新", refreshActionLabel(false))
        assertEquals("正在刷新", refreshActionLabel(true))
    }

    @Test
    @DisplayName("每种文件类型都有图标，包括文件夹")
    fun everyFileKindHasAnIcon() {
        assertEquals(FileKind.values().toSet(), supportedFileKinds())
    }

    @Test
    @DisplayName("类型判定与图标映射对同一文件名给出一致结论")
    fun fileNameMapsToAKindThatHasAnIcon() {
        val kind = kindOf(entry("report.pdf").name, isDirectory = false)
        assertEquals(FileKind.PDF, kind)
        assertTrue(supportedFileKinds().contains(kind))
        assertEquals(FileKind.FOLDER, kindOf("documents", isDirectory = true))
    }
}