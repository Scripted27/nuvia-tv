package io.nuvia.tv.platform.oem

import io.nuvia.tv.model.ConnectionStatus
import io.nuvia.tv.platform.tvinput.RawInputState
import io.nuvia.tv.platform.tvinput.RawTvInput
import io.nuvia.tv.platform.tvinput.RawTvInputType
import io.nuvia.tv.platform.tvinput.TuneRefusal
import io.nuvia.tv.platform.tvinput.TvViewEvent
import io.nuvia.tv.platform.tvinput.TvViewState
import io.nuvia.tv.platform.tvinput.TvViewStateMachine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * NUV-NOI-011 lots A+B — pure JVM regression tests.
 * API levels: 24 (minSdk), 26 (install gate), 29 (RoleManager),
 * 31 (bluetooth/exact alarm), 33 (notifications), 34 (MiBox),
 * 36 (compileSdk / setVideoFrozen).
 */
class ApiCompatibility011Test {

    private fun capability(id: String) =
        oemCapabilityMatrix.first { it.id == id }

    @Test fun permissionsIntroducedAfterMinSdkGateAsUnavailable() {
        assertEquals(33, permissionIntroducedInApi(
            "android.permission.POST_NOTIFICATIONS"))
        assertEquals(31, permissionIntroducedInApi(
            "android.permission.BLUETOOTH_CONNECT"))
        assertEquals(26, permissionIntroducedInApi(
            "android.permission.REQUEST_INSTALL_PACKAGES"))
        assertNull(permissionIntroducedInApi(
            "android.permission.INTERNET"))
        // POST_NOTIFICATIONS does not exist before API 33: on the
        // MiBox (34) and API 36 the live probe decides (null gate),
        // on 24/26 it is UNAVAILABLE, never DENIED/NOT_REQUESTED.
        val notifications = capability("notifications.post")
        assertEquals(OemGrantState.UNAVAILABLE,
            capabilityApiGateState(24, notifications))
        assertEquals(OemGrantState.UNAVAILABLE,
            capabilityApiGateState(26, notifications))
        assertNull(capabilityApiGateState(34, notifications))
        assertNull(capabilityApiGateState(36, notifications))
        val bluetooth = capability("peripherals.bluetooth")
        assertEquals(OemGrantState.UNAVAILABLE,
            capabilityApiGateState(24, bluetooth))
        assertNull(capabilityApiGateState(34, bluetooth))
    }

    @Test fun roleAndInstallGatesAcrossApiLevels() {
        val home = capability("home.role")
        assertEquals(OemGrantState.UNAVAILABLE,
            capabilityApiGateState(24, home))
        assertEquals(OemGrantState.UNAVAILABLE,
            capabilityApiGateState(26, home))
        assertNull(capabilityApiGateState(34, home))
        assertNull(capabilityApiGateState(36, home))
        val install = capability("updates.install-request")
        assertEquals(OemGrantState.UNAVAILABLE,
            capabilityApiGateState(24, install))
        assertNull(capabilityApiGateState(26, install))
        assertNull(capabilityApiGateState(34, install))
    }

    @Test fun exactAlarmClassificationAndRevocation() {
        // Before API 31: unrestricted, declaration irrelevant.
        assertEquals(OemGrantState.GRANTED,
            exactAlarmState(24, declared = false, systemAllows = null))
        assertEquals(OemGrantState.GRANTED,
            exactAlarmState(26, declared = null, systemAllows = null))
        assertEquals(OemGrantState.GRANTED,
            capabilityApiGateState(24, capability("alarm.exact")))
        // API 34/36: declaration and toggle both decide.
        assertEquals(OemGrantState.NOT_DECLARED,
            exactAlarmState(34, declared = false, systemAllows = true))
        assertEquals(OemGrantState.UNKNOWN,
            exactAlarmState(34, declared = null, systemAllows = true))
        assertEquals(OemGrantState.UNKNOWN,
            exactAlarmState(36, declared = true, systemAllows = null))
        assertEquals(OemGrantState.GRANTED,
            exactAlarmState(34, declared = true, systemAllows = true))
        assertEquals(OemGrantState.DENIED,
            exactAlarmState(34, declared = true, systemAllows = false))
        // Toggle revoked after a grant: REVOKED, not plain DENIED.
        assertEquals(OemGrantState.REVOKED,
            exactAlarmState(36, declared = true, systemAllows = false,
                previous = OemGrantState.GRANTED))
    }

