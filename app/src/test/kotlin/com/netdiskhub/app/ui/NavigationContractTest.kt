package com.netdiskhub.app.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * T-208 统一文件树导航：Step 0 冻结的契约。
 *
 * 这里只断言契约本身（导航态、返回目标、搜索范围、条目类型与可用操作），
 * 不碰 AppController 的状态搬运 —— 那部分在 Step 1 之后另行验收。
 *
 * 全部是宿主机 JVM 可跑的纯函数断言，不需要模拟器，也不加载任何 .so。
 */
@DisplayName("统一文件树导航契约")
class NavigationContractTest {

    // ---- 返回语义：目录 → 上一级；空间根 → 虚拟根；虚拟根 → 退出应用 ----

    @Test
    fun hubRootBackTargetExitsTheApp() {
        assertEquals(BackTarget.ExitApp, backTarget(NavState.HubRoot))
    }

    @Test
    fun spaceRootBackTargetReturnsToHubRoot() {
        assertEquals(
            BackTarget.Navigate(NavState.HubRoot),
            backTarget(NavState.SpaceRoot("space-a")),
        )
    }

    @Test
    fun firstLevelDirectoryBackTargetReturnsToItsSpaceRoot() {
        assertEquals(
            BackTarget.Navigate(NavState.SpaceRoot("space-a")),
            backTarget(NavState.RemoteDirectory("space-a", "/documents")),
        )
    }

    @Test
    fun nestedDirectoryBackTargetReturnsToTheParentDirectory() {
        assertEquals(
            BackTarget.Navigate(NavState.RemoteDirectory("space-a", "/documents")),
            backTarget(NavState.RemoteDirectory("space-a", "/documents/archive")),
        )
    }

    // ---- 搜索范围：虚拟根目录没有搜索入口 ----

    @Test
    fun canSearchIsFalseOnlyAtHubRoot() {
        assertFalse(canSearch(NavState.HubRoot))
        assertTrue(canSearch(NavState.SpaceRoot("space-a")))
        assertTrue(canSearch(NavState.RemoteDirectory("space-a", "/documents")))
    }

    // ---- 条目类型与可用操作：类型决定权限，不看名称 ----

    @Test
    fun spaceEntryOnlyOffersEnter() {
        assertEquals(setOf(EntryAction.ENTER), availableActions(SpaceEntry("space-a", "我的文件", true)))
    }

    @Test
    fun remoteDirectoryEntryOffersEnterOnly() {
        val directory = RemoteDirectoryEntry("space-a", "documents", "/documents", isDirectory = true)
        assertEquals(setOf(EntryAction.ENTER), availableActions(directory))
    }

    @Test
    fun remoteFileEntryOffersDownloadOnly() {
        val file = RemoteDirectoryEntry("space-a", "note.txt", "/note.txt", isDirectory = false, sizeBytes = 12L)
        assertEquals(setOf(EntryAction.DOWNLOAD), availableActions(file))
    }

    @Test
    fun spaceEntriesNeverCarryDirectoryOperations() {
        val actions = availableActions(SpaceEntry("space-a", "documents", false))
        assertFalse(actions.contains(EntryAction.RENAME))
        assertFalse(actions.contains(EntryAction.MOVE))
        assertFalse(actions.contains(EntryAction.DELETE))
    }

    // ---- 状态到条目的映射：虚拟根只列空间，空间内只列远端条目 ----

    @Test
    fun hubRootListsEverySpaceAsItsOwnEntryType() {
        val state = AppUiState(
            nav = NavState.HubRoot,
            spaces = listOf(SpaceEntry("space-a", "个人", true), SpaceEntry("space-b", "团队", false)),
            entries = listOf(RemoteEntry("stale.txt", "/stale.txt", false, 1L)),
        )
        assertEquals(2, state.navEntries.size)
        assertTrue(state.navEntries.all { it is SpaceEntry })
        assertFalse(state.navEntries.any { it is RemoteDirectoryEntry })
    }

    @Test
    fun spaceDirectoryListsRemoteEntriesOfThatSpace() {
        val state = AppUiState(
            nav = NavState.RemoteDirectory("space-a", "/documents"),
            entries = listOf(RemoteEntry("note.txt", "/documents/note.txt", false, 12L)),
        )
        val entries = state.navEntries
        assertEquals(1, entries.size)
        assertTrue(entries.single() is RemoteDirectoryEntry)
        assertEquals("space-a", (entries.single() as RemoteDirectoryEntry).spaceId)
        assertEquals("/documents/note.txt", (entries.single() as RemoteDirectoryEntry).path)
    }

    @Test
    fun spaceRootListsRemoteEntriesOfTheEnteredSpace() {
        val state = AppUiState(
            nav = NavState.SpaceRoot("space-b"),
            entries = listOf(RemoteEntry("docs", "/docs", true, 0L)),
        )
        val entries = state.navEntries
        assertEquals(1, entries.size)
        assertEquals("space-b", (entries.single() as RemoteDirectoryEntry).spaceId)
        assertEquals(setOf(EntryAction.ENTER), availableActions(entries.single()))
    }

