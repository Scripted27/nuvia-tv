package io.nuvia.tv.platform.tvinput

import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import io.nuvia.tv.model.CapabilityStatus
import io.nuvia.tv.model.ConnectionStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TvInputLogicTest {

    private fun input(
        kind: PhysicalSourceKind = PhysicalSourceKind.HDMI,
        passthrough: Boolean = true,
        hidden: Boolean = false,
        connection: ConnectionStatus = ConnectionStatus.CONNECTED,
    ) = PhysicalInput(
        id = "input-1", label = "HDMI 1", kind = kind, rawType = TvInputInfo.TYPE_HDMI,
        parentId = null, servicePackage = "oem.tv", isPassthrough = passthrough,
        isHidden = hidden, connection = connection,
        previewEligibility = previewEligibilityOf(passthrough, hidden, kind, connection),
    )

    @Test fun classificationCoversAllPublicTypes() {
        assertEquals(PhysicalSourceKind.HDMI, classifyTvInputType(TvInputInfo.TYPE_HDMI))
        assertEquals(PhysicalSourceKind.VGA, classifyTvInputType(TvInputInfo.TYPE_VGA))
        assertEquals(PhysicalSourceKind.DVI, classifyTvInputType(TvInputInfo.TYPE_DVI))
        assertEquals(PhysicalSourceKind.DISPLAY_PORT, classifyTvInputType(TvInputInfo.TYPE_DISPLAY_PORT))
        assertEquals(PhysicalSourceKind.COMPONENT, classifyTvInputType(TvInputInfo.TYPE_COMPONENT))
        assertEquals(PhysicalSourceKind.COMPOSITE, classifyTvInputType(TvInputInfo.TYPE_COMPOSITE))
        assertEquals(PhysicalSourceKind.SVIDEO, classifyTvInputType(TvInputInfo.TYPE_SVIDEO))
        assertEquals(PhysicalSourceKind.SCART, classifyTvInputType(TvInputInfo.TYPE_SCART))
        assertEquals(PhysicalSourceKind.TUNER, classifyTvInputType(TvInputInfo.TYPE_TUNER))
        assertEquals(PhysicalSourceKind.OTHER, classifyTvInputType(TvInputInfo.TYPE_OTHER))
        assertEquals(PhysicalSourceKind.OTHER, classifyTvInputType(9999))
    }

    @Test fun tunerStandardIsNeverInvented() {
        assertEquals(TunerStandardHint.UNKNOWN, tunerStandardHintOf("Tuner"))
        assertEquals(TunerStandardHint.UNKNOWN, tunerStandardHintOf(null))
        assertEquals(TunerStandardHint.DVB, tunerStandardHintOf("DVB-T2"))
        assertEquals(TunerStandardHint.TNT, tunerStandardHintOf("TNT HD"))
        assertEquals(TunerStandardHint.ATSC, tunerStandardHintOf("ATSC 3.0"))
    }

    @Test fun connectionStatesMapExactly() {
        assertEquals(ConnectionStatus.CONNECTED,
            connectionStatusOf(TvInputManager.INPUT_STATE_CONNECTED))
        assertEquals(ConnectionStatus.STANDBY,
            connectionStatusOf(TvInputManager.INPUT_STATE_CONNECTED_STANDBY))
        assertEquals(ConnectionStatus.DISCONNECTED,
            connectionStatusOf(TvInputManager.INPUT_STATE_DISCONNECTED))
        assertEquals(ConnectionStatus.UNKNOWN, connectionStatusOf(9999))
    }

    @Test fun presenceConnectionEligibilityAndVideoStayDistinct() {
        val connected = input()
        assertTrue(connected.previewCandidate)
        assertFalse(connected.videoConfirmed) // discovery never proves video

        val disconnected = input(connection = ConnectionStatus.DISCONNECTED)
        assertEquals(CapabilityStatus.UNAVAILABLE, disconnected.previewEligibility)
        assertFalse(disconnected.previewCandidate)

        val standby = input(connection = ConnectionStatus.STANDBY)
        assertFalse(standby.previewCandidate)

        val hidden = input(hidden = true)
        assertEquals(CapabilityStatus.UNAVAILABLE, hidden.previewEligibility)
        assertFalse(hidden.previewCandidate)

        val unknown = input(connection = ConnectionStatus.UNKNOWN)
        assertEquals(CapabilityStatus.UNKNOWN, unknown.previewEligibility)
        assertFalse(unknown.previewCandidate)
    }

    @Test fun tunerWithoutPassthroughIsNotPreviewable() {
        val tuner = input(kind = PhysicalSourceKind.TUNER, passthrough = false)
        assertEquals(CapabilityStatus.UNSUPPORTED, tuner.previewEligibility)
        assertFalse(tuner.previewCandidate)
        assertFalse(tuner.toLiveInput().actionable)
    }

    @Test fun miboxNegativeCaseHidesLive() {
        // Streaming box: no inputs at all, or no TIF service, or query refused.
        assertFalse(TvDiscoveryResult.Ready(emptyList()).toDeviceCapabilities().showLive)
        assertFalse(TvDiscoveryResult.Unsupported.toDeviceCapabilities().showLive)
        assertFalse(TvDiscoveryResult.Unavailable("refused").toDeviceCapabilities().showLive)
        // Unknown/unavailable must not collapse into unsupported.
        assertTrue(
            TvDiscoveryResult.Unavailable("x").toDeviceCapabilities().discovery !=
                TvDiscoveryResult.Unsupported.toDeviceCapabilities().discovery,
        )
    }

    @Test fun connectedHdmiShowsLiveDisconnectedDoesNotAutoplay() {
        val caps = TvDiscoveryResult.Ready(listOf(input())).toDeviceCapabilities()
        assertTrue(caps.showLive)
        assertEquals("input-1", caps.previewCandidate("input-1")?.id)

        val disconnected = TvDiscoveryResult.Ready(
            listOf(input(connection = ConnectionStatus.DISCONNECTED)),
        ).toDeviceCapabilities()
        assertFalse(disconnected.showLive)
        assertEquals(null, disconnected.previewCandidate("input-1"))
    }

    @Test fun protectedReasonsAreReportedNeverBypassed() {
        assertEquals(VideoRestriction.PROTECTED_CAS,
            videoRestrictionOf(TvInputManager.VIDEO_UNAVAILABLE_REASON_CAS_INSUFFICIENT_OUTPUT_PROTECTION))
        assertEquals(VideoRestriction.PROTECTED_CAS,
            videoRestrictionOf(TvInputManager.VIDEO_UNAVAILABLE_REASON_CAS_NO_CARD))
        assertEquals(VideoRestriction.NOT_CONNECTED,
            videoRestrictionOf(TvInputManager.VIDEO_UNAVAILABLE_REASON_NOT_CONNECTED))
        assertEquals(VideoRestriction.TUNING,
            videoRestrictionOf(TvInputManager.VIDEO_UNAVAILABLE_REASON_TUNING))
        assertEquals(VideoRestriction.UNKNOWN, videoRestrictionOf(9999))
    }

    @Test fun oemCandidatesArePublicAndUnverified() {
        assertTrue(publicOemIntentCandidates.isNotEmpty())
        assertTrue(publicOemIntentCandidates.all { it.requiresHardwareVerification })
        assertTrue(publicOemIntentCandidates.all { it.action.isNotBlank() })
        // Sources, sound and projection each have a public candidate.
        val kinds = publicOemIntentCandidates.map { it.kind }.toSet()
        assertTrue(kinds.containsAll(listOf(
            io.nuvia.tv.model.SettingsKind.SOURCES,
            io.nuvia.tv.model.SettingsKind.SOUND,
            io.nuvia.tv.model.SettingsKind.PROJECTION,
        )))
    }
}
