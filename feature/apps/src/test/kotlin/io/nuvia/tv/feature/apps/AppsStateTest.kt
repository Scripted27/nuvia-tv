package io.nuvia.tv.feature.apps

import io.nuvia.design.core.EngineAdvancedFocusTokens
import io.nuvia.design.core.EngineFocusTokens
import io.nuvia.design.core.EngineRenderProfile
import io.nuvia.design.core.EngineRenderProfileTokens
import io.nuvia.design.core.RenderCapabilities
import io.nuvia.tv.model.AppId
import io.nuvia.tv.model.CatalogFailure
import io.nuvia.tv.model.CatalogSnapshot
import io.nuvia.tv.model.LauncherApp
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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

    @Test fun tvAppKeysAreCarriedScopedAndNeverInvented() {
        val state = resolveAppsState(
            CatalogSnapshot.Ready(listOf(app("b", "Beta"), app("a", "Alpha"))),
            favoriteKeys = setOf("a/.Main"),
            locale = Locale.FRENCH,
            tvAppKeys = setOf("a/.Main", "missing/.Main"),
        )
        assertTrue(state is AppsUiState.Ready)
        assertEquals(setOf("a/.Main"), state.tvAppKeys)
        assertEquals("Application TV", appsAppKindLabel("a/.Main", state.tvAppKeys))
        assertEquals("Sans entrée TV", appsAppKindLabel("b/.Main", state.tvAppKeys))
        assertNull(appsAppKindLabel("a/.Main", null))
    }

    @Test fun focusProtocolHomeReturnAndUninstallFocused() {
        // Retour HOME : l'entrée mémorisée existe encore, focus exact même
        // si le catalogue a été réordonné entre-temps.
        assertEquals(2, restoreAppsFocusIndex(listOf("c", "a", "b"), "b", 0))
        // Désinstallation de l'entrée focalisée pendant la navigation :
        // voisin à la même position.
        assertEquals(1, restoreAppsFocusIndex(listOf("a", "c"), "b", 1))
        // Dernière entrée focalisée désinstallée : repli borné.
        assertEquals(1, restoreAppsFocusIndex(listOf("a", "b"), "c", 2))
        // Seule entrée désinstallée : aucun focus, catalogue vide réel.
        assertNull(restoreAppsFocusIndex(emptyList(), "a", 0))
        assertEquals(
            AppsUiState.Empty,
            resolveAppsState(CatalogSnapshot.Ready(emptyList()), setOf("a/.Main")),
        )
    }

    @Test fun loadingErrorAndUnavailableAreNeverEmpty() {
        assertEquals(
            AppsUiState.Loading,
            resolveAppsState(CatalogSnapshot.Loading, emptySet()),
        )
        assertTrue(
            resolveAppsState(
                CatalogSnapshot.Unavailable(CatalogFailure.ACCESS_DENIED),
                emptySet(),
            ) is AppsUiState.Unavailable,
        )
        assertTrue(AppsUiState.Error("réseau") != AppsUiState.Empty)
    }

    @Test fun favoriteToggleKeepsFocusKeyStable() {
        // Basculer un favori (touche Menu) ne change ni l'identité ni la
        // clé de restauration de l'entrée focalisée.
        val keys = listOf("a/.Main", "b/.Main")
        val favorites = toggleFavorite(emptySet(), "b/.Main")
        assertEquals(setOf("b/.Main"), favorites)
        assertEquals(1, restoreAppsFocusIndex(keys, "b/.Main", 0))
        assertEquals(emptySet(), toggleFavorite(favorites, "b/.Main"))
        assertEquals(1, restoreAppsFocusIndex(keys, "b/.Main", 0))
    }
}

/** NUV-AMA-004 : demandeur unique, anti-répétition Menu/Back. */
class AppsAma004Test {
    private val app = LauncherApp(AppId("a", ".Main"), "A")

    @Test fun initialFocusGridWhenReadyWithApps() {
        assertEquals(
            AppsInitialFocusTarget.GRID,
            appsInitialFocusTarget(
                AppsUiState.Ready(listOf(app), favoriteKeys = emptySet()),
            ),
        )
    }

