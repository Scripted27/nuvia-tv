package io.nuvia.tv.platform.tvinput

import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import io.nuvia.tv.model.CapabilityStatus
import io.nuvia.tv.model.ConnectionStatus
import io.nuvia.tv.model.InputKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PhysicalSourceTest {

    private fun raw(
        type: Int,
        label: String? = null,
        passthrough: Boolean = true,
        state: Int? = TvInputManager.INPUT_STATE_CONNECTED,
        id: String = "input1",
    ) = RawTvInput(id, type, label, passthrough, state)

    @Test fun classificationCoversPhysicalKinds() {
        assertEquals(DetailedSourceKind.HDMI,
            classifySource(TvInputInfo.TYPE_HDMI, "HDMI 1"))
        assertEquals(DetailedSourceKind.VGA,
            classifySource(TvInputInfo.TYPE_VGA, "PC"))
        assertEquals(DetailedSourceKind.DVI,
            classifySource(TvInputInfo.TYPE_DVI, null))
        assertEquals(DetailedSourceKind.DISPLAY_PORT,
            classifySource(TvInputInfo.TYPE_DISPLAY_PORT, null))
        assertEquals(DetailedSourceKind.COMPONENT,
            classifySource(TvInputInfo.TYPE_COMPONENT, null))
        assertEquals(DetailedSourceKind.COMPOSITE,
            classifySource(TvInputInfo.TYPE_COMPOSITE, null))
        assertEquals(DetailedSourceKind.OTHER,
            classifySource(TvInputInfo.TYPE_OTHER, null))
        assertEquals(DetailedSourceKind.OTHER, classifySource(999, null))
    }

    @Test fun tunerDvbTntSplitIsLabelDerivedOnly() {
        assertEquals(DetailedSourceKind.TUNER_TNT,
            classifySource(TvInputInfo.TYPE_TUNER, "TNT"))
        assertEquals(DetailedSourceKind.TUNER_TNT,
            classifySource(TvInputInfo.TYPE_TUNER, "DVB-T2"))
        assertEquals(DetailedSourceKind.TUNER_DVB,
            classifySource(TvInputInfo.TYPE_TUNER, "DVB-S"))
        assertEquals(DetailedSourceKind.TUNER_UNKNOWN,
            classifySource(TvInputInfo.TYPE_TUNER, "TV"))
        assertEquals(DetailedSourceKind.TUNER_UNKNOWN,
            classifySource(TvInputInfo.TYPE_TUNER, null))
        assertEquals(InputKind.TUNER, DetailedSourceKind.TUNER_TNT.toInputKind())
    }

    @Test fun connectionStatesMapAndUnknownStaysUnknown() {
        assertEquals(ConnectionStatus.CONNECTED,
            connectionOf(TvInputManager.INPUT_STATE_CONNECTED))
        assertEquals(ConnectionStatus.STANDBY,
            connectionOf(TvInputManager.INPUT_STATE_CONNECTED_STANDBY))
        assertEquals(ConnectionStatus.DISCONNECTED,
            connectionOf(TvInputManager.INPUT_STATE_DISCONNECTED))
        assertEquals(ConnectionStatus.UNKNOWN, connectionOf(null))
        assertEquals(ConnectionStatus.UNKNOWN, connectionOf(42))
    }

    @Test fun passthroughIsCandidateTunerIsNotEligible() {
        val hdmi = raw(TvInputInfo.TYPE_HDMI).toPhysicalSource()
        assertTrue(hdmi.previewCandidate)
        assertTrue(hdmi.restoreCandidate)
        assertEquals(VideoConfirmation.NOT_STARTED, hdmi.video)

        val tuner = raw(TvInputInfo.TYPE_TUNER, "TNT", passthrough = false)
            .toPhysicalSource()
        assertEquals(PreviewEligibility.NOT_ELIGIBLE, tuner.previewEligibility)
        assertFalse(tuner.previewCandidate)
        assertEquals(CapabilityStatus.UNSUPPORTED, tuner.toLiveInput().preview)
    }

    @Test fun disconnectedCandidateDoesNotRestoreButStaysActionable() {
        val hdmi = raw(
            TvInputInfo.TYPE_HDMI,
            state = TvInputManager.INPUT_STATE_DISCONNECTED,
        ).toPhysicalSource()
        assertTrue(hdmi.previewCandidate)
        assertFalse(hdmi.restoreCandidate)
        val caps = DiscoveryOutcome.Ready(listOf(hdmi)).toDeviceCapabilities()
        assertTrue(caps.showLive)
        assertEquals(null, caps.previewCandidate("input1"))
    }

    @Test fun manufacturerFallbackNeverClaimedWithoutVerifiedAdapter() {
        val hdmi = raw(TvInputInfo.TYPE_HDMI).toPhysicalSource()
        assertEquals(CapabilityStatus.UNKNOWN,
            hdmi.toLiveInput().manufacturerFallback)
    }

    @Test fun miboxNegativeCaseEmptyReadyHidesLive() {
        // MiBox class: TIF answers, zero physical inputs -> Live hidden.
        val caps = DiscoveryOutcome.Ready(emptyList()).toDeviceCapabilities()
        assertFalse(caps.showLive)
        assertEquals(null, caps.previewCandidate("anything"))
    }

    @Test fun unsupportedAndUnavailableHideLiveWithoutInventingEmpty() {
        assertFalse(DiscoveryOutcome.Unsupported
            .toDeviceCapabilities().showLive)
        assertFalse(DiscoveryOutcome.Unavailable
            .toDeviceCapabilities().showLive)
    }

    @Test fun connectedHdmiShowsLiveAndRestoresLastSource() {
        val hdmi = raw(TvInputInfo.TYPE_HDMI, id = "hdmi1").toPhysicalSource()
        val caps = DiscoveryOutcome.Ready(listOf(hdmi)).toDeviceCapabilities()
        assertTrue(caps.showLive)
        assertEquals("hdmi1", caps.previewCandidate("hdmi1")?.id)
        assertEquals(InputKind.HDMI, caps.previewCandidate("hdmi1")?.kind)
    }
}
