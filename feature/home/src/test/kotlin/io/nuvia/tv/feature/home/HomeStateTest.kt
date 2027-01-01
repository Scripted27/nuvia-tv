package io.nuvia.tv.feature.home

import io.nuvia.tv.model.AppId
import io.nuvia.tv.model.CatalogFailure
import io.nuvia.tv.model.CatalogSnapshot
import io.nuvia.tv.model.LauncherApp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HomeStateTest {
    private val video = LauncherApp(AppId("a.video", ".Main"), "Vidéo")
    private val music = LauncherApp(AppId("a.music", ".Main"), "Musique")

    @Test fun loadingAndUnavailableAreNotEmpty() {
        assertEquals(HomeUiState.Loading, resolveHomeState(CatalogSnapshot.Loading, emptySet()))
        assertEquals(
            HomeUiState.Unavailable(CatalogFailure.ACCESS_DENIED),
            resolveHomeState(CatalogSnapshot.Unavailable(CatalogFailure.ACCESS_DENIED), emptySet()),
        )
    }

    @Test fun emptyCatalogIsEmpty() {
        assertEquals(HomeUiState.Empty, resolveHomeState(CatalogSnapshot.Ready(emptyList()), emptySet()))
    }

    @Test fun favoritesKeepCallerOrderAndDropMissing() {
        val state = resolveHomeState(
            CatalogSnapshot.Ready(listOf(video, music)),
            linkedSetOf(music.stableKey(), "missing/.Main", video.stableKey()),
        )
        assertTrue(state is HomeUiState.Ready)
        assertEquals(listOf(music, video), state.favorites)
        assertEquals(2, state.appCount)
    }

    @Test fun focusRestoreExactNeighborAndEmpty() {
        val keys = listOf("a", "b", "c")
        assertEquals(1, restoreFocusIndex(keys, "b", 0))
        assertEquals(1, restoreFocusIndex(listOf("a", "c"), "b", 1))
        assertEquals(0, restoreFocusIndex(keys, null, -5))
        assertNull(restoreFocusIndex(emptyList(), "a", 0))
    }

    @Test fun layoutsCover7201080And4kWidths() {
        assertEquals(32, homeLayoutForWidthDp(853).horizontalMarginDp)
        assertEquals(48, homeLayoutForWidthDp(1280).horizontalMarginDp)
        assertEquals(64, homeLayoutForWidthDp(1920).horizontalMarginDp)
    }
}