    @Test fun refusalRevocationLossTransitionsAreDistinct() {
        assertEquals(OemCapabilityChange.Kind.REVOKED,
            grantTransitionKind(OemGrantState.GRANTED, OemGrantState.DENIED))
        assertEquals(OemCapabilityChange.Kind.REVOKED,
            grantTransitionKind(OemGrantState.GRANTED, OemGrantState.REVOKED))
        assertEquals(OemCapabilityChange.Kind.LOST,
            grantTransitionKind(OemGrantState.GRANTED, OemGrantState.UNAVAILABLE))
        assertEquals(OemCapabilityChange.Kind.REFUSED,
            grantTransitionKind(OemGrantState.NOT_REQUESTED, OemGrantState.DENIED))
        // Probe error after a grant is neither revocation nor loss.
        assertEquals(OemCapabilityChange.Kind.CHANGED,
            grantTransitionKind(OemGrantState.GRANTED, OemGrantState.UNKNOWN))
        assertEquals(OemCapabilityChange.Kind.GRANTED,
            grantTransitionKind(OemGrantState.DENIED, OemGrantState.GRANTED))
        assertEquals(OemCapabilityChange.Kind.APPEARED,
            grantTransitionKind(null, OemGrantState.UNAVAILABLE))
    }

    private fun hdmi(id: String, state: Int = RawInputState.CONNECTED) =
        RawTvInput(
            id = id, label = id, rawType = RawTvInputType.HDMI,
            parentId = null, servicePackage = "com.oem.tv",
            isPassthrough = true, isHidden = false,
            rawConnectionState = state,
        ).toPhysicalInput()

    private val hdmi1 = hdmi("com.oem.tv/.HdmiInputService/HW5")
    private val hdmi2 = hdmi("com.oem.tv/.HdmiInputService/HW6")

    @Test fun disconnectDuringPreviewThenReconnectSameIdRetunes() {
        val machine = TvViewStateMachine()
        assertNull(machine.onTuneAttempt(hdmi1))
        machine.onEvent(TvViewEvent.VideoAvailable(hdmi1.id))
        assertTrue(machine.videoConfirmed)
        machine.onEvent(TvViewEvent.Disconnected(hdmi1.id))
        assertEquals(TvViewState.Disconnected(hdmi1.id), machine.state.value)
        assertFalse(machine.videoConfirmed)
        assertEquals(hdmi1.id, machine.disconnectedInputId)
        // Sibling reconnecting never re-tunes HDMI1.
        assertFalse(machine.onSourceReconnected(hdmi2))
        assertEquals(hdmi1.id, machine.disconnectedInputId)
        // Same stable id, freshly eligible: re-tune allowed.
        assertTrue(machine.onSourceReconnected(hdmi1))
        assertNull(machine.disconnectedInputId)
        assertNull(machine.onTuneAttempt(hdmi1))
        assertEquals(TvViewState.Tuning(hdmi1.id), machine.state.value)
    }

    @Test fun disconnectWhilePausedBlocksBlindResume() {
        val machine = TvViewStateMachine()
        assertNull(machine.onTuneAttempt(hdmi1))
        machine.onEvent(TvViewEvent.VideoAvailable(hdmi1.id))
        machine.onPause()
        assertEquals(TvViewState.Paused(hdmi1.id), machine.state.value)
        machine.onEvent(TvViewEvent.Disconnected(hdmi1.id))
        // Visible state stays Paused, but resume must refuse.
        assertEquals(TvViewState.Paused(hdmi1.id), machine.state.value)
        assertEquals(TuneRefusal.NOT_CONNECTED, machine.resumeRefusal())
        // Reconnection while paused clears the mark but does not
        // restart video on its own.
        assertFalse(machine.onSourceReconnected(hdmi1))
        assertNull(machine.resumeRefusal())
        assertEquals(hdmi1, machine.onResume())
    }

    @Test fun rapidSwitchingStaleEventsNeverConfirmCurrentSource() {
        val machine = TvViewStateMachine()
        assertNull(machine.onTuneAttempt(hdmi1))
        assertNull(machine.onTuneAttempt(hdmi2))
        // Late event for the previous source confirms nothing.
        machine.onEvent(TvViewEvent.VideoAvailable(hdmi1.id))
        assertFalse(machine.videoConfirmed)
        assertEquals(TvViewState.Tuning(hdmi2.id), machine.state.value)
        machine.onEvent(TvViewEvent.VideoAvailable(hdmi2.id))
        assertTrue(machine.videoConfirmed)
        // Back to HDMI1: generation advanced, fresh tune required.
        val generation = machine.tuneGeneration
        assertNull(machine.onTuneAttempt(hdmi1))
        assertTrue(machine.tuneGeneration > generation)
        assertFalse(machine.videoConfirmed)
        machine.onEvent(TvViewEvent.Disconnected(hdmi2.id))
        assertEquals(TvViewState.Tuning(hdmi1.id), machine.state.value)
        assertNull(machine.disconnectedInputId)
    }

