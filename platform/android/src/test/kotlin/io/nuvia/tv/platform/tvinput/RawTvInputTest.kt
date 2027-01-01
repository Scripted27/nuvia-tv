package io.nuvia.tv.platform.tvinput

import io.nuvia.tv.model.CapabilityStatus
import io.nuvia.tv.model.ConnectionStatus
import io.nuvia.tv.model.InputDiscovery
import io.nuvia.tv.model.InputKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Android-free: no android.* import anywhere in this file. */
class RawTvInputTest {

    private fun raw(
        rawType: Int = RawTvInputType.HDMI,
        label: String? = "HDMI 1",
        passthrough: Boolean = true,
        hidden: Boolean = false,
        state: Int? = RawInputState.CONNECTED,
        extraText: String? = null,
    ) = RawTvInput(
        id = "input-1", label = label, rawType = rawType, parentId = null,
        servicePackage = "oem.tv", isPassthrough = passthrough,
        isHidden = hidden, rawConnectionState = state, extraText = extraText,
    )

    @Test fun rawClassificationAndConnectionArePure() {
        assertEquals(PhysicalSourceKind.HDMI, classifyTvInputType(1007))
        assertEquals(PhysicalSourceKind.TUNER, classifyTvInputType(0))
        assertEquals(PhysicalSourceKind.OTHER, classifyTvInputType(4242))
        assertEquals(ConnectionStatus.CONNECTED, connectionStatusOf(0))
        assertEquals(ConnectionStatus.STANDBY, connectionStatusOf(1))
        assertEquals(ConnectionStatus.DISCONNECTED, connectionStatusOf(2))
        assertEquals(ConnectionStatus.UNKNOWN, connectionStatusOf(99))
    }

    @Test fun failedStateQueryIsUnknownNeverConnected() {
        val input = raw(state = null).toPhysicalInput()
        assertEquals(ConnectionStatus.UNKNOWN, input.connection)
        assertEquals(CapabilityStatus.UNKNOWN, input.previewEligibility)
        assertFalse(input.previewCandidate)
        assertFalse(input.videoConfirmed)
    }

    @Test fun tunerHintStaysSeparateFromKind() {
        val tuner = raw(
            rawType = RawTvInputType.TUNER, label = "Tuner",
            passthrough = false).toPhysicalInput()
        assertEquals(PhysicalSourceKind.TUNER, tuner.kind)
        assertEquals(TunerStandardHint.UNKNOWN, tuner.tunerStandardHint)
        assertEquals(InputKind.TUNER, tuner.toLiveInput().kind)
        val dvb = raw(
            rawType = RawTvInputType.TUNER, label = "DVB-T2",
            passthrough = false).toPhysicalInput()
        assertEquals(TunerStandardHint.DVB, dvb.tunerStandardHint)
        // Hint never upgrades preview eligibility or fallback.
        assertEquals(CapabilityStatus.UNSUPPORTED, dvb.previewEligibility)
        assertEquals(CapabilityStatus.UNKNOWN, dvb.toLiveInput().manufacturerFallback)
        // Non-tuner never carries a hint even with a matching label.
        assertEquals(TunerStandardHint.UNKNOWN,
            raw(label = "DVB HDMI").toPhysicalInput().tunerStandardHint)
    }

    @Test fun unsupportedUnavailableReadyStayDistinct() {
        assertEquals(InputDiscovery.Unsupported,
            TvDiscoveryResult.Unsupported.toDeviceCapabilities().discovery)
        assertEquals(InputDiscovery.Unavailable,
            TvDiscoveryResult.Unavailable("refused").toDeviceCapabilities().discovery)
        val ready = TvDiscoveryResult.Ready(emptyList()).toDeviceCapabilities()
        assertTrue(ready.discovery is InputDiscovery.Ready)
        assertFalse(ready.showLive)
    }

    @Test fun errorIsNeverEmptyReadyAndReasonNeverBlank() {
        assertFailsWith<IllegalArgumentException> { TvDiscoveryResult.Unavailable("") }
        assertFailsWith<IllegalArgumentException> { TvDiscoveryResult.Unavailable("  ") }
    }

    @Test fun lifecycleRefusalsAreTypedAndStateFlowTracks() {
        val machine = TvViewStateMachine()
        assertEquals(TvViewState.Idle, machine.state.value)
        val hdmi = raw().toPhysicalInput()
        assertEquals(null, machine.onTuneAttempt(hdmi))
        assertEquals(TvViewState.Tuning("input-1"), machine.state.value)
        assertFalse(machine.videoConfirmed)
        // Event for another input proves nothing.
        machine.onEvent(TvViewEvent.VideoAvailable("other"))
        assertFalse(machine.videoConfirmed)
        machine.onEvent(TvViewEvent.VideoAvailable("input-1"))
        assertTrue(machine.videoConfirmed)
        machine.onEvent(TvViewEvent.VideoSizeChanged("input-1", 1920, 1080))
        assertEquals(
            TvViewState.VideoAvailable("input-1", 1920, 1080), machine.state.value)
        machine.onPause()
        assertEquals(TvViewState.Paused("input-1"), machine.state.value)
        assertEquals(hdmi, machine.onResume())
        assertEquals(null, machine.onTuneAttempt(hdmi))
        machine.onEvent(TvViewEvent.VideoUnavailable(
            "input-1", VideoRestriction.PROTECTED_CAS, 7))
        assertFalse(machine.videoConfirmed)
        machine.onRelease()
        assertEquals(TvViewState.Released, machine.state.value)
        assertEquals(TuneRefusal.RELEASED, machine.onTuneAttempt(hdmi))
        assertEquals(
            TvViewState.Refused("input-1", TuneRefusal.RELEASED), machine.state.value)
    }

    @Test fun lifecycleRefusalMatrix() {
        val machine = TvViewStateMachine()
        assertEquals(TuneRefusal.NOT_PASSTHROUGH,
            machine.onTuneAttempt(raw(passthrough = false).toPhysicalInput()))
        assertEquals(TuneRefusal.HIDDEN,
            machine.onTuneAttempt(raw(hidden = true).toPhysicalInput()))
        assertEquals(TuneRefusal.NOT_CONNECTED,
            machine.onTuneAttempt(
                raw(state = RawInputState.DISCONNECTED).toPhysicalInput()))
        assertEquals(TuneRefusal.NOT_CONNECTED,
            machine.onTuneAttempt(raw(state = null).toPhysicalInput()))
    }

    @Test fun restrictionMappingIsPure() {
        assertEquals(VideoRestriction.PROTECTED_CAS, videoRestrictionOf(7))
        assertEquals(VideoRestriction.PROTECTED_CAS, videoRestrictionOf(18))
        assertEquals(VideoRestriction.NOT_CONNECTED, videoRestrictionOf(5))
        assertEquals(VideoRestriction.TUNING, videoRestrictionOf(1))
        assertEquals(VideoRestriction.STOPPED, videoRestrictionOf(19))
        assertEquals(VideoRestriction.UNKNOWN, videoRestrictionOf(999))
    }
}
