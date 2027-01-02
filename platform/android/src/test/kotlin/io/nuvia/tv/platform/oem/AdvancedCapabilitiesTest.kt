package io.nuvia.tv.platform.oem

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** NUV-NOI-007 — advanced capabilities on the single existing matrix. */
class AdvancedCapabilitiesTest {

    @Test fun matrixExtendedWithDomainsAndChannels() {
        assertTrue(oemCapabilityMatrix.size >= 40, "${oemCapabilityMatrix.size}")
        val domains = oemCapabilityMatrix.map { it.domain }.toSet()
        for (d in listOf("storage", "hardware", "display", "audio",
            "energy", "peripherals", "accessibility", "roles",
            "settings", "notifications", "privacy", "applications")) {
            assertTrue(d in domains, d)
        }
        val adb = oemCapabilityMatrix.filter {
            it.channel == OemCapabilityChannel.ADB_ASSISTED }
        assertEquals(listOf("diagnostics.extended"), adb.map { it.id })
        assertTrue(oemCapabilityMatrix
            .filter { it.access == OemAccessClass.PRIVILEGED_REFUSED }
            .all { it.channel == OemCapabilityChannel.OEM_PRIVILEGED })
    }

    @Test fun policyRefusedRuntimeNeverRequestableNorEffective() {
        for (id in listOf("runtime.microphone", "runtime.camera",
            "runtime.location", "storage.manage-all")) {
            val cap = oemCapabilityMatrix.first { it.id == id }
            assertFalse(cap.requestableByStandardApk, id)
        }
        val claimed = OemCapabilityState(
            oemCapabilityMatrix.first { it.id == "storage.manage-all" },
            OemGrantState.GRANTED, "test")
        assertFalse(claimed.effective)
    }

    @Test fun policyRefusedArtificiallyGrantedStaysInactiveEverywhere() {
        // Even if a probe/user artificially reports GRANTED, a
        // policy-refused row is never effective, in any surface.
        val refused = oemCapabilityMatrix.filter { it.policyRefused }
        assertTrue(refused.isNotEmpty())
        val claimed = refused.map {
            OemCapabilityState(it, OemGrantState.GRANTED, "artificial grant")
        }
        assertTrue(claimed.none { it.effective })
        assertEquals(emptySet(), effectiveCapabilityIds(claimed))
        assertEquals(emptySet(), capabilitySnapshot(emptyList(), claimed).effectiveIds)
        assertTrue(capabilityUiRows(claimed).none { it.effective })
    }

    @Test fun servicePresenceAloneNeverGrantsFunctionalCapability() {
        // TvInputManager/DisplayManager/AudioManager present, but no
        // functional evidence read yet: UNKNOWN, never GRANTED.
        assertEquals(OemGrantState.UNKNOWN, functionalProbeState(true, null))
        // Observed empty functional set (no passthrough input, no HDR
        // type, no output encoding): UNAVAILABLE.
        assertEquals(OemGrantState.UNAVAILABLE, functionalProbeState(true, 0))
        // Absent service: UNAVAILABLE whatever the count claims.
        assertEquals(OemGrantState.UNAVAILABLE, functionalProbeState(false, 3))
        assertEquals(OemGrantState.UNAVAILABLE, functionalProbeState(false, null))
        // Positive functional evidence is the only GRANTED path.
        assertEquals(OemGrantState.GRANTED, functionalProbeState(true, 1))
        // Discovery only: reading an empty inventory is the function,
        // but unreadable inventory stays UNKNOWN.
        assertEquals(OemGrantState.GRANTED,
            functionalProbeState(true, 0, emptyIsFunctional = true))
        assertEquals(OemGrantState.UNKNOWN,
            functionalProbeState(true, null, emptyIsFunctional = true))
    }

    @Test fun classifyPermissionDistinguishesAllStates() {
        assertEquals(OemGrantState.NOT_DECLARED,
            classifyPermissionState(false, false, null))
        assertEquals(OemGrantState.GRANTED,
            classifyPermissionState(true, true, null))
        assertEquals(OemGrantState.NOT_REQUESTED,
            classifyPermissionState(true, false, null))
        assertEquals(OemGrantState.REVOKED,
            classifyPermissionState(true, false, OemGrantState.GRANTED))
        assertEquals(OemGrantState.DENIED,
            classifyPermissionState(true, false, OemGrantState.DENIED))
        assertEquals(OemGrantState.NOT_REQUESTED,
            classifyPermissionState(true, false, OemGrantState.NOT_DECLARED))
    }

    @Test fun noneRowEffectiveOnlyWhenProbedGranted() {
        val cap = oemCapabilityMatrix.first { it.id == "sources.discover" }
        assertTrue(OemCapabilityState(cap, OemGrantState.GRANTED, "t").effective)
        assertFalse(OemCapabilityState(cap, OemGrantState.UNAVAILABLE, "t").effective)
        assertFalse(OemCapabilityState(cap, OemGrantState.UNKNOWN, "t").effective)
    }

    @Test fun snapshotAndUiRowsForDiagnosticsAndSettings() {
        fun st(id: String, s: OemGrantState) = OemCapabilityState(
            oemCapabilityMatrix.first { it.id == id }, s, "test")
        val before = listOf(st("usage.stats", OemGrantState.GRANTED),
            st("display.hdr", OemGrantState.GRANTED))
        val now = listOf(st("usage.stats", OemGrantState.REVOKED),
            st("display.hdr", OemGrantState.GRANTED))
        val snap = capabilitySnapshot(before, now)
        assertEquals(setOf("display.hdr"), snap.effectiveIds)
        assertEquals(1, snap.changes.size)
        assertEquals(OemCapabilityChange.Kind.REVOKED, snap.changes[0].kind)
        val rows = capabilityUiRows(now)
        assertEquals("display", rows[1].domain)
        assertTrue(rows[1].effective)
        assertFalse(rows[0].effective)
    }
}
