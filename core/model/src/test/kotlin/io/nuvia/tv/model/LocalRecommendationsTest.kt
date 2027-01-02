package io.nuvia.tv.model

import kotlin.test.*

class LocalRecommendationsTest {
    private val tv = LauncherApp(AppId("test.app", "TV"), "TV")
    private val handheld = LauncherApp(AppId("test.app", "Mobile"), "Mobile")
    @Test fun requiresConsentAndExactCurrentActivity() {
        val apps = listOf(handheld, tv)
        assertNull(LocalRecommendations.suggest(false, apps, tv.id, false))
        assertNull(LocalRecommendations.suggest(true, apps, tv.id, true))
        assertNull(LocalRecommendations.suggest(true, listOf(handheld), tv.id, false))
        assertEquals(LocalSuggestion(tv, LocalSuggestionReason.LAST_OPENED), LocalRecommendations.suggest(true, apps, tv.id, false))
    }
    @Test fun deterministicAcrossCatalogueOrderAndNoHistory() {
        assertNull(LocalRecommendations.suggest(true, listOf(tv), null, false))
        assertEquals(LocalRecommendations.suggest(true, listOf(tv, handheld), handheld.id, false),
            LocalRecommendations.suggest(true, listOf(handheld, tv), handheld.id, false))
    }
}
