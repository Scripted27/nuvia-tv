package io.nuvia.tv.feature.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * NUV-AMA-006 (revue architecte PR #18) : focusedKey conservée après
 * perte de focus, suppression pendant navigation ailleurs, dernier
 * favori avec repli en-tête. Logique pure, sans doublon avec
 * HomeStateTest (index voisin déjà couvert là).
 */
class HomeFocusRemovalTest {

    @Test fun forgetFocusedKeyWhenLeavingRowWithStableList() {
        assertTrue(
            shouldForgetFavoriteFocus(
                rowHasFocus = false,
                keysBefore = listOf("a", "b"),
                keysNow = listOf("a", "b"),
            ),
        )
        // Focus toujours dans la rangée : rien à oublier.
        assertFalse(
            shouldForgetFavoriteFocus(
                rowHasFocus = true,
                keysBefore = listOf("a", "b"),
                keysNow = listOf("a", "b"),
            ),
        )
    }

    @Test fun keepFocusedKeyWhenRemovalCausedFocusLoss() {
        // Liste déjà changée à la perte : suppression sous le focus,
        // la restauration voisin/en-tête doit encore s'appliquer.
        assertFalse(
            shouldForgetFavoriteFocus(
                rowHasFocus = false,
                keysBefore = listOf("a", "b"),
                keysNow = listOf("a"),
            ),
        )
    }

    @Test fun removalWhileNavigatingElsewhereDoesNotStealFocus() {
        // Clé oubliée à la sortie de rangée : aucune action, même si
        // l'ancien favori focalisé disparaît ensuite.
        assertEquals(
            FavoriteRemovalFocusAction.None,
            favoriteRemovalFocusAction(
                keysBefore = listOf("a", "b", "c"),
                focusedKey = null,
                keysAfter = listOf("a", "c"),
            ),
        )
        assertEquals(
            FavoriteRemovalFocusAction.None,
            favoriteRemovalFocusAction(
                keysBefore = listOf("a"),
                focusedKey = null,
                keysAfter = emptyList(),
            ),
        )
    }

    @Test fun removalOfFocusedFavoriteRestoresNeighbor() {
        assertEquals(
            FavoriteRemovalFocusAction.Neighbor(1),
            favoriteRemovalFocusAction(
                keysBefore = listOf("a", "b", "c"),
                focusedKey = "b",
                keysAfter = listOf("a", "c"),
            ),
        )
        // Dernier de la rangée supprimé sous le focus : nouveau dernier.
        assertEquals(
            FavoriteRemovalFocusAction.Neighbor(1),
            favoriteRemovalFocusAction(
                keysBefore = listOf("a", "b", "c"),
                focusedKey = "c",
                keysAfter = listOf("a", "b"),
            ),
        )
        // Favori focalisé toujours présent : aucune restauration.
        assertEquals(
            FavoriteRemovalFocusAction.None,
            favoriteRemovalFocusAction(
                keysBefore = listOf("a", "b"),
                focusedKey = "a",
                keysAfter = listOf("a", "b", "c"),
            ),
        )
    }

    @Test fun lastFavoriteRemovedUnderFocusFallsBackToHeader() {
        assertEquals(
            FavoriteRemovalFocusAction.Header,
            favoriteRemovalFocusAction(
                keysBefore = listOf("a"),
                focusedKey = "a",
                keysAfter = emptyList(),
            ),
        )
        assertTrue(
            shouldFallbackToHeaderAfterLastFavoriteRemoved(
                keysBefore = listOf("a"),
                keysAfter = emptyList(),
                rowWasFocused = true,
                focusLeftRowAtKeys = null,
            ),
        )
        // Perte observée après suppression (rangée décomposée).
        assertTrue(
            shouldFallbackToHeaderAfterLastFavoriteRemoved(
                keysBefore = listOf("a"),
                keysAfter = emptyList(),
                rowWasFocused = true,
                focusLeftRowAtKeys = emptyList(),
            ),
        )
    }

    @Test fun lastFavoriteRemovedWhileElsewhereKeepsFocusWhereItIs() {
        // Perte de focus observée à liste stable = navigation ailleurs.
        assertFalse(
            shouldFallbackToHeaderAfterLastFavoriteRemoved(
                keysBefore = listOf("a"),
                keysAfter = emptyList(),
                rowWasFocused = true,
                focusLeftRowAtKeys = listOf("a"),
            ),
        )
        // Rangée jamais focalisée : aucun repli forcé.
        assertFalse(
            shouldFallbackToHeaderAfterLastFavoriteRemoved(
                keysBefore = listOf("a"),
                keysAfter = emptyList(),
                rowWasFocused = false,
                focusLeftRowAtKeys = null,
            ),
        )
        // Il reste des favoris : pas de repli en-tête.
        assertFalse(
            shouldFallbackToHeaderAfterLastFavoriteRemoved(
                keysBefore = listOf("a", "b"),
                keysAfter = listOf("b"),
                rowWasFocused = true,
                focusLeftRowAtKeys = null,
            ),
        )
    }
}
