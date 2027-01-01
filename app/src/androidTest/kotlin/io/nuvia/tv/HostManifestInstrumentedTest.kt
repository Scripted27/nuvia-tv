package io.nuvia.tv

import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The host must be eligible as HOME and as a TV entry point, permission-free. */
@RunWith(AndroidJUnit4::class)
class HostManifestInstrumentedTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun mainActivityDeclaresHomeDefaultAndLeanback() {
        val pm = context.packageManager
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val leanback = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        val homeMatches = pm.queryIntentActivities(home, PackageManager.MATCH_ALL)
        val leanbackMatches = pm.queryIntentActivities(leanback, PackageManager.MATCH_ALL)
        assertTrue(homeMatches.any { it.activityInfo.packageName == "io.nuvia.tv" })
        assertTrue(leanbackMatches.any { it.activityInfo.packageName == "io.nuvia.tv" })
    }

    @Test fun noDangerousPermissionRequested() {
        val info = context.packageManager.getPackageInfo(
            context.packageName, PackageManager.GET_PERMISSIONS,
        )
        val requested = info.requestedPermissions?.toList().orEmpty()
        assertEquals(emptyList<String>(), requested)
    }
}
