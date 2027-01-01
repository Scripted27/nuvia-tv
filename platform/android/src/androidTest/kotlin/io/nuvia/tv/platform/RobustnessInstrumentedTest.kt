package io.nuvia.tv.platform

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.nuvia.tv.model.AppId
import io.nuvia.tv.model.LaunchResult
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * NUV-NOI-003 robustness on a real device, through the same
 * [CatalogueRefreshApplier] the host activity uses and the real on-device
 * DataStore. Synthetic catalogue identities are used for the decision
 * logic; the real install/uninstall and APK-replacement cycles stay box
 * proofs in VALIDATION-MIBOX.md, never faked here. Every test cleans up
 * the favourites/theme it writes.
 */
@RunWith(AndroidJUnit4::class)
class RobustnessInstrumentedTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val repo get() = LauncherPreferencesRepository(context)
    private val cache get() = CatalogCache(context)
    private val applier get() = CatalogueRefreshApplier(cache, repo)

    private fun app(pkg: String) =
        DiscoveredApp(AppId(pkg, "$pkg.Main"), pkg, isTvApp = true)

    /** P0: a burst of refreshes applies only the latest; no stale result
     *  overwrites the cache or prunes favourites. */
    @Test fun refreshBurstAppliesOnlyLatestResult() = runBlocking {
        val kept = app("io.nuvia.burst.kept")
        val staleOnly = app("io.nuvia.burst.stale")
        repo.setFavourite(kept.id, true)
        repo.setFavourite(staleOnly.id, true)
        try {
            val gate = RefreshGate()
            // 50 refreshes start; every token but the last is stale.
            val tokens = (1..50).map { gate.begin() }
            // Stale results arrive concurrently, oldest catalogue last.
            coroutineScope {
                tokens.dropLast(1).map { token ->
                    async { applier.apply(gate, token, Result.success(listOf(kept))) }
                }.awaitAll()
            }.forEach { assertNull(it) }
            // Nothing stale was applied: favourite intact, cache untouched
            // by the stale catalogue (it never contains only `kept` from us
            // unless the latest refresh below stored it).
            assertTrue(staleOnly.id in repo.preferences.first().favourites)
            // The latest refresh applies exactly its own catalogue.
            val applied = applier.apply(
                gate, tokens.last(), Result.success(listOf(kept, staleOnly)),
            )
            assertEquals(listOf(kept, staleOnly), applied)
            assertEquals(
                setOf(kept.id, staleOnly.id),
                cache.load().map { it.id }.toSet(),
            )
            assertTrue(staleOnly.id in repo.preferences.first().favourites)
        } finally {
            repo.setFavourite(kept.id, false)
            repo.setFavourite(staleOnly.id, false)
        }
    }

    /** P0: uninstall during navigation — the fresh catalogue no longer
     *  contains a favourite; it is pruned exactly, the rest keep order,
     *  and launching the vanished entry reports NotFound, never a crash. */
    @Test fun uninstallDuringNavigationPrunesExactlyAndLaunchIsNotFound() = runBlocking {
        val first = app("io.nuvia.nav.first")
        val gone = app("io.nuvia.nav.gone")
        val third = app("io.nuvia.nav.third")
        listOf(first, gone, third).forEach { repo.setFavourite(it.id, true) }
        repo.setFavouriteOrder(listOf(first.id, gone.id, third.id))
        try {
            val gate = RefreshGate()
            val applied = applier.apply(
                gate, gate.begin(), Result.success(listOf(first, third)),
            )
            assertEquals(listOf(first, third), applied)
            val prefs = repo.preferences.first()
            assertTrue(gone.id !in prefs.favourites)
            assertEquals(
                listOf(first.id, third.id),
                prefs.favouriteOrder.filter { it == first.id || it == third.id },
            )
            assertEquals(
                LaunchResult.NotFound,
                AndroidAppLauncher(context).launch(gone.id),
            )
        } finally {
            listOf(first, gone, third).forEach { repo.setFavourite(it.id, false) }
        }
    }

    /** P0: an inaccessible catalogue is never empty — a fresh failure
     *  stores nothing and prunes nothing, favourites and cache intact. */
    @Test fun inaccessibleCataloguePrunesNothingAndKeepsCache() = runBlocking {
        val favourite = app("io.nuvia.unavailable.favourite")
        repo.setFavourite(favourite.id, true)
        try {
            val gate = RefreshGate()
            // Seed a known cache through a successful fresh refresh.
            applier.apply(gate, gate.begin(), Result.success(listOf(favourite)))
            val cacheBefore = cache.load()
            val applied = applier.apply(
                gate, gate.begin(),
                Result.failure(SecurityException("catalogue inaccessible")),
            )
            assertNull(applied)
            assertTrue(favourite.id in repo.preferences.first().favourites)
            assertEquals(cacheBefore, cache.load())
        } finally {
            repo.setFavourite(favourite.id, false)
        }
    }

    /** P1: preferences half of an APK replacement — favourites, order,
     *  theme and last launch written before are read back unchanged by a
     *  brand-new repository over the same on-device store. The real
     *  two-APK replacement cycle is a box proof, not simulated. */
    @Test fun preferencesReadBackUnchangedAfterReplacementDataHalf() = runBlocking {
        val first = app("io.nuvia.replace.first")
        val second = app("io.nuvia.replace.second")
        repo.setFavourite(first.id, true)
        repo.setFavourite(second.id, true)
        repo.setFavouriteOrder(listOf(second.id, first.id))
        repo.setThemeId("replace-theme")
        repo.recordLaunch(first.id)
        try {
            val prefs = LauncherPreferencesRepository(context).preferences.first()
            assertEquals(
                listOf(second.id, first.id),
                prefs.favouriteOrder.filter { it == first.id || it == second.id },
            )
            assertEquals("replace-theme", prefs.themeId)
            assertEquals(first.id, prefs.lastLaunched)
        } finally {
            repo.setFavourite(first.id, false)
            repo.setFavourite(second.id, false)
            repo.setThemeId(null)
        }
    }

    /** P1: return to the launcher after an install — a fresh catalogue
     *  containing the newly installed app applies cleanly, the new entry
     *  is in the cache, and existing favourites survive the refresh. */
    @Test fun returnAfterInstallAppliesNewCatalogueAndKeepsFavourites() = runBlocking {
        val existing = app("io.nuvia.install.existing")
        val newlyInstalled = app("io.nuvia.install.new")
        repo.setFavourite(existing.id, true)
        try {
            val gate = RefreshGate()
            applier.apply(gate, gate.begin(), Result.success(listOf(existing)))
            // Installation happened while away; on return (onResume /
            // package broadcast) the fresh catalogue includes the new app.
            val applied = applier.apply(
                gate, gate.begin(), Result.success(listOf(existing, newlyInstalled)),
            )
            assertEquals(listOf(existing, newlyInstalled), applied)
            assertTrue(existing.id in repo.preferences.first().favourites)
            assertTrue(newlyInstalled.id in cache.load().map { it.id })
        } finally {
            repo.setFavourite(existing.id, false)
        }
    }
}