    @Test fun releaseIsIdempotentAndReconnectNeverRestartsReleased() {
        val machine = TvViewStateMachine()
        assertNull(machine.onTuneAttempt(hdmi1))
        machine.onEvent(TvViewEvent.Disconnected(hdmi1.id))
        machine.onRelease()
        machine.onRelease()
        assertEquals(TvViewState.Released, machine.state.value)
        assertTrue(machine.isReleased)
        assertEquals(TuneRefusal.RELEASED, machine.tuneRefusalFor(hdmi1))
        // Reconnection clears the mark but a released session
        // never restarts video without an explicit resume.
        assertFalse(machine.onSourceReconnected(hdmi1))
        assertEquals(TvViewState.Released, machine.state.value)
        // Pause after release is a no-op.
        machine.onPause()
        assertEquals(TvViewState.Released, machine.state.value)
        assertEquals(hdmi1, machine.onResume())
        assertNull(machine.onTuneAttempt(hdmi1))
    }

    @Test fun reconnectWithStaleEligibilityDoesNotRetune() {
        val machine = TvViewStateMachine()
        assertNull(machine.onTuneAttempt(hdmi1))
        machine.onEvent(TvViewEvent.ConnectionFailed(hdmi1.id))
        assertEquals(
            TvViewState.ConnectionFailed(hdmi1.id), machine.state.value)
        // Inventory still says disconnected: no re-tune.
        val stillGone = hdmi(hdmi1.id, RawInputState.DISCONNECTED)
        assertEquals(ConnectionStatus.DISCONNECTED, stillGone.connection)
        assertFalse(machine.onSourceReconnected(stillGone))
        // Fresh connected inventory for the same id: re-tune.
        assertTrue(machine.onSourceReconnected(hdmi1))
    }

    @Test fun staleReconnectCannotUnlockPausedSource() {
        val m = TvViewStateMachine()
        m.onTuneAttempt(hdmi1)
        m.onPause()
        m.onEvent(TvViewEvent.Disconnected(hdmi1.id))
        assertFalse(m.onSourceReconnected(hdmi(hdmi1.id, RawInputState.DISCONNECTED)))
        assertEquals(TuneRefusal.NOT_CONNECTED, m.resumeRefusal())
        assertNull(m.onResume())
        assertTrue(m.isPaused)
    }

    @Test fun lateVideoDoesNotRestorePausedOrDisconnectedInput() {
        val m = TvViewStateMachine()
        m.onTuneAttempt(hdmi1)
        m.onPause()
        m.onEvent(TvViewEvent.VideoAvailable(hdmi1.id))
        assertEquals(TvViewState.Paused(hdmi1.id), m.state.value)
        m.onResume()
        m.onTuneAttempt(hdmi1)
        m.onEvent(TvViewEvent.Disconnected(hdmi1.id))
        m.onEvent(TvViewEvent.VideoAvailable(hdmi1.id))
        assertEquals(TvViewState.Disconnected(hdmi1.id), m.state.value)
        assertTrue(m.onSourceReconnected(hdmi1))
        m.onEvent(TvViewEvent.VideoAvailable(hdmi1.id))
        assertFalse(m.videoConfirmed)
    }

    @Test fun blockedInputNeedsContentAllowedBeforeVideo() {
        val m = TvViewStateMachine()
        m.onTuneAttempt(hdmi1)
        m.onEvent(TvViewEvent.ContentBlocked(hdmi1.id))
        m.onEvent(TvViewEvent.VideoAvailable(hdmi1.id))
        assertEquals(TvViewState.ContentBlocked(hdmi1.id), m.state.value)
        m.onEvent(TvViewEvent.ContentAllowed(hdmi1.id))
        assertFalse(m.videoConfirmed)
        m.onEvent(TvViewEvent.VideoAvailable(hdmi1.id))
        assertTrue(m.videoConfirmed)
    }
}
