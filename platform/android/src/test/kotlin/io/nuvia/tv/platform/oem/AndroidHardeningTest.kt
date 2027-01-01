package io.nuvia.tv.platform.oem

import io.nuvia.tv.model.CapabilityStatus
import io.nuvia.tv.model.ConnectionStatus
import io.nuvia.tv.platform.tvinput.RawInputState
import io.nuvia.tv.platform.tvinput.RawTvInput
import io.nuvia.tv.platform.tvinput.RawTvInputType
import io.nuvia.tv.platform.tvinput.VideoFreezeMode
import io.nuvia.tv.platform.tvinput.applyDisconnectedSourceMarks
import io.nuvia.tv.platform.tvinput.videoFreezeMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * NUV-NOI-010 — audit hardening, pure JVM.
 * API levels under test: 24 (minSdk), 26 (install gate), 34 (MiBox),
 * 36 (setVideoFrozen / compileSdk).
 */
class AndroidHardeningTest {

    @Test fun videoFreezeNativeOnlyFromApi36() {
        assertEquals(VideoFreezeMode.HIDE_AND_MUTE_FALLBACK, videoFreezeMode(24))
        assertEquals(VideoFreezeMode.HIDE_AND_MUTE_FALLBACK, videoFreezeMode(26))
        // MiBox API 34 must never reach setVideoFrozen (absent there).
        assertEquals(VideoFreezeMode.HIDE_AND_MUTE_FALLBACK, videoFreezeMode(34))
        assertEquals(VideoFreezeMode.HIDE_AND_MUTE_FALLBACK, videoFreezeMode(35))
        assertEquals(VideoFreezeMode.NATIVE_API36, videoFreezeMode(36))
    }

    @Test fun installRequestAcrossApiLevelsAndDeclaration() {
        // Below API 26: no gate, UNAVAILABLE whatever the answers claim.
        assertEquals(OemGrantState.UNAVAILABLE,
            installRequestState(24, declared = true, systemAllows = true))
        assertEquals(OemGrantState.UNAVAILABLE,
            installRequestState(25, declared = false, systemAllows = null))
        // API 26+: undeclared is NOT_DECLARED, never DENIED.
        assertEquals(OemGrantState.NOT_DECLARED,
            installRequestState(26, declared = false, systemAllows = false))
        assertEquals(OemGrantState.NOT_DECLARED,
            installRequestState(34, declared = false, systemAllows = null))
        // Unreadable manifest/system answer is UNKNOWN.
        assertEquals(OemGrantState.UNKNOWN,
            installRequestState(34, declared = null, systemAllows = true))
        assertEquals(OemGrantState.UNKNOWN,
            installRequestState(36, declared = true, systemAllows = null))
        assertEquals(OemGrantState.GRANTED,
            installRequestState(34, declared = true, systemAllows = true))
        assertEquals(OemGrantState.DENIED,
            installRequestState(36, declared = true, systemAllows = false))
    }

    @Test fun roleAvailableIsNeverHeld() {
        // Before API 29 RoleManager does not exist: UNAVAILABLE
        // (NUV-NOI-011), never a fake grant from claimed answers.
        assertEquals(OemGrantState.UNAVAILABLE,
            roleState(24, servicePresent = true, available = true, held = true))
        assertEquals(OemGrantState.UNAVAILABLE,
            roleState(26, servicePresent = true, available = true, held = true))
        assertEquals(OemGrantState.UNAVAILABLE,
            roleState(34, servicePresent = false, available = null, held = null))
        assertEquals(OemGrantState.UNKNOWN,
            roleState(34, servicePresent = true, available = null, held = null))
        assertEquals(OemGrantState.UNAVAILABLE,
            roleState(34, servicePresent = true, available = false, held = null))
        // Available but not held: DENIED, never GRANTED.
        assertEquals(OemGrantState.DENIED,
            roleState(34, servicePresent = true, available = true, held = false))
        assertEquals(OemGrantState.UNKNOWN,
            roleState(36, servicePresent = true, available = true, held = null))
        assertEquals(OemGrantState.GRANTED,
            roleState(36, servicePresent = true, available = true, held = true))
    }

    @Test fun otherRolesGrantedOnlyWhenHeld() {
        assertEquals(OemGrantState.DENIED, otherRolesState(listOf(
            RoleObservation(available = true, held = false),
            RoleObservation(available = false, held = null))))
        assertEquals(OemGrantState.GRANTED, otherRolesState(listOf(
            RoleObservation(available = true, held = false),
            RoleObservation(available = true, held = true))))
        assertEquals(OemGrantState.UNKNOWN, otherRolesState(listOf(
            RoleObservation(available = null, held = null))))
        assertEquals(OemGrantState.UNAVAILABLE, otherRolesState(listOf(
            RoleObservation(available = false, held = null))))
    }

