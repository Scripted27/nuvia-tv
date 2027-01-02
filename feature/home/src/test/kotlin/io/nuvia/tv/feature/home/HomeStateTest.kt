package io.nuvia.tv.feature.home

import io.nuvia.design.core.EngineBackdropKind
import io.nuvia.design.core.EngineBackdropTokens
import io.nuvia.tv.model.AppId
import io.nuvia.tv.model.CapabilityStatus
import io.nuvia.tv.model.CatalogFailure
import io.nuvia.tv.model.CatalogSnapshot
import io.nuvia.tv.model.ConnectionStatus
import io.nuvia.tv.model.DeviceCapabilities
import io.nuvia.tv.model.InputDiscovery
import io.nuvia.tv.model.InputKind
import io.nuvia.tv.model.LauncherApp
import io.nuvia.tv.model.LiveInput
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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

    @Test fun tvAppKeysAreCarriedScopedAndNeverInvented() {
        val state = resolveHomeState(
            CatalogSnapshot.Ready(listOf(video, music)),
            linkedSetOf(video.stableKey()),
            tvAppKeys = setOf(video.stableKey(), "missing/.Main"),
        )
        assertTrue(state is HomeUiState.Ready)
        assertEquals(setOf(video.stableKey()), state.tvAppKeys)
        assertEquals("Application TV", homeAppKindLabel(video.stableKey(), state.tvAppKeys))
        assertEquals("Sans entrée TV", homeAppKindLabel(music.stableKey(), state.tvAppKeys))
        // Non fourni par la plateforme : aucun libellé affirmé.
        assertNull(homeAppKindLabel(video.stableKey(), null))
        val unknown = resolveHomeState(
            CatalogSnapshot.Ready(listOf(video)),
            linkedSetOf(video.stableKey()),
        )
        assertTrue(unknown is HomeUiState.Ready)
        assertNull(unknown.tvAppKeys)
    }

    @Test fun focusProtocolHomeReturnAndUninstallFocused() {
        // Retour HOME : l'entrée mémorisée existe encore, focus exact.
        val keys = listOf("a/.Main", "b/.Main", "c/.Main")
        assertEquals(1, restoreFocusIndex(keys, "b/.Main", 0))
        // Désinstallation de l'entrée focalisée au milieu : le voisin prend
        // sa place, le focus ne disparaît pas.
        assertEquals(1, restoreFocusIndex(listOf("a/.Main", "c/.Main"), "b/.Main", 1))
        // Désinstallation de la dernière entrée focalisée : repli sur la
        // nouvelle dernière, jamais hors limites.
        assertEquals(1, restoreFocusIndex(listOf("a/.Main", "b/.Main"), "c/.Main", 2))
        // Désinstallation de la seule entrée : aucun focus, état vide réel.
        assertNull(restoreFocusIndex(emptyList(), "a/.Main", 0))
        assertEquals(
            HomeUiState.Empty,
            resolveHomeState(CatalogSnapshot.Ready(emptyList()), linkedSetOf("a/.Main")),
        )
    }

    @Test fun errorAndUnavailableAreNeverEmpty() {
        val unavailable = resolveHomeState(
            CatalogSnapshot.Unavailable(CatalogFailure.PLATFORM_UNAVAILABLE),
            emptySet(),
        )
        assertTrue(unavailable is HomeUiState.Unavailable)
        assertTrue(HomeUiState.Error("réseau") != HomeUiState.Empty)
        assertTrue(HomeUiState.Loading != HomeUiState.Empty)
    }

    @Test fun liveSectionAbsentWithoutUsableSource() {
        // Cas MiBox : aucune source, section totalement absente.
        assertEquals(
            listOf(HomeSection.HERO, HomeSection.FAVORITES),
            homeSections(DeviceCapabilities()),
        )
        assertEquals(
            listOf(HomeSection.HERO, HomeSection.FAVORITES),
            homeSections(DeviceCapabilities(InputDiscovery.Ready(emptyList()))),
        )
        val dead = LiveInput(
            "vga1", InputKind.VGA, ConnectionStatus.DISCONNECTED,
            CapabilityStatus.UNSUPPORTED, CapabilityStatus.UNSUPPORTED,
        )
        assertEquals(
            listOf(HomeSection.HERO, HomeSection.FAVORITES),
            homeSections(DeviceCapabilities(InputDiscovery.Ready(listOf(dead)))),
        )
    }

    @Test fun liveSectionBetweenHeroAndFavoritesWhenProven() {
        val hdmi = LiveInput(
            "hdmi1", InputKind.HDMI, ConnectionStatus.CONNECTED,
            CapabilityStatus.AVAILABLE, CapabilityStatus.UNKNOWN,
        )
        assertEquals(
            listOf(HomeSection.HERO, HomeSection.LIVE, HomeSection.FAVORITES),
            homeSections(DeviceCapabilities(InputDiscovery.Ready(listOf(hdmi)))),
        )
    }
}

