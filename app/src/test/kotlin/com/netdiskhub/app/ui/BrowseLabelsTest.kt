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
 * 这些规则决定顶栏两行写什么、位置菜单列什么、列表行怎么拼、空态怎么说，
 * 属于「不看截图也能判断对错」的部分，所以在 JVM 上直接测。
 * T-208 之后位置只有一处（顶栏主行 + 副行），空间不再是可切换的菜单项：
 * 它是虚拟根目录里的一个文件夹条目。
 */
@DisplayName("浏览页文本规则")
class BrowseLabelsTest {

    private fun space(id: String, name: String, isDefault: Boolean = false) =
        SpaceEntry(id = id, name = name, isDefault = isDefault)

    private val spaces = listOf(
        space("s1", "我的坚果云", isDefault = true),
        space("s2", "团队空间"),
    )

    private fun hubState(available: List<SpaceEntry> = spaces) = AppUiState(
        loggedIn = true,
        providerName = "坚果云",
        spaces = available,
        nav = NavState.HubRoot,
    )

    private fun spaceRootState(
        spaceId: String = "s1",
        trail: List<String> = listOf("/"),
        entries: List<RemoteEntry> = emptyList(),
    ) = AppUiState(
        loggedIn = true,
        providerName = "坚果云",
        spaces = spaces,
        currentSpaceId = spaceId,
        trail = trail,
        entries = entries,
        nav = if (trail.size <= 1) {
            NavState.SpaceRoot(spaceId)
        } else {
            NavState.RemoteDirectory(spaceId, trail.last())
        },
    )

    private fun remote(name: String, isDirectory: Boolean = false, modified: Long? = null) =
        RemoteEntry(name, "/documents/" + name, isDirectory, 0L, modified)

    @Test
    fun rootTitleUsesTheSpaceName() {
        // 空间根目录 = 进入某个空间后的首屏：主行就是空间名。
        assertEquals("我的坚果云", locationText(spaceRootState()).title)
    }

    @Test
    fun hubRootTitleIsTheVirtualRootName() {
        val text = locationText(hubState())
        assertEquals(HUB_ROOT_NAME, text.title)
        // 副行留空：不再重复「我的文件」，位置只表达一次。
        assertEquals("", text.subtitle)
    }

    @Test
    fun subdirectoryTitleUsesTheDirectoryName() {
        // 进入子目录后主行改成目录名，空间名退到副行，位置只在这一条顶栏表达。
        val text = locationText(spaceRootState(trail = listOf("/", "/documents")))
        assertEquals("documents", text.title)
        assertEquals("我的文件 / 我的坚果云", text.subtitle)
    }

    @Test
    fun titleFallsBackToTheProviderName() {
        val state = spaceRootState(spaceId = "missing")
        assertEquals("坚果云", locationText(state).title)
    }

    @Test
    fun emptyNamesProduceADefaultTitle() {
        val state = AppUiState(providerName = "", nav = NavState.SpaceRoot("s1"))
        assertEquals("网盘", locationText(state).title)
    }

    @Test
    fun rootLocationShowsTheProviderNameOnce() {
        // 位置只在顶栏表达一次：空间根目录的副行是「我的文件 / 空间名」，
        // 虚拟根目录的副行留空，任何一处都不重复写同一个词。
        assertEquals("我的文件 / 我的坚果云", locationText(spaceRootState()).subtitle)
        assertEquals("", locationText(hubState()).subtitle)
    }

    @Test
    fun subdirectoryLocationListsAncestors() {
        // 副行是各级祖先，不含当前目录，避免与主行重复。
        val text = locationText(spaceRootState(trail = listOf("/", "/documents", "/documents/archive")))
        assertEquals("archive", text.title)
        assertEquals("我的文件 / 我的坚果云 / documents", text.subtitle)
    }

    @Test
    fun onlyOneSpaceMeansNoSpaceSelector() {
        // 只有一个空间时也没有任何「选择空间」的入口：它照样是根目录里的一个普通条目，
        // 顶栏在根目录下不写副行，界面里不存在第二套空间切换控件。
        val state = hubState(available = listOf(space("s1", "我的坚果云", isDefault = true)))
        assertEquals("", locationText(state).subtitle)
        assertEquals(1, state.navEntries.size)
        assertTrue(state.navEntries.single() is SpaceEntry)
    }

    @Test
    fun unknownCurrentSpaceFallsBackToTheFirstOne() {
        // 空间列表还没到、或该空间已被移除时，顶栏不留空标题：退回网盘名。
        assertEquals("坚果云", spaceDisplayName(spaceRootState(spaceId = "missing"), "missing"))
        assertEquals("坚果云", spaceDisplayName(hubState(), ""))
        assertEquals("坚果云", locationText(spaceRootState(spaceId = "missing")).title)
    }

    @Test
    fun directoryTitleNeverShowsABareSlash() {
        // 路径没有可用末段时退回空间名，主行不会出现裸 "/"。
        assertEquals("我的坚果云", directoryTitle("/", "我的坚果云"))
        assertEquals("documents", directoryTitle("/documents", "我的坚果云"))
    }

