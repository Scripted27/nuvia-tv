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

/** The host must be eligible as HOME and as a TV entry point, free of system permissions. */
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

    @Test fun previewToolingActivitiesAreNotRegistered() {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_ACTIVITIES)
        val activities = info.activities.orEmpty().map { it.name }
        assertTrue("Preview tooling must not be a registered component", "androidx.compose.ui.tooling.PreviewActivity" !in activities)
        assertTrue("Generic activity must not be registered", "androidx.activity.ComponentActivity" !in activities)
    }

    @Test fun noDangerousPermissionRequested() {
        val info = context.packageManager.getPackageInfo(
            context.packageName, PackageManager.GET_PERMISSIONS,
        )
        val requested = info.requestedPermissions?.toList().orEmpty()
        // AndroidX Core protects dynamic receivers on older Android versions.
        // Permit only our own signature-level guard, never a system permission.
        val guard = context.packageName + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
        assertTrue("Unexpected permissions: $requested", requested.all { it == guard })
        if (guard in requested) {
            val permission = context.packageManager.getPermissionInfo(guard, 0)
            assertEquals(context.packageName, permission.packageName)
            @Suppress("DEPRECATION")
            val level = permission.protectionLevel and android.content.pm.PermissionInfo.PROTECTION_MASK_BASE
            assertEquals(android.content.pm.PermissionInfo.PROTECTION_SIGNATURE, level)
        }
    }
}
