package com.netdiskhub.app.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("目录层级栈")
class DirectoryTrailTest {

    @Test
    fun rootIsTheStartingPoint() {
        assertEquals(ROOT_PATH, currentPathOf(rootTrail()))
        assertEquals(1, rootTrail().size)
        assertFalse(rootTrail().size > 1)
    }

    @Test
    fun descendingAppendsTheProviderPathVerbatim() {
        val trail = descending(rootTrail(), "/documents")
        assertEquals("/documents", currentPathOf(trail))
        assertEquals(listOf("/", "/documents"), trail)
    }

    @Test
    fun ascendingNeverGoesAboveRoot() {
        assertEquals(listOf("/"), ascending(rootTrail()))
        assertEquals(listOf("/"), ascending(listOf("/", "/documents")))
    }

    @Test
    fun canGoUpOnlyBelowRoot() {
        val state = AppUiState()
        assertFalse(state.canGoUp)
        assertTrue(state.copy(trail = listOf("/", "/documents")).canGoUp)
    }
}