class HomeLiveAlignmentTest {
    @Test fun liveDisappearanceRestoresFavoritesNeighbor() {
        assertEquals(
            HomeSection.FAVORITES,
            homeFocusNeighborAfterLiveGone(
                listOf(HomeSection.HERO, HomeSection.LIVE, HomeSection.FAVORITES),
                listOf(HomeSection.HERO, HomeSection.FAVORITES),
            ),
        )
    }

    @Test fun noLiveTransitionNoFocusNeighbor() {
        assertNull(
            homeFocusNeighborAfterLiveGone(
                listOf(HomeSection.HERO, HomeSection.FAVORITES),
                listOf(HomeSection.HERO, HomeSection.FAVORITES),
            ),
        )
        assertNull(
            homeFocusNeighborAfterLiveGone(
                listOf(HomeSection.HERO, HomeSection.FAVORITES),
                listOf(HomeSection.HERO, HomeSection.LIVE, HomeSection.FAVORITES),
            ),
        )
    }
}

/** NUV-AMA-004 : héros borné, demandeur unique, anti-répétition. */
class HomeAma004Test {
    private val app = LauncherApp(AppId("a", ".Main"), "A")

    @Test fun heroHeightBoundedOn540dpViewport() {
        // 540 dp de haut : héros borné, le reste défile jusqu'aux favoris.
        assertEquals(280, homeHeroHeightDp(540, 0.52f))
        assertTrue(homeHeroHeightDp(540, 0.52f) < 540)
    }

    @Test fun heroHeightClampsAtBothEnds() {
        assertEquals(
            HOME_HERO_MIN_HEIGHT_DP,
            homeHeroHeightDp(300, 0.52f),
        )
        assertEquals(
            HOME_HERO_MAX_HEIGHT_DP,
            homeHeroHeightDp(2160, 0.60f),
        )
        assertEquals(
            HOME_HERO_MIN_HEIGHT_DP,
            homeHeroHeightDp(0, 0.52f),
        )
    }

    @Test fun initialFocusSingleRequesterArbitration() {
        assertEquals(
            HomeInitialFocusTarget.FAVORITES,
            homeInitialFocusTarget(
                HomeUiState.Ready(listOf(app), appCount = 1),
            ),
        )
        assertEquals(
            HomeInitialFocusTarget.HEADER,
            homeInitialFocusTarget(
                HomeUiState.Ready(emptyList(), appCount = 3),
            ),
        )
        assertEquals(
            HomeInitialFocusTarget.STATE_ACTION,
            homeInitialFocusTarget(HomeUiState.Loading),
        )
        assertEquals(
            HomeInitialFocusTarget.STATE_ACTION,
            homeInitialFocusTarget(HomeUiState.Error("réseau")),
        )
        assertEquals(
            HomeInitialFocusTarget.STATE_ACTION,
            homeInitialFocusTarget(HomeUiState.Empty),
        )
    }

    @Test fun initialFocusHeaderWhenNoBackAction() {
        // NUV-AMA-008 (M2) : sans onBack réel, pas de bouton mort
        // focalisé dans les états non prêts.
        assertEquals(
            HomeInitialFocusTarget.HEADER,
            homeInitialFocusTarget(
                HomeUiState.Loading,
                hasStateAction = false,
            ),
        )
        assertEquals(
            HomeInitialFocusTarget.HEADER,
            homeInitialFocusTarget(
                HomeUiState.Error("réseau"),
                hasStateAction = false,
            ),
        )
        assertEquals(
            HomeInitialFocusTarget.STATE_ACTION,
            homeInitialFocusTarget(
                HomeUiState.Loading,
                hasStateAction = true,
            ),
        )
    }

    @Test fun initialFocusNoneWhenHostDisables() {
        assertEquals(
            HomeInitialFocusTarget.NONE,
            homeInitialFocusTarget(
                HomeUiState.Ready(listOf(app), appCount = 1),
                requestInitialFocus = false,
            ),
        )
    }

    @Test fun favoriteTilesWideEnoughForKindSubtitle() {
        assertTrue(homeLayoutForWidthDp(853).favoriteTileWidthDp >= 188)
        assertTrue(homeLayoutForWidthDp(1280).favoriteTileWidthDp >= 220)
        assertTrue(homeLayoutForWidthDp(1920).favoriteTileWidthDp >= 256)
    }

