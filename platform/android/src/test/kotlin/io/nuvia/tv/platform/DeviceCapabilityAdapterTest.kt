package io.nuvia.tv.platform

import io.nuvia.tv.model.CapabilityStatus
import io.nuvia.tv.model.ConnectionStatus
import io.nuvia.tv.model.InputDiscovery
import io.nuvia.tv.model.SettingsKind
import io.nuvia.tv.platform.oem.OemAvailability
import io.nuvia.tv.platform.oem.OemDeviceIdentity
import io.nuvia.tv.platform.oem.OemIntentResolver
import io.nuvia.tv.platform.oem.OemProfile
import io.nuvia.tv.platform.oem.OemFormFactor
import io.nuvia.tv.platform.oem.OemPlatformFamily
import io.nuvia.tv.platform.oem.OemSettingsRegistry
import io.nuvia.tv.platform.oem.VerifiedOemAdapter
import io.nuvia.tv.platform.tvinput.PhysicalInput
import io.nuvia.tv.platform.tvinput.PhysicalSourceKind
import io.nuvia.tv.platform.tvinput.TvDiscoveryResult
import io.nuvia.tv.platform.tvinput.previewEligibilityOf
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DeviceCapabilityAdapterTest {

    private val identity = OemDeviceIdentity(
        "Maker", "TV One", "tv_one",
        "Maker/tv_one/tv_one:14/BUILD.1/1:user/release-keys", "user")
    private val profile = OemProfile(
        OemPlatformFamily.ANDROID_TV, OemFormFactor.TELEVISION,
        listOf("test"), true)

    private fun tuner() = PhysicalInput(
        id = "tuner-1", label = "Tuner", kind = PhysicalSourceKind.TUNER,
        rawType = 0, parentId = null, servicePackage = "oem.tv",
        isPassthrough = false, isHidden = false,
        connection = ConnectionStatus.CONNECTED,
        previewEligibility = previewEligibilityOf(
            false, false, PhysicalSourceKind.TUNER, ConnectionStatus.CONNECTED),
    )

    private fun entries(withVerifiedSources: Boolean, exactIdentity: Boolean) =
        OemSettingsRegistry().apply {
            if (withVerifiedSources) {
                register(VerifiedOemAdapter(
                    "adapter:maker:sources", SettingsKind.SOURCES,
                    identity.manufacturer, identity.model, identity.product,
                    identity.fingerprint, identity.buildType,
                    component = "maker.settings/.Sources",
                    proof = "proof-001", verifiedOn = "2027-01-01",
                    note = "verified").toCandidate())
            }
        }.discover(
            profile,
            OemIntentResolver { listOf("x/.Y") },
            if (exactIdentity) identity else identity.copy(model = "TV Two"),
        )

    @Test fun verifiedSourcesAdapterEnablesFallbackAndLive() = runBlocking {
        val provider = PlatformDeviceCapabilityProvider(
            discovery = { TvDiscoveryResult.Ready(listOf(tuner())) },
            settingsEntries = { entries(true, exactIdentity = true) },
        )
        val caps = provider.snapshot()
        assertTrue(caps.showLive)
        val input = (caps.discovery as InputDiscovery.Ready).inputs.single()
        assertEquals(CapabilityStatus.AVAILABLE, input.manufacturerFallback)
        assertEquals(CapabilityStatus.UNSUPPORTED, input.preview)
        assertTrue(SettingsKind.SOURCES in caps.settings)
        // Unverified image candidate is never offered as a settings kind.
        assertFalse(SettingsKind.OEM_IMAGE in caps.settings)
    }

    @Test fun noVerifiedAdapterNoFallbackInvented() = runBlocking {
        val provider = PlatformDeviceCapabilityProvider(
            discovery = { TvDiscoveryResult.Ready(listOf(tuner())) },
            settingsEntries = { entries(true, exactIdentity = false) },
        )
        val caps = provider.snapshot()
        assertFalse(caps.showLive)
        val input = (caps.discovery as InputDiscovery.Ready).inputs.single()
        assertEquals(CapabilityStatus.UNKNOWN, input.manufacturerFallback)
    }

    @Test fun unsupportedAndUnavailablePreservedNeverEmptyReady() = runBlocking {
        val unsupported = PlatformDeviceCapabilityProvider(
            discovery = { TvDiscoveryResult.Unsupported },
            settingsEntries = { entries(false, exactIdentity = true) },
        ).snapshot()
        assertEquals(InputDiscovery.Unsupported, unsupported.discovery)
        assertFalse(unsupported.showLive)

        val unavailable = PlatformDeviceCapabilityProvider(
            discovery = { TvDiscoveryResult.Unavailable("security refused") },
            settingsEntries = { entries(false, exactIdentity = true) },
        ).snapshot()
        assertEquals(InputDiscovery.Unavailable, unavailable.discovery)

        val throwing = PlatformDeviceCapabilityProvider(
            discovery = { throw RuntimeException("service died") },
            settingsEntries = { entries(false, exactIdentity = true) },
        ).snapshot()
        assertEquals(InputDiscovery.Unavailable, throwing.discovery)
        assertFalse(throwing.showLive)
    }

    @Test fun settingsErrorDoesNotEraseDiscovery() = runBlocking {
        val caps = PlatformDeviceCapabilityProvider(
            discovery = { TvDiscoveryResult.Ready(emptyList()) },
            settingsEntries = { throw RuntimeException("pm died") },
        ).snapshot()
        assertTrue(caps.discovery is InputDiscovery.Ready)
        assertTrue(caps.settings.isEmpty())
        assertFalse(caps.showLive)
        // Sanity: entry availability enum still distinguishes unknown.
        assertEquals(
            OemAvailability.UNKNOWN,
            OemSettingsRegistry().discover(profile, OemIntentResolver {
                throw RuntimeException("x")
            }).first().availability,
        )
    }
}
