package io.nuvia.tv

import io.nuvia.tv.feature.apps.AppsUiState
import io.nuvia.tv.feature.home.HomeUiState
import io.nuvia.tv.feature.live.*
import io.nuvia.tv.model.*
import io.nuvia.tv.platform.LauncherCatalogEntry
import io.nuvia.tv.platform.tvinput.*
import kotlin.test.*

class LauncherTest {
    @Test fun onlyRestorablePagesReturnAfterRecreation() {
        assertEquals(Page.APPS, restoredLauncherPage("APPS"))
        assertEquals(Page.SETTINGS, restoredLauncherPage("SETTINGS"))
        for (invalid in listOf(null, "LIVE", "HOME", "unknown")) {
            assertEquals(Page.HOME, restoredLauncherPage(invalid))
        }
    }

    @Test fun emptyIsDistinctFromLoading() {
        assertEquals(HomeUiState.Loading, CatalogUi().home)
        assertEquals(AppsUiState.Empty, catalogUi(emptyList()).apps)
    }
    @Test fun activityIdentityAndTvFlagsSurviveProjection() {
        val tv = LauncherApp(AppId("same", "TV"), "A")
        val mobile = LauncherApp(AppId("same", "Mobile"), "B")
        val ui = catalogUi(listOf(LauncherCatalogEntry(mobile, false, true), LauncherCatalogEntry(tv, true)))
        assertEquals(listOf(mobile), (ui.home as HomeUiState.Ready).favorites)
        val grid = ui.apps as AppsUiState.Ready
        assertEquals(setOf("same/TV"), grid.tvAppKeys)
        assertEquals(setOf("same/Mobile"), grid.favoriteKeys)
    }
    @Test fun onlyCurrentVideoCanPlay() {
        val event = TvViewState.VideoAvailable("HDMI1")
        assertTrue(mediaState("HDMI2", event) is LiveSessionState.Loading)
        assertTrue(mediaState("HDMI1", event) is LiveSessionState.Playing)
        assertTrue(mediaState("HDMI1", TvViewState.ContentBlocked("HDMI1")) is LiveSessionState.Blocked)
    }
    @Test fun projectedStatesKeepIdleAndReleaseSeparateFromPlayback() {
        assertEquals(LiveSessionState.Idle, mediaState("A", TvViewState.Idle))
        assertEquals(LiveSessionState.Idle, mediaState("A", TvViewState.Released))
        assertEquals(LiveSessionState.Idle, mediaState("A", TvViewState.Paused(null)))
        assertEquals(LiveSessionState.Paused("A"), mediaState("A", TvViewState.Paused("A")))
        assertTrue(mediaState("A", TvViewState.ConnectionFailed("B")) is LiveSessionState.Loading)
    }

    @Test fun allPlatformReasonsHaveUiEquivalents() {
        VideoRestriction.entries.forEach {
            assertFalse(mediaState("A", TvViewState.VideoUnavailable("A", it, 0)) is LiveSessionState.Playing)
        }
        assertEquals(LiveSessionState.Blocked("A"),
            mediaState("A", TvViewState.Refused("A", TuneRefusal.CONTENT_BLOCKED)))
        TuneRefusal.entries.forEach {
            assertFalse(mediaState("A", TvViewState.Refused("A", it)) is LiveSessionState.Playing)
        }
    }
}