    @Test
    fun hubRootIgnoresTheQueryWhenListingSpaceEntries() {
        val state = AppUiState(
            nav = NavState.HubRoot,
            query = "zzz",
            spaces = listOf(SpaceEntry("space-a", "个人", true)),
        )
        assertEquals(1, state.navEntries.size)
    }

    // ---- 辅助纯函数 ----

    @Test
    fun spaceIdOfIsNullAtHubRoot() {
        assertNull(spaceIdOf(NavState.HubRoot))
        assertEquals("space-a", spaceIdOf(NavState.SpaceRoot("space-a")))
        assertEquals("space-a", spaceIdOf(NavState.RemoteDirectory("space-a", "/documents")))
    }

    @Test
    fun remoteEntryConversionKeepsTheProviderPathVerbatim() {
        val converted = RemoteEntry("a.txt", "/x/a.txt", false, 7L, 1000L).asRemoteDirectoryEntry("space-a")
        assertEquals("/x/a.txt", converted.path)
        assertEquals("space-a", converted.spaceId)
        assertEquals(1000L, converted.modifiedMs)
    }

    @Test
    fun parentPathStopsAtTheRoot() {
        assertNull(parentRemotePath("/"))
        assertNull(parentRemotePath(""))
        assertNull(parentRemotePath("/documents"))
        assertEquals("/documents", parentRemotePath("/documents/archive"))
    }

    // ---- 层级栈由导航态派生：位置菜单的祖先项依赖它，两份真相会少一层 ----

    @Test
    fun trailForTheHubRootIsJustTheRoot() {
        assertEquals(rootTrail(), trailFor(NavState.HubRoot, listOf(ROOT_PATH, "/documents")))
        assertEquals(
            rootTrail(),
            trailFor(NavState.SpaceRoot("space-a"), listOf(ROOT_PATH, "/documents")),
        )
    }

    @Test
    fun trailExtendsWhenTheDirectoryIsNew() {
        assertEquals(
            listOf(ROOT_PATH, "/documents"),
            trailFor(NavState.RemoteDirectory("space-a", "/documents"), rootTrail()),
        )
        assertEquals(
            listOf(ROOT_PATH, "/documents", "/documents/archive"),
            trailFor(
                NavState.RemoteDirectory("space-a", "/documents/archive"),
                listOf(ROOT_PATH, "/documents"),
            ),
        )
    }

    @Test
    fun trailTruncatesWhenGoingBack() {
        assertEquals(
            listOf(ROOT_PATH, "/documents"),
            trailFor(
                NavState.RemoteDirectory("space-a", "/documents"),
                listOf(ROOT_PATH, "/documents", "/documents/archive"),
            ),
        )
    }

    @Test
    fun trailRebuildsAncestorsWhenTheDirectoryIsNotOnTheStack() {
        // 直接跳进一个没走过的深层目录（例如以后从搜索结果定位）：祖先必须按路径补齐，
        // 不能只把当前目录追加在末尾，否则位置菜单里的「父目录」会排到子目录后面。
        assertEquals(
            listOf(ROOT_PATH, "/a", "/a/b", "/a/b/c"),
            trailFor(NavState.RemoteDirectory("space-a", "/a/b/c"), rootTrail()),
        )
    }

    @Test
    fun ancestorsStopAtTheRoot() {
        assertEquals(rootTrail(), ancestorsOf("/documents"))
        assertEquals(listOf(ROOT_PATH, "/a", "/a/b"), ancestorsOf("/a/b/c"))
    }

    @Test
    fun trailEndsAtTheCurrentDirectory() {
        val trail = trailFor(
            NavState.RemoteDirectory("space-a", "/documents/archive"),
            listOf(ROOT_PATH, "/documents"),
        )
        // 栈顶必须就是当前目录：位置菜单取 dropLast(1)，差一层就会少一个祖先。
        assertEquals("/documents/archive", trail.last())
        assertEquals(listOf(ROOT_PATH, "/documents"), trail.dropLast(1))
    }

    @Test
    fun providerPathMatchesTheNavState() {
        assertNull(providerPathOf(NavState.HubRoot))
        assertEquals(ROOT_PATH, providerPathOf(NavState.SpaceRoot("space-a")))
        assertEquals(
            "/documents",
            providerPathOf(NavState.RemoteDirectory("space-a", "/documents")),
        )
    }

    @Test
    fun trailToNavKeepsTheSpaceIdentity() {
        assertEquals(
            NavState.SpaceRoot("space-a"),
            navStateForTrail(rootTrail(), "space-a"),
        )
        assertEquals(
            NavState.RemoteDirectory("space-a", "/documents"),
            navStateForTrail(listOf(ROOT_PATH, "/documents"), "space-a"),
        )
        // 不认识空间时不猜一个：返回 null，调用方保持原状。
        assertNull(navStateForTrail(rootTrail(), null))
    }
}

/*
 * 状态层的接线断言在 AppNavigationTest（同一包）：本文件只锁契约，
 * 「点空间 / 返回 / 跳转之后 nav 与 trail 实际变成什么」由那边覆盖。
 */
