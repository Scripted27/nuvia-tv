package io.nuvia.tv.feature.apps

import io.nuvia.tv.model.AppId
import io.nuvia.tv.model.CatalogFailure
import io.nuvia.tv.model.CatalogSnapshot
import io.nuvia.tv.model.LauncherApp
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppsStateTest {
    private fun app(pkg: String, label: String) = LauncherApp(AppId(pkg, ".Main"), label)

    @Test fun unavailableIsNotEmpty() {
        assertEquals(
            AppsUiState.Unavailable(CatalogFailure.PLATFORM_UNAVAILABLE),
            resolveAppsState(CatalogSnapshot.Unavailable(CatalogFailure.PLATFORM_UNAVAILABLE), emptySet()),
        )
        assertEquals(AppsUiState.Empty, resolveAppsState(CatalogSnapshot.Ready(emptyList()), emptySet()))
    }

    @Test fun readySortsDeduplicatesAndScopesFavorites() {
        val state = resolveAppsState(
            CatalogSnapshot.Ready(listOf(app("b", "Zèbre"), app("a", "Alpha"), app("a", "Alpha"))),
            setOf("a/.Main", "missing/.Main"),
            Locale.FRENCH,
        )
        assertTrue(state is AppsUiState.Ready)
        assertEquals(listOf("Alpha", "Zèbre"), state.apps.map { it.label })
        assertEquals(setOf("a/.Main"), state.favoriteKeys)
    }

    @Test fun toggleFavoriteRoundTrip() {
        assertEquals(setOf("a"), toggleFavorite(emptySet(), "a"))
        assertEquals(emptySet(), toggleFavorite(setOf("a"), "a"))
    }

    @Test fun gridMovementClampsAtEveryBorder() {
        // Grille 3 colonnes, 7 éléments : indices 0..6.
        assertEquals(0, moveGridFocus(0, 7, 3, GridDirection.LEFT))
        assertEquals(2, moveGridFocus(2, 7, 3, GridDirection.RIGHT))
        assertEquals(1, moveGridFocus(1, 7, 3, GridDirection.UP))
        assertEquals(6, moveGridFocus(6, 7, 3, GridDirection.DOWN))
        assertEquals(6, moveGridFocus(3, 7, 3, GridDirection.DOWN))
        assertEquals(4, moveGridFocus(5, 7, 3, GridDirection.LEFT))
        assertEquals(5, moveGridFocus(2, 7, 3, GridDirection.DOWN))
    }

    @Test fun focusRestoreAfterRemovalUsesNeighbor() {
        assertEquals(1, restoreAppsFocusIndex(listOf("a", "c"), "b", 1))
        assertNull(restoreAppsFocusIndex(emptyList(), "a", 0))
    }

    @Test fun columnsCover7201080And4kWidths() {
        assertEquals(4, appsColumnsForWidthDp(853))
        assertEquals(6, appsColumnsForWidthDp(1280))
        assertEquals(8, appsColumnsForWidthDp(1920))
    }
}
