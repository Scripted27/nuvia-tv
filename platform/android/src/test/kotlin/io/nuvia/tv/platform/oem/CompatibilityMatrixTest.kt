package io.nuvia.tv.platform.oem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CompatibilityMatrixTest {

    @Test fun miboxConfirmedCellsHaveEvidenceAndExactIdentity() {
        assertEquals("MiTV-AFMU0", miboxProfile.model)
        assertTrue(miboxProfile.fingerprint.contains("UKG3.250826.001"))
        assertEquals(CompatStatus.CONFIRMED,
            miboxProfile.statusOf("catalogue.discovery"))
        assertEquals(CompatStatus.UNSUPPORTED,
            miboxProfile.statusOf("tvinput.sources"))
        assertEquals(CompatStatus.UNKNOWN, miboxProfile.statusOf("no.such.cap"))
    }

    @Test fun untestedClassesAreNeverOfferable() {
        val untested = compatibilityMatrix.drop(1)
        assertEquals(6, untested.size)
        for (profile in untested) {
            assertEquals(DeviceProfile.NOT_MEASURED, profile.model)
            for (cap in compatCapabilities) {
                assertEquals(CompatStatus.NOT_TESTED, profile.statusOf(cap))
                assertFalse(offerable(profile.statusOf(cap), liveProbeOk = true))
            }
        }
    }

    @Test fun confirmedWithoutEvidenceOrIdentityIsRefused() {
        try {
            CompatCell("x", CompatStatus.CONFIRMED, "")
            fail("CONFIRMED without evidence must be refused")
        } catch (expected: IllegalArgumentException) { }
        try {
            DeviceProfile(DeviceClass.FIRE_TV, DeviceProfile.NOT_MEASURED,
                DeviceProfile.NOT_MEASURED,
                listOf(CompatCell("x", CompatStatus.CONFIRMED, "claim")))
            fail("CONFIRMED without exact model+firmware must be refused")
        } catch (expected: IllegalArgumentException) { }
    }

    @Test fun detectedNeedsLiveProbeUnknownNeverOffered() {
        assertTrue(offerable(CompatStatus.CONFIRMED, liveProbeOk = false))
        assertTrue(offerable(CompatStatus.DETECTED, liveProbeOk = true))
        assertFalse(offerable(CompatStatus.DETECTED, liveProbeOk = false))
        assertFalse(offerable(CompatStatus.UNKNOWN, liveProbeOk = true))
        assertFalse(offerable(CompatStatus.UNSUPPORTED, liveProbeOk = true))
    }

    @Test fun revocationAndDisappearanceDowngradeOffer() {
        // Grant -> revoke: live probe flips, DETECTED stops being offered.
        val status = miboxProfile.statusOf("display.hdr")
        assertEquals(CompatStatus.DETECTED, status)
        assertTrue(offerable(status, liveProbeOk = true))
        assertFalse(offerable(status, liveProbeOk = false))
        // Disappeared capability: absent from profile -> UNKNOWN, not offered.
        val shrunk = miboxProfile.copy(
            cells = miboxProfile.cells.filter { it.capability != "audio.hdmi" })
        assertEquals(CompatStatus.UNKNOWN, shrunk.statusOf("audio.hdmi"))
        assertFalse(offerable(shrunk.statusOf("audio.hdmi"), liveProbeOk = true))
    }

    @Test fun noVerifiedOemAdapterByDefault() {
        val registry = VerifiedOemAdapterRegistry()
        val identity = OemDeviceIdentity(
            "Xiaomi", "MiTV-AFMU0", "twilight", miboxProfile.fingerprint, "user")
        assertTrue(registry.adaptersFor(identity).isEmpty())
    }
}
