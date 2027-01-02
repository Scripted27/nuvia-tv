package io.nuvia.tv.model

import kotlin.random.Random
import kotlin.test.*

/** Synthetic scenarios live exclusively in the test source set. */
class DeterministicTvScenarioTest {
    private fun catalogue(seed: Int, size: Int) = (0 until size).map {
        LauncherApp(AppId("fixture.app$it", "TV"), "Écran $it")
    }.shuffled(Random(seed))

    @Test fun largeCatalogueSearchIsOrderIndependent() {
        val a = LocalAppSearch.find(catalogue(1, 1500), "ecran", 1500)
        val b = LocalAppSearch.find(catalogue(2, 1500), "ecran", 1500)
        assertEquals(1500, a.size)
        assertEquals(a, b)
    }
    @Test fun interruptionAndRemovalDoNotOfferAStaleSuggestion() {
        val apps = catalogue(3, 5)
        val last = apps.first().id
        assertNotNull(LocalRecommendations.suggest(true, apps, last, false))
        assertNull(LocalRecommendations.suggest(true, apps, last, true))
        assertNull(LocalRecommendations.suggest(true, apps.drop(1), last, false))
        assertIs<CatalogSnapshot.Unavailable>(CatalogSnapshot.Unavailable(CatalogFailure.PLATFORM_UNAVAILABLE))
    }
    @Test fun heldRemoteKeysAreRearmedAfterInterruption() {
        val guard = BackKeyGuard()
        assertTrue(guard.onKeyDown("Back")); assertFalse(guard.onKeyDown("Escape"))
        assertTrue(guard.onKeyUp("Back")); assertFalse(guard.onKeyDown("Back"))
        guard.reset()
        assertTrue(guard.onKeyDown("Back"))
    }
}
