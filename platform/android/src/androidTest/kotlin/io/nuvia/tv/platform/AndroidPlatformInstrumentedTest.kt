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
        provider.canRequestPackageInstalls()
    }

    @Test fun preferencesSurviveRepositoryRecreation() = runBlocking {
        val id = AppId("io.nuvia.test", "io.nuvia.test.Main")
        LauncherPreferencesRepository(context).setFavourite(id, true)
        val prefs = LauncherPreferencesRepository(context).preferences.first()
        assertTrue(id in prefs.favourites)
        LauncherPreferencesRepository(context).setFavourite(id, false)
    }
}
