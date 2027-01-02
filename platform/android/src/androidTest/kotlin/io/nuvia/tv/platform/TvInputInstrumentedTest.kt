package io.nuvia.tv.platform

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import android.view.View
import io.nuvia.tv.platform.tvinput.AndroidTvInputDiscovery
import io.nuvia.tv.platform.tvinput.PassthroughTvViewSession
import io.nuvia.tv.platform.tvinput.RawInputState
import io.nuvia.tv.platform.tvinput.RawTvInput
import io.nuvia.tv.platform.tvinput.RawTvInputType
import io.nuvia.tv.platform.tvinput.TuneRefusal
import io.nuvia.tv.platform.tvinput.TvDiscoveryResult
import io.nuvia.tv.platform.tvinput.TvViewState
import io.nuvia.tv.platform.tvinput.resolveOemIntents
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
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

    /**
     * NUV-NOI-012: session lifecycle on a real TvView without any
     * physical source — repeated pause/resume/release, visibility,
     * refused tune, no residual session. Positive video transitions
     * still require a TV with real inputs (NOI-004 phase 2).
     */
    @Test fun tvViewSessionRepeatedLifecycleLeavesNoResidual() =
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
        val session = PassthroughTvViewSession(context)
        val disconnected = RawTvInput(
            id = "com.oem.tv/.HdmiInputService/HW5", label = "HDMI 1",
            rawType = RawTvInputType.HDMI, parentId = null,
            servicePackage = "com.oem.tv", isPassthrough = true,
            isHidden = false,
            rawConnectionState = RawInputState.DISCONNECTED,
        ).toPhysicalInput()
        assertEquals(TuneRefusal.NOT_CONNECTED, session.tune(disconnected))
        repeat(3) { session.pause() }
        assertEquals(View.INVISIBLE, session.view.visibility)
        repeat(3) { session.release() }
        assertEquals(TvViewState.Released, session.state.value)
        assertEquals(View.INVISIBLE, session.view.visibility)
        assertEquals(null, session.currentInputId)
        assertFalse(session.videoConfirmed)
        // Pause/resume after release never resurrect video.
        assertEquals(TuneRefusal.NOT_ELIGIBLE, session.resume())
        session.pause()
        assertEquals(TvViewState.Released, session.state.value)
        session.release()
        assertEquals(TvViewState.Released, session.state.value)
    }

    /** Open collection emits a first result and cancels cleanly. */
    @Test fun discoveryChangesEmitsAndCancelsCleanly() = runBlocking {
        val first = withTimeout(10_000) {
            AndroidTvInputDiscovery(context).changes().first()
        }
        if (first is TvDiscoveryResult.Ready) {
            assertTrue(first.inputs.none { it.videoConfirmed })
        }
        Unit
    }

    @Test fun oemIntentInventoryResolvesWithoutLaunching() {
        val resolved = resolveOemIntents(context)
        assertTrue(resolved.isNotEmpty())
        assertTrue(resolved.all { it.candidate.requiresHardwareVerification })
    }
}