    @Test fun homeRemoteKeyGuardSuppressesBackRepeat() {
        val guard = RemoteKeyRepeatGuard()
        assertTrue(guard.onKeyDown("back"))
        assertFalse(guard.onKeyDown("back"))
        assertTrue(guard.onKeyDown("escape"))
        guard.onKeyUp("back")
        assertTrue(guard.onKeyDown("back"))
    }

    @Test fun homeBackdropDefaultsToGradientWithoutHostSlot() {
        assertEquals(
            EngineBackdropKind.GRADIENT,
            homeBackdropTokens(EngineBackdropTokens(), hostContentPresent = false).kind,
        )
        // Un profil HOST_CONTENT sans slot ne montre pas un voile vide.
        assertEquals(
            EngineBackdropKind.GRADIENT,
            homeBackdropTokens(
                EngineBackdropTokens(kind = EngineBackdropKind.HOST_CONTENT),
                hostContentPresent = false,
            ).kind,
        )
    }

    @Test fun homeBackdropUsesHostContentOnlyWithSlot() {
        val tokens = homeBackdropTokens(
            EngineBackdropTokens(scrimAlpha = 0.3f),
            hostContentPresent = true,
        )
        assertEquals(EngineBackdropKind.HOST_CONTENT, tokens.kind)
        assertEquals(0.3f, tokens.scrimAlpha)
    }

    @Test fun homeRowPaddingCoversPremiumHalo() {
        assertEquals(12, homeRowContentPaddingDp(12, 6f))
        assertEquals(18, homeRowContentPaddingDp(12, 17.1f))
        assertEquals(12, homeRowContentPaddingDp(12, 0f))
    }


    @Test fun upFromFavoritesTargetsHeaderWithoutLive() {
        assertEquals(HomeUpTarget.HEADER, homeUpTargetFromFavorites(false))
        assertEquals(HomeUpTarget.LIVE_SECTION, homeUpTargetFromFavorites(true))
    }

    @Test fun focusAfterLastFavoriteRemovalFallsBackToHeader() {
        assertEquals(
            null,
            homeFocusIndexAfterRemoval(listOf("a"), "a", emptyList()),
        )
        assertEquals(
            1,
            homeFocusIndexAfterRemoval(
                listOf("a", "b", "c"), "c", listOf("a", "b"),
            ),
        )
        assertEquals(
            1,
            homeFocusIndexAfterRemoval(
                listOf("a", "b", "c"), "b", listOf("a", "c"),
            ),
        )
        assertEquals(
            null,
            homeFocusIndexAfterRemoval(listOf("a", "b"), "a", listOf("a", "b")),
        )
    }

    @Test fun keyGuardRearmsAfterLostKeyUp() {
        val guard = RemoteKeyRepeatGuard()
        assertTrue(guard.onKeyDown("back"))
        assertFalse(guard.onKeyDown("back"))
        // KeyUp perdu (lancement d'app) puis retour du focus.
        guard.reset()
        assertTrue(guard.onKeyDown("back"))
    }

    @Test fun backAndEscapeHeldTogetherTriggerOnce() {
        // Qualification MUSE-DEV-001 : Retour + Échap maintenus
        // ensemble, relâcher l'une pendant que l'autre reste
        // maintenue ne doit pas réarmer la garde.
        val guard = BackKeyGuard()
        assertTrue(guard.onKeyDown("Back"))
        assertFalse(guard.onKeyDown("Escape"))
        assertFalse(guard.onKeyDown("Back")) // répétition
        guard.onKeyUp("Back")
        assertFalse(guard.onKeyDown("Escape")) // toujours maintenue
        guard.onKeyUp("Escape")
        assertTrue(guard.onKeyDown("Escape"))
    }

    @Test fun backGuardRearmsAfterFocusLossReset() {
        val guard = BackKeyGuard()
        assertTrue(guard.onKeyDown("Back"))
        // Perte du focus sans KeyUp : l'écran appelle reset().
        guard.reset()
        assertTrue(guard.onKeyDown("Back"))
    }

    @Test fun heroCappedOnLowViewport() {
        assertEquals(280, homeHeroHeightDp(540, 0.60f))
        assertEquals(200, homeHeroHeightDp(360, 0.52f))
        assertEquals(480, homeHeroHeightDp(1080, 0.60f))
    }

    @Test fun largeFontScaleWidensTilesAndKeepsMargin() {
        val normal = homeLayoutForWidthDp(960, 1f)
        val large = homeLayoutForWidthDp(960, 1.5f)
        assertTrue(large.favoriteTileWidthDp > normal.favoriteTileWidthDp)
        assertTrue(large.horizontalMarginDp >= 24)
        assertEquals(normal, homeLayoutForWidthDp(960, 1.1f))
    }
}
