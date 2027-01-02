package io.nuvia.tv.platform

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.nuvia.tv.model.CatalogSnapshot
import io.nuvia.tv.model.LaunchResult
import io.nuvia.tv.model.AppId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * On-device behaviour: real PackageManager, real HOME resolution.
 * Runs on emulator or box; never asserts a specific third-party app.
 */
@RunWith(AndroidJUnit4::class)
class AndroidPlatformInstrumentedTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun catalogueQuerySucceedsAndExcludesSelf() = runBlocking {
        val snapshot = AndroidAppCatalog(context).snapshot()
        assertTrue(snapshot is CatalogSnapshot.Ready)
        val apps = (snapshot as CatalogSnapshot.Ready).apps
        assertTrue(apps.none { it.id.packageName == context.packageName })
        assertTrue(apps.all { it.label.isNotBlank() })
    }

    @Test fun launchingMissingAppReportsNotFound() = runBlocking {
        val result = AndroidAppLauncher(context).launch(
            AppId("io.nuvia.does.not.exist", "io.nuvia.does.not.exist.Main"),
        )
        assertEquals(LaunchResult.NotFound, result)
    }

    @Test fun homeIntentResolvesToSomething() {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val resolved = context.packageManager.queryIntentActivities(intent, 0)
        assertTrue(resolved.isNotEmpty())
    }

    @Test fun capabilitiesProbeNeverThrows() {
        val caps = context.platformCapabilities()
        assertTrue(caps.sdkInt >= 24)
        if (!caps.homeRoleAvailable) assertTrue(!caps.homeRoleHeld)
    }

    @Test fun installedAppInfoForOwnPackageAndMissingPackage() {
        val provider = AndroidInstalledAppInfoProvider(context)
        val own = provider.ownAppInfo()
        assertTrue(own != null)
        assertEquals(context.packageName, own!!.packageName)
        assertTrue(own.versionCode >= 0)
        assertTrue(own.signingCertificateSha256.all { it.length == 64 })
        assertEquals(null, provider.installedAppInfo("io.nuvia.does.not.exist"))
        // Query only: must answer without any permission declared.
        assertTrue(!provider.canRequestPackageInstalls())
    }

    /**
     * Scenario 1 — data kept across process/repository recreation (the data
     * half of an APK replacement with same package+signature): favourites,
     * order and theme written by one instance are read back by a new one
     * over the same on-device DataStore file.
     */
    @Test fun preferencesSurviveRepositoryRecreation() = runBlocking {
        val first = AppId("io.nuvia.test", "io.nuvia.test.Main")
        val second = AppId("io.nuvia.test2", "io.nuvia.test2.Main")
        val repo = LauncherPreferencesRepository(context)
        repo.setFavourite(first, true)
        repo.setFavourite(second, true)
        repo.setFavouriteOrder(listOf(second, first))
        repo.setThemeId("instrumented-theme")
        val prefs = LauncherPreferencesRepository(context).preferences.first()
        assertTrue(first in prefs.favourites && second in prefs.favourites)
        assertEquals(
            listOf(second, first),
            prefs.favouriteOrder.filter { it == first || it == second },
        )
        assertEquals("instrumented-theme", prefs.themeId)
        repo.setFavourite(first, false)
        repo.setFavourite(second, false)
        repo.setThemeId(null)
    }

    /**
     * Scenario 2 — catalogue identity changed under the favourites (app
     * updated, activity renamed): pruning against a fresh catalogue removes
     * exactly the vanished package+activity identity and keeps the rest.
     * A real install/uninstall cycle needs a second APK on the device and
     * stays a manual/box proof, not faked here.
     */
    @Test fun pruneToCatalogueRemovesOnlyVanishedIdentity() = runBlocking {
        val kept = AppId("io.nuvia.kept", "io.nuvia.kept.Main")
        val renamed = AppId("io.nuvia.renamed", "io.nuvia.renamed.OldMain")
        val repo = LauncherPreferencesRepository(context)
        repo.setFavourite(kept, true)
        repo.setFavourite(renamed, true)
        val removed = repo.pruneFavouritesToCatalogue(
            setOf(kept, AppId("io.nuvia.renamed", "io.nuvia.renamed.NewMain")),
        )
        assertEquals(1, removed)
        val prefs = repo.preferences.first()
        assertTrue(kept in prefs.favourites)
        assertTrue(renamed !in prefs.favourites)
        repo.setFavourite(kept, false)
    }

    @Test fun adapterEntriesRoundTripOnDeviceCatalogue() = runBlocking {
        val discovered = AndroidAppCatalog(context).discovered().getOrThrow()
        val entries = discovered.toCatalogEntries(LauncherPreferences())
        assertEquals(discovered, entries.map { it.toDiscoveredApp() })
    }
}
