package io.nuvia.tv.platform

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import io.nuvia.tv.model.AppId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** In-memory DataStore: repository behaviour without Android or files. */
private class FakeDataStore : DataStore<Preferences> {
    private val state = MutableStateFlow(emptyPreferences())
    var reads = 0
    // Count actual collections. Building the repository captures a cold flow once.
    override val data: Flow<Preferences> = state.onStart { reads++ }
    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
        val updated = transform(state.value)
        state.value = updated
        return updated
    }
}

class PreferencesRepositoryTest {

    private val alpha = AppId("a.app", "a.Main")
    private val beta = AppId("b.app", "b.Main")

    @Test fun favouritesToggleOrderAndPrune() = runBlocking {
        val repo = LauncherPreferencesRepository(FakeDataStore())
        repo.setFavourite(alpha, true)
        repo.setFavourite(beta, true)
        var prefs = repo.preferences.first()
        assertEquals(setOf(alpha, beta), prefs.favourites)
        assertEquals(listOf(alpha, beta), prefs.favouriteOrder)

        repo.setFavouriteOrder(listOf(beta, alpha))
        prefs = repo.preferences.first()
        assertEquals(listOf(beta, alpha), prefs.favouriteOrder)

        // Re-adding an existing favourite does not duplicate it.
        repo.setFavourite(alpha, true)
        prefs = repo.preferences.first()
        assertEquals(2, prefs.favouriteOrder.size)

        // Uninstall of a.app prunes only its favourite.
        val removed = repo.pruneFavourites(installedPackages = setOf("b.app"))
        assertEquals(1, removed)
        prefs = repo.preferences.first()
        assertEquals(setOf(beta), prefs.favourites)
        assertEquals(listOf(beta), prefs.favouriteOrder)

        repo.setFavourite(beta, false)
        assertTrue(repo.preferences.first().favourites.isEmpty())
    }

    @Test fun themeAndLastLaunchPersist() = runBlocking {
        val repo = LauncherPreferencesRepository(FakeDataStore())
        repo.setThemeId("engine-theme-42")
        repo.recordLaunch(alpha)
        val prefs = repo.preferences.first()
        assertEquals("engine-theme-42", prefs.themeId)
        assertEquals(alpha, prefs.lastLaunched)
        repo.setThemeId(null)
        assertEquals(null, repo.preferences.first().themeId)
    }

    @Test fun catalogCacheRoundTripsThroughStore() = runBlocking {
        val cache = CatalogCache(FakeDataStore())
        assertTrue(cache.load().isEmpty())
        val apps = listOf(
            DiscoveredApp(alpha, "Alpha", isTvApp = true),
            DiscoveredApp(beta, "Beta\twith\ttabs", isTvApp = false),
        )
        cache.store(apps)
        val loaded = cache.load()
        assertEquals(2, loaded.size)
        assertEquals("Alpha", loaded[0].label)
        assertTrue(loaded[0].isTvApp)
        // Tabs in labels are sanitised, never breaking the encoding.
        assertEquals("Beta with tabs", loaded[1].label)
    }
}

class FavouriteIdentityPruneTest {
    private val alpha = AppId("a.app", "a.Main")
    private val beta = AppId("b.app", "b.Main")

    @Test fun pruneToCatalogueUsesExactPackagePlusActivity() = runBlocking {
        val store = FakeDataStore()
        val repo = LauncherPreferencesRepository(store)
        repo.setFavourite(alpha, true)
        repo.setFavourite(beta, true)
        repo.setFavouriteOrder(listOf(beta, alpha))
        repo.setThemeId("theme-1")

        // Update renamed alpha's activity: exact identity gone, beta kept,
        // order of survivors and theme untouched.
        val removed = repo.pruneFavouritesToCatalogue(
            setOf(AppId("a.app", "a.NewMain"), beta),
        )
        assertEquals(1, removed)
        val prefs = repo.preferences.first()
        assertEquals(setOf(beta), prefs.favourites)
        assertEquals(listOf(beta), prefs.favouriteOrder)
        assertEquals("theme-1", prefs.themeId)
    }

    @Test fun preferencesSurviveRepositoryRecreationOnSameStore() = runBlocking {
        // Same underlying store, new repository instance: this is the data
        // layer half of "APK replaced, data kept". Whether Android keeps the
        // data at all depends on signature/package/user, see README.
        val store = FakeDataStore()
        LauncherPreferencesRepository(store).apply {
            setFavourite(alpha, true)
            setFavourite(beta, true)
            setFavouriteOrder(listOf(beta, alpha))
            setThemeId("theme-2")
            recordLaunch(beta)
        }
        val prefs = LauncherPreferencesRepository(store).preferences.first()
        assertEquals(setOf(alpha, beta), prefs.favourites)
        assertEquals(listOf(beta, alpha), prefs.favouriteOrder)
        assertEquals("theme-2", prefs.themeId)
        assertEquals(beta, prefs.lastLaunched)
    }
}

class StaleRefreshApplyTest {
    private val alpha = AppId("a.app", "a.Main")
    private val beta = AppId("b.app", "b.Main")

    @Test fun staleRefreshPrunesNothingAndStoresNothing() = runBlocking {
        val store = FakeDataStore()
        val repo = LauncherPreferencesRepository(store)
        val cache = CatalogCache(store)
        val gate = RefreshGate()
        repo.setFavourite(alpha, true)
        repo.setFavourite(beta, true)
        cache.store(listOf(DiscoveredApp(alpha, "Alpha", isTvApp = true)))

        // Refresh 1 starts, refresh 2 supersedes it, then refresh 1 finally
        // returns with a catalogue missing beta: it must apply nothing.
        val stale = gate.begin()
        val latest = gate.begin()
        val pruned = repo.pruneFavouritesToCatalogueIfCurrent(setOf(alpha)) {
            gate.isCurrent(stale)
        }
        assertEquals(null, pruned)
        val stored = cache.storeIfCurrent(
            listOf(DiscoveredApp(beta, "Beta", isTvApp = false)),
        ) { gate.isCurrent(stale) }
        assertTrue(!stored)
        assertEquals(setOf(alpha, beta), repo.preferences.first().favourites)
        assertEquals(listOf(alpha), cache.load().map { it.id })

        // The latest refresh still applies normally.
        val prunedLatest = repo.pruneFavouritesToCatalogueIfCurrent(setOf(alpha)) {
            gate.isCurrent(latest)
        }
        assertEquals(1, prunedLatest)
        assertEquals(setOf(alpha), repo.preferences.first().favourites)
    }

    @Test fun rapidTogglesUseOnlyAtomicEditsAndKeepUniqueOrder() = runBlocking {
        val store = FakeDataStore()
        val repo = LauncherPreferencesRepository(store)
        repo.setFavourite(beta, true)
        repeat(100) { repo.toggleFavourite(alpha) }
        assertEquals(0, store.reads)
        assertEquals(listOf(beta), repo.preferences.first().favouriteOrder)
        assertEquals(1, store.reads)
        repo.toggleFavourite(alpha)
        repo.setFavouriteOrder(listOf(alpha, beta, alpha))
        assertEquals(listOf(alpha, beta), repo.preferences.first().favouriteOrder)
        repo.toggleFavourite(alpha)
        assertEquals(setOf(beta), repo.preferences.first().favourites)
    }

    @Test fun invalidPersistentIdentifiersAreIgnored() {
        assertEquals(null, decodeAppId("a.app/A/B"))
        assertEquals(null, decodeAppId("a.app/A\nb.app/B"))
    }
}
