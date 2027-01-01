package io.nuvia.tv

import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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

    /**
     * P1 (NUV-NOI-003): returning HOME after an install flow re-delivers
     * to the single launcher instance. Starting the HOME intent targeted
     * at this package must produce the activity (onNewIntent path on a
     * warm instance, onCreate on a cold one); the refresh it triggers is
     * covered by the platform robustness tests and the MiBox protocol.
     */
    @Test fun homeIntentStartsLauncherActivity() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .addCategory(Intent.CATEGORY_DEFAULT)
            .setPackage(context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val activity = instrumentation.startActivitySync(intent)
        assertNotNull(activity)
        assertEquals("io.nuvia.tv", activity.packageName)
        activity.finish()
    }

    @Test fun noDangerousPermissionRequested() {
        val info = context.packageManager.getPackageInfo(
            context.packageName, PackageManager.GET_PERMISSIONS,
        )
        val requested = info.requestedPermissions?.toList().orEmpty()
        assertEquals(emptyList<String>(), requested)
    }
}
