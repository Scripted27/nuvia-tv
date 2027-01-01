package io.nuvia.tv.platform.tvinput

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Device proof for NUV-NOI-005. On the MiBox negative case discovery must
 * answer Ready(empty) or Unsupported and Live must stay hidden; on a TV
 * with physical inputs every reported source must carry the four separate
 * facts (presence/connection/preview/video) without invented fallback.
 */
@RunWith(AndroidJUnit4::class)
class TvInputDiscoveryInstrumentedTest {

    private val context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun discoveryAnswersAndLiveMatchesActionableSources() {
        val outcome = TvInputDiscovery(context).discover()
        val capabilities = outcome.toDeviceCapabilities()
        when (outcome) {
            is DiscoveryOutcome.Ready -> {
                val actionable = outcome.sources.count {
                    it.previewCandidate
                }
                assertEquals(actionable > 0, capabilities.showLive)
                outcome.sources.forEach { source ->
                    assertEquals(Presence.PRESENT, source.presence)
                    assertEquals(
                        VideoConfirmation.NOT_STARTED, source.video,
                    )
                }
            }
            DiscoveryOutcome.Unsupported,
            DiscoveryOutcome.Unavailable -> assertFalse(capabilities.showLive)
        }
    }

    @Test fun sessionReleaseIsIdempotentAndRefusesTuner() {
        val session = TvViewSession(context)
        val tuner = RawTvInput(
            id = "tuner0",
            type = android.media.tv.TvInputInfo.TYPE_TUNER,
            label = "TNT",
            passthrough = false,
            inputState = android.media.tv.TvInputManager
                .INPUT_STATE_CONNECTED,
        ).toPhysicalSource()
        assertFalse(session.start(tuner))
        session.release()
        session.release()
        assertEquals(VideoConfirmation.RELEASED, session.state.value)
        assertTrue(session.currentInputId.value == null)
    }
}