    @Test
    fun defaultSpaceIsMarkedInHubRoot() {
        // 虚拟根目录里的条目名：默认空间带标记，非默认空间不带。
        assertEquals("我的坚果云（默认）", hubEntryLabel(space("s1", "我的坚果云", true)))
        assertEquals("团队空间", hubEntryLabel(space("s2", "团队空间")))
    }

    @Test
    fun hubRootHasNoLocationMenu() {
        // 虚拟根目录没有更上层：不弹菜单，界面也据此不画尾部小三角。
        assertTrue(locationMenuItems(hubState()).isEmpty())
    }

    @Test
    fun spaceRootMenuOnlyOffersTheHubRoot() {
        // 空间根目录只有「我的文件」一项；菜单里不再有「空间」小节。
        val items = locationMenuItems(spaceRootState())
        assertEquals(listOf("我的文件"), items.map { it.label })
        assertEquals(LocationTarget.HubRoot, items.single().target)
    }

    @Test
    fun nestedDirectoryMenuListsEveryAncestor() {
        val items = locationMenuItems(spaceRootState(trail = listOf("/", "/documents", "/documents/archive")))
        // 当前目录不列，只列「我的文件」+ 各级祖先。
        assertEquals(listOf("我的文件", "我的坚果云", "documents"), items.map { it.label })
        assertEquals(LocationTarget.Ancestor(0), items[1].target)
        assertEquals(LocationTarget.Ancestor(1), items[2].target)
    }

    @Test
    fun backLabelFromDirectorySaysPreviousLevel() {
        assertEquals("返回上一级", backActionLabel(NavState.RemoteDirectory("s1", "/documents")))
    }

    @Test
    fun backLabelAtHubRootMeansExitingTheApp() {
        // 虚拟根目录不显示返回箭头；这条文案只作兜底，但不能自相矛盾地说「上一级」。
        assertEquals("退出应用", backActionLabel(NavState.HubRoot))
    }

    @Test
    fun backLabelFromSpaceRootNamesTheHubRoot() {
        // 空间根目录的返回箭头不是「上一级」，而是回到虚拟根目录，文案要说得清。
        assertEquals("返回我的文件", backActionLabel(NavState.SpaceRoot("s1")))
    }

    @Test
    fun hubRootEmptyStateTalksAboutSpaces() {
        // 虚拟根目录为空 ≠ 这个目录没有文件：说「没有空间」，并给可执行的下一步。
        assertEquals("还没有可用的网盘空间", emptyTitle(NavState.HubRoot, ""))
        assertTrue(emptyDetail(NavState.HubRoot).contains("刷新"))
    }

    @Test
    fun directoryEmptyStateKeepsTheQueryMessage() {
        assertEquals("这个目录还没有文件", emptyTitle(NavState.SpaceRoot("s1"), ""))
        assertEquals("没有找到匹配「abc」的文件", emptyTitle(NavState.SpaceRoot("s1"), " abc "))
        assertTrue(emptyDetail(NavState.SpaceRoot("s1")).contains("下拉"))
    }

    @Test
    fun hubRowRendersSpaceEntriesAsFolders() {
        // 空间条目与普通文件夹同构：文件夹图标（FOLDER）+ 右箭头，没有大小与时间。
        val row = hubRowOf(space("s1", "我的坚果云", true), busy = false)
        assertEquals("我的坚果云（默认）", row.label)
        assertTrue(row.isDirectory)
        assertEquals(FileKind.FOLDER, kindOf(row.label, row.isDirectory))
        assertEquals("", row.meta)
        assertEquals("", row.size)
    }

    @Test
    fun hubRowKeepsRemoteMetadata() {
        val entry = remote("report.pdf", modified = 1_700_000_000_000L).asRemoteDirectoryEntry("s1")
        val row = hubRowOf(entry, busy = false)
        assertEquals("report.pdf", row.label)
        assertFalse(row.isDirectory)
        assertEquals(FileKind.PDF, kindOf(row.label, row.isDirectory))
        assertEquals(formatModified(1_700_000_000_000L), row.meta)
        assertEquals(formatByteSize(0L), row.size)
    }

    @Test
    fun spaceEntryClickEntersThatSpace() {
        // 点空间条目 = 进入该空间根目录，不是「切换空间后再进目录」的两段式流程。
        assertEquals(EntryIntent.EnterSpace("s1"), entryIntentOf(space("s1", "我的坚果云", true)))
    }

    @Test
    fun remoteEntryClickOpensThatRemoteEntry() {
        val entry = remote("documents", isDirectory = true).asRemoteDirectoryEntry("s1")
        val intent = entryIntentOf(entry)
        assertTrue(intent is EntryIntent.OpenRemote)
        assertEquals("/documents/documents", (intent as EntryIntent.OpenRemote).entry.path)
    }

    @Test
    fun hubEntriesUseTheirOwnKeys() {
        // 空间与远端条目的 key 不共用命名空间，避免同名条目在列表里互相顶掉。
        assertEquals("space:s1", entryKey(space("s1", "我的坚果云")))
        assertEquals("remote:/a.txt", entryKey(RemoteDirectoryEntry("s1", "a.txt", "/a.txt", false)))
        assertNull(entryPathOf(space("s1", "我的坚果云")))
        assertEquals("/a.txt", entryPathOf(RemoteDirectoryEntry("s1", "a.txt", "/a.txt", false)))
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