    @Test fun probeErrorsAreUnknownNeverRefusalOrNotDeclared() {
        assertEquals(OemGrantState.UNKNOWN,
            classifyPermissionState(declared = null, granted = false, null))
        assertEquals(OemGrantState.UNKNOWN,
            classifyPermissionState(declared = true, granted = null, null))
        assertEquals(OemGrantState.UNKNOWN,
            classifyPermissionState(declared = false, granted = true, null))
        assertEquals(OemGrantState.NOT_DECLARED,
            classifyPermissionState(declared = false, granted = false, null))
        assertEquals(OemGrantState.UNKNOWN, booleanProbeState(null))
        assertEquals(OemGrantState.GRANTED, booleanProbeState(true))
        assertEquals(OemGrantState.DENIED, booleanProbeState(false))
    }

    @Test fun notificationListenerInaccessibleIsUnknownNotDenied() {
        val pkg = "io.nuvia.tv"
        assertEquals(OemGrantState.UNKNOWN,
            notificationListenerState(null, readFailed = true, pkg))
        assertEquals(OemGrantState.DENIED,
            notificationListenerState(null, readFailed = false, pkg))
        assertEquals(OemGrantState.DENIED,
            notificationListenerState("", readFailed = false, pkg))
        assertEquals(OemGrantState.GRANTED, notificationListenerState(
            "com.other/.Listener:$pkg/.NotificationListener",
            readFailed = false, pkg))
        // Prefix lookalike package must not match.
        assertEquals(OemGrantState.DENIED, notificationListenerState(
            "io.nuvia.tv.evil/.Listener", readFailed = false, pkg))
    }

    private fun hdmi(id: String, label: String) = RawTvInput(
        id = id, label = label, rawType = RawTvInputType.HDMI,
        parentId = null, servicePackage = "com.oem.tv",
        isPassthrough = true, isHidden = false,
        rawConnectionState = RawInputState.CONNECTED,
    ).toPhysicalInput()

    @Test fun disconnectMarksUseRealTvInputIdsExactInputOnly() {
        // Real-format TvInput ids (service component + hardware id).
        val hdmi1 = hdmi("com.oem.tv/.HdmiInputService/HW5", "HDMI 1")
        val hdmi2 = hdmi("com.oem.tv/.HdmiInputService/HW6", "HDMI 2")
        assertTrue(hdmi1.previewCandidate && hdmi2.previewCandidate)
        val marked = applyDisconnectedSourceMarks(
            listOf(hdmi1, hdmi2), setOf(hdmi1.id))
        assertEquals(ConnectionStatus.DISCONNECTED, marked[0].connection)
        assertEquals(CapabilityStatus.UNAVAILABLE, marked[0].previewEligibility)
        assertFalse(marked[0].previewCandidate)
        // HDMI2 untouched by the HDMI1 mark.
        assertEquals(ConnectionStatus.CONNECTED, marked[1].connection)
        assertTrue(marked[1].previewCandidate)
        // No mark: inventory returned as observed.
        assertEquals(listOf(hdmi1, hdmi2),
            applyDisconnectedSourceMarks(listOf(hdmi1, hdmi2), emptySet()))
    }

    @Test fun hiddenQueryFailureIsUnknownNeverVisible() {
        val input = RawTvInput(
            id = "com.oem.tv/.HdmiInputService/HW5", label = "HDMI 1",
            rawType = RawTvInputType.HDMI, parentId = null,
            servicePackage = "com.oem.tv", isPassthrough = true,
            isHidden = false, isHiddenKnown = false,
            rawConnectionState = RawInputState.CONNECTED,
        ).toPhysicalInput()
        assertFalse(input.isHiddenKnown)
        assertEquals(CapabilityStatus.UNKNOWN, input.previewEligibility)
        assertFalse(input.previewCandidate)
    }

    @Test fun manualRefreshPropagatesToSnapshotCollectors() {
        var granted = true
        val orchestrator = CapabilityOrchestrator {
            listOf(OemCapabilityState(
                OemCapability("usage.stats", "usage",
                    OemAccessClass.SPECIAL_ACCESS,
                    fallback = "fallback", owner = "Noisette"),
                if (granted) OemGrantState.GRANTED else OemGrantState.REVOKED,
                "probe"))
        }
        assertEquals(null, orchestrator.snapshots.value)
        orchestrator.refresh(CapabilityTrigger.STARTUP)
        assertEquals(1L, orchestrator.snapshots.value?.sequence)
        granted = false
        // Host-initiated MANUAL refresh must reach collectors
        // through the snapshot stream, not only its caller.
        val manual = orchestrator.refresh(CapabilityTrigger.MANUAL)
        assertEquals(manual, orchestrator.snapshots.value)
        assertEquals(CapabilityTrigger.MANUAL,
            orchestrator.snapshots.value?.trigger)
        assertTrue(orchestrator.snapshots.value!!.usableEffectiveIds.isEmpty())
    }
}