    @Test fun initialFocusStateActionWhenLoadingOrError() {
        assertEquals(
            AppsInitialFocusTarget.STATE_ACTION,
            appsInitialFocusTarget(AppsUiState.Loading),
        )
        assertEquals(
            AppsInitialFocusTarget.STATE_ACTION,
            appsInitialFocusTarget(AppsUiState.Error("réseau")),
        )
        assertEquals(
            AppsInitialFocusTarget.STATE_ACTION,
            appsInitialFocusTarget(AppsUiState.Empty),
        )
    }

    @Test fun initialFocusStateActionWhenReadyButEmpty() {
        assertEquals(
            AppsInitialFocusTarget.STATE_ACTION,
            appsInitialFocusTarget(
                AppsUiState.Ready(emptyList(), favoriteKeys = emptySet()),
            ),
        )
    }

    @Test fun initialFocusNoneWhenNoBackAction() {
        // NUV-AMA-008 : sans onBack réel, aucun demandeur sur un
        // bouton mort dans les états non prêts.
        assertEquals(
            AppsInitialFocusTarget.NONE,
            appsInitialFocusTarget(
                AppsUiState.Loading,
                hasStateAction = false,
            ),
        )
        assertEquals(
            AppsInitialFocusTarget.STATE_ACTION,
            appsInitialFocusTarget(
                AppsUiState.Loading,
                hasStateAction = true,
            ),
        )
    }

    @Test fun initialFocusNoneWhenHostDisables() {
        assertEquals(
            AppsInitialFocusTarget.NONE,
            appsInitialFocusTarget(
                AppsUiState.Ready(listOf(app), favoriteKeys = emptySet()),
                requestInitialFocus = false,
            ),
        )
    }

    @Test fun menuRepeatTogglesFavoriteOnlyOncePerPress() {
        val guard = RemoteKeyRepeatGuard()
        var toggles = 0
        repeat(5) {
            if (guard.onKeyDown("menu")) toggles++
        }
        assertEquals(1, toggles)
        guard.onKeyUp("menu")
        if (guard.onKeyDown("menu")) toggles++
        assertEquals(2, toggles)
        // Back indépendant de Menu.
        assertTrue(guard.onKeyDown("back"))
        assertFalse(guard.onKeyDown("back"))
    }

    @Test fun appsPremiumFocusWithoutProfileKeepsHostTokens() {
        val host = EngineFocusTokens(focusedScale = 1.1f, animationDurationMs = 90)
        assertEquals(
            host,
            appsPremiumFocusTokens(
                null,
                RenderCapabilities(supportsBlur = true, supportsTransparency = true),
                host,
            ),
        )
    }

    @Test fun appsPremiumFocusReducedProfileIsInstant() {
        val tokens = appsPremiumFocusTokens(
            EngineRenderProfileTokens(
                profile = EngineRenderProfile.REDUCED,
                focus = EngineAdvancedFocusTokens(
                    focusedScale = 1.08f,
                    outlineWidthDp = 4f,
                    animationDurationMs = 150,
                ),
            ),
            RenderCapabilities(supportsBlur = true, supportsTransparency = true),
            EngineFocusTokens(),
        )
        assertEquals(0, tokens.animationDurationMs)
        assertEquals(1.08f, tokens.focusedScale)
        assertEquals(4f, tokens.borderWidthDp)
    }

    @Test fun appsGridPaddingCoversPremiumHalo() {
        val caps = RenderCapabilities(supportsBlur = false, supportsTransparency = true)
        assertEquals(6f, appsPremiumHaloWidthDp(null, caps))
        val wide = EngineRenderProfileTokens(
            focus = EngineAdvancedFocusTokens(haloWidthDp = 20f),
        )
        assertEquals(20f, appsPremiumHaloWidthDp(wide, caps))
        assertEquals(20, appsGridContentPaddingDp(12, 20f))
        assertEquals(12, appsGridContentPaddingDp(12, 6f))
    }


    @Test fun backAndEscapeHeldTogetherTriggerOnce() {
        val guard = BackKeyGuard()
        assertTrue(guard.onKeyDown("Back"))
        assertFalse(guard.onKeyDown("Escape"))
        guard.onKeyUp("Back")
        assertFalse(guard.onKeyDown("Escape"))
        guard.onKeyUp("Escape")
        assertTrue(guard.onKeyDown("Back"))
        guard.reset()
        assertTrue(guard.onKeyDown("Back"))
    }
}
