package io.nuvia.tv.platform

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.nuvia.tv.platform.tvinput.AndroidTvInputDiscovery
import io.nuvia.tv.platform.tvinput.TvDiscoveryResult
import io.nuvia.tv.platform.tvinput.resolveOemIntents
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * On-device TIF discovery. The MiBox negative case is conditional, not
 * hardcoded: whatever this device reports, Live is shown only when a
 * connected preview candidate actually exists, and discovery alone never
 * confirms video.
 */
@RunWith(AndroidJUnit4::class)
class TvInputInstrumentedTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun discoveryNeverCrashesAndNeverConfirmsVideo() {
        val result = AndroidTvInputDiscovery(context).snapshot()
        if (result is TvDiscoveryResult.Ready) {
            assertTrue(result.inputs.all { it.id.isNotBlank() })
            assertTrue(result.inputs.none { it.videoConfirmed })
        }
        val capabilities = result.toDeviceCapabilities()
        val hasCandidate = (result as? TvDiscoveryResult.Ready)
            ?.inputs?.any { it.previewCandidate } == true
        assertTrue(capabilities.showLive == hasCandidate)
    }

    @Test fun noConnectedCandidateMeansNoLive() {
        val result = AndroidTvInputDiscovery(context).snapshot()
        val hasCandidate = (result as? TvDiscoveryResult.Ready)
            ?.inputs?.any { it.previewCandidate } == true
        if (!hasCandidate) {
            assertFalse(result.toDeviceCapabilities().showLive)
            assertTrue(result.toDeviceCapabilities().previewCandidate("anything") == null)
        }
    }

    @Test fun oemIntentInventoryResolvesWithoutLaunching() {
        val resolved = resolveOemIntents(context)
        assertTrue(resolved.isNotEmpty())
        assertTrue(resolved.all { it.candidate.requiresHardwareVerification })
    }
}
