package io.nuvia.tv.platform.oem

import io.nuvia.tv.model.SettingsKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Android-free OEM registry/selection tests (NUV-NOI-006 lots 2-3). */
class OemSelectionRegistryTest {

    private val identity = OemDeviceIdentity(
        "Maker", "TV One", "tv_one",
        "Maker/tv_one/tv_one:14/BUILD.1/1:user/release-keys", "user")
    private val profile = OemProfile(
        OemPlatformFamily.ANDROID_TV, OemFormFactor.TELEVISION,
        listOf("test"), true)

    private fun adapter(
        id: String = "adapter:maker:sources",
        kind: SettingsKind = SettingsKind.SOURCES,
        identity: OemDeviceIdentity = this.identity,
    ) = VerifiedOemAdapter(
        id, kind, identity.manufacturer, identity.model, identity.product,
        identity.fingerprint, identity.buildType,
        component = "maker.settings/.Sources",
        proof = "proof-2027-001", verifiedOn = "2027-01-01",
        note = "verified on exact device/build")

    @Test fun verifiedAdapterRequiresEveryProofField() {
        assertFailsWith<IllegalArgumentException> {
            adapter().copy(manufacturer = " ")
        }
        assertFailsWith<IllegalArgumentException> { adapter().copy(model = "") }
        assertFailsWith<IllegalArgumentException> { adapter().copy(product = "") }
        assertFailsWith<IllegalArgumentException> { adapter().copy(fingerprint = "") }
        assertFailsWith<IllegalArgumentException> { adapter().copy(buildType = "") }
        assertFailsWith<IllegalArgumentException> {
            adapter().copy(component = "no-slash")
        }
        assertFailsWith<IllegalArgumentException> { adapter().copy(proof = "") }
        assertFailsWith<IllegalArgumentException> {
            adapter().copy(verifiedOn = "01/01/2027")
        }
    }

    @Test fun registryLookupIsExactDeviceAndBuildOnly() {
        val registry = VerifiedOemAdapterRegistry(listOf(adapter()))
        assertEquals(1, registry.adaptersFor(identity).size)
        assertEquals(adapter(), registry.adapterFor(identity, SettingsKind.SOURCES))
        // Manufacturer case is the only tolerated difference.
        assertEquals(1, registry.adaptersFor(
            identity.copy(manufacturer = "maker")).size)
        // Any other field differing = no adapter, no fallback.
        assertTrue(registry.adaptersFor(identity.copy(model = "TV Two")).isEmpty())
        assertTrue(registry.adaptersFor(identity.copy(product = "tv_two")).isEmpty())
        assertTrue(registry.adaptersFor(
            identity.copy(fingerprint = identity.fingerprint + ".1")).isEmpty())
        assertTrue(registry.adaptersFor(identity.copy(buildType = "userdebug")).isEmpty())
        assertTrue(registry.adaptersFor(
            identity.copy(manufacturer = "Other")).isEmpty())
        assertTrue(registry.adaptersFor(null).isEmpty())
        assertFailsWith<IllegalArgumentException> { registry.register(adapter()) }
    }

    @Test fun verifiedCandidateOfferedOnlyOnExactIdentity() {
        val reg = OemSettingsRegistry()
        reg.register(adapter().toCandidate())
        val resolver = OemIntentResolver { listOf("maker.settings/.Sources") }
        val exact = reg.discover(profile, resolver, identity)
            .first { it.candidate.id == "adapter:maker:sources" }
        assertEquals(OemAvailability.AVAILABLE, exact.availability)
        val otherBuild = reg.discover(
            profile, resolver, identity.copy(fingerprint = "other"))
            .first { it.candidate.id == "adapter:maker:sources" }
        assertEquals(OemAvailability.NOT_APPLICABLE, otherBuild.availability)
        val anonymous = reg.discover(profile, resolver)
            .first { it.candidate.id == "adapter:maker:sources" }
        assertEquals(OemAvailability.NOT_APPLICABLE, anonymous.availability)
    }

    @Test fun selectionDistinguishesSpecificGenericUnverifiedUnknown() {
        val reg = OemSettingsRegistry()
        reg.register(adapter(
            id = "adapter:maker:image", kind = SettingsKind.OEM_IMAGE)
            .copy(component = "maker.settings/.Image").toCandidate())
        val resolver = OemIntentResolver { listOf("x/.Y") }
        // Exact identity: verified specific image action selected.
        val exact = selectSettings(
            reg.discover(profile, resolver, identity), SettingsKind.OEM_IMAGE)
        assertTrue(exact is OemSettingsSelection.Specific && exact.verified)
        // Other build: only the unverified generic candidate remains.
        val other = selectSettings(
            reg.discover(profile, resolver, identity.copy(model = "TV Two")),
            SettingsKind.OEM_IMAGE)
        assertTrue(other is OemSettingsSelection.Unverified)
        // Public specific action selected as specific, not generic.
        val sound = selectSettings(
            reg.discover(profile, resolver, identity), SettingsKind.SOUND)
        assertTrue(sound is OemSettingsSelection.Specific && !sound.verified)
        // Nothing resolves: unavailable. Resolution error: unknown.
        val none = selectSettings(
            reg.discover(profile, OemIntentResolver { emptyList() }, identity),
            SettingsKind.SOUND)
        assertTrue(none is OemSettingsSelection.Unavailable)
        val error = selectSettings(
            reg.discover(profile, OemIntentResolver {
                throw RuntimeException("pm died")
            }, identity),
            SettingsKind.SOUND)
        assertTrue(error is OemSettingsSelection.Unknown)
    }

    @Test fun genericFallbackSelectedOnlyWhenOfferableAndNoSpecific() {
        val generic = OemSettingsCandidate(
            "public:display-as-image", SettingsKind.OEM_IMAGE,
            "android.settings.DISPLAY_SETTINGS",
            verification = OemVerification.PUBLIC_STANDARD,
            role = OemCandidateRole.GENERIC_FALLBACK,
            note = "generic display menu")
        val reg = OemSettingsRegistry(listOf(generic))
        val selection = selectSettings(
            reg.discover(profile, OemIntentResolver { listOf("x/.Y") }),
            SettingsKind.OEM_IMAGE)
        assertTrue(selection is OemSettingsSelection.GenericFallback)
    }

    @Test fun signalsIdentityNeedsEveryField() {
        val full = OemDeviceSignals(
            manufacturer = "Maker", model = "TV One", product = "tv_one",
            fingerprint = identity.fingerprint, buildType = "user")
        assertEquals(identity, full.identity())
        assertEquals(null, full.copy(fingerprint = null).identity())
        assertEquals(null, full.copy(product = " ").identity())
    }
}
