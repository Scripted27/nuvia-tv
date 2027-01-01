package io.nuvia.tv.platform.oem

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * On-device checks (MiBox negative/positive cases run under NUV-NOI-004
 * once the APK is assembled). Discovery must never crash, never offer an
 * unverified entry, and privileged capabilities must never be effective.
 */
@RunWith(AndroidJUnit4::class)
class OemIntegrationInstrumentedTest {

    private val integration: AndroidOemIntegration
        get() = AndroidOemIntegration(
            ApplicationProvider.getApplicationContext<Context>())

    @Test fun inventoryIsCoherentOnDevice() {
        val inventory = integration.inventory()
        assertTrue(inventory.items.isNotEmpty())
        inventory.offerableItems().forEach {
            assertEquals(OemAvailability.AVAILABLE, it.availability)
            assertTrue(it.resolvedActivities.isNotEmpty())
        }
        assertEquals(
            inventory.offerableItems().map { it.kind }.toSet(),
            inventory.offerableKinds)
    }

    @Test fun capabilityStatesCoverWholeMatrix() {
        val states = integration.capabilityStates()
        assertEquals(oemCapabilityMatrix.size, states.size)
        states.filter {
            it.capability.access == OemAccessClass.PRIVILEGED_REFUSED
        }.forEach { assertTrue(!it.effective) }
    }

    @Test fun profileEvidenceIsPresent() {
        val profile = integration.profile()
        assertTrue(profile.evidence.isNotEmpty())
    }
}
