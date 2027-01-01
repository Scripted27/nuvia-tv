package io.nuvia.tv.platform.oem

import io.nuvia.tv.model.SettingsKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

class OemIntegrationTest {

    private val classifier = OemProfileClassifier()

    // --- Profile classification: evidence only, unknown stays unknown ---

    @Test fun googleTvFromResolvedLauncher() {
        val p = classifier.classify(OemDeviceSignals(
            systemFeatures = setOf("android.software.leanback"),
            resolvedPackages = setOf("com.google.android.apps.tv.launcherx")))
        assertEquals(OemPlatformFamily.GOOGLE_TV, p.family)
        assertTrue(p.classified)
    }

    @Test fun androidTvFromLeanbackWithoutGoogleLauncher() {
        val p = classifier.classify(OemDeviceSignals(
            systemFeatures = setOf("android.software.leanback")))
        assertEquals(OemPlatformFamily.ANDROID_TV, p.family)
    }

    @Test fun fireOsWinsOverLeanback() {
        val p = classifier.classify(OemDeviceSignals(
            manufacturer = "Amazon", model = "Fire TV Stick",
            systemFeatures = setOf("android.software.leanback")))
        assertEquals(OemPlatformFamily.FIRE_OS, p.family)
        assertEquals(OemFormFactor.STICK, p.formFactor)
    }

    @Test fun aospTvNeedsPositiveTifEvidence() {
        val p = classifier.classify(OemDeviceSignals(hasTvInputService = true))
        assertEquals(OemPlatformFamily.AOSP_TV, p.family)
        val none = classifier.classify(OemDeviceSignals(hasTvInputService = false))
        assertEquals(OemPlatformFamily.UNKNOWN, none.family)
        assertFalse(none.classified)
    }

    @Test fun projectorAndTelevisionFormFactors() {
        assertEquals(OemFormFactor.PROJECTOR,
            formFactorOf(OemDeviceSignals(model = "Laser Projector X1")))
        assertEquals(OemFormFactor.TELEVISION, formFactorOf(OemDeviceSignals(
            systemFeatures = setOf("android.hardware.type.television"),
            hasTvInputService = true)))
        assertEquals(OemFormFactor.UNKNOWN, formFactorOf(OemDeviceSignals()))
    }

    @Test fun extensibleRuleRegistration() {
        val custom = object : OemProfileRule {
            override val id = "custom"
            override val priority = 200
            override fun classify(signals: OemDeviceSignals) =
                if (signals.brand == "Acme") OemProfile(
                    OemPlatformFamily.AOSP_TV, OemFormFactor.PROJECTOR,
                    listOf("acme"), true) else null
        }
        val c = OemProfileClassifier(defaultOemProfileRules + custom)
        assertEquals(OemFormFactor.PROJECTOR,
            c.classify(OemDeviceSignals(brand = "Acme")).formFactor)
    }

    // --- Settings discovery: resolution, unverified, failure, fallback ---

    private val profile = OemProfile(
        OemPlatformFamily.GOOGLE_TV, OemFormFactor.SET_TOP_BOX,
        listOf("test"), true)

    private fun registry() = OemSettingsRegistry()

    private val fixtureIdentity = OemDeviceIdentity(
        "FixtureMaker", "Fixture TV", "fixture_product",
        "FixtureMaker/fixture/fixture:14/BUILD.1/1:user/release-keys", "user")

    private fun verifiedFixture(
        id: String, kind: SettingsKind, component: String,
    ) = VerifiedOemAdapter(
        id, kind, fixtureIdentity.manufacturer, fixtureIdentity.model,
        fixtureIdentity.product, fixtureIdentity.fingerprint,
        fixtureIdentity.buildType, component,
        proof = "fixture-proof-001", verifiedOn = "2027-01-01",
        note = "verified fixture")

    @Test fun resolvedPublicIntentIsAvailableUnresolvedIsNot() {
        val entries = registry().discover(profile, OemIntentResolver { c ->
            if (c.id == "public:system") listOf("com.android.tv.settings/.Main")
            else emptyList()
        })
        val system = entries.first { it.candidate.id == "public:system" }
        assertEquals(OemAvailability.AVAILABLE, system.availability)
        assertTrue(system.offerable)
        val sources = entries.first { it.candidate.id == "public:sources" }
        assertEquals(OemAvailability.UNAVAILABLE, sources.availability)
        assertFalse(sources.offerable)
    }

    @Test fun unverifiedCandidateNeverOfferedEvenWhenResolved() {
        val entries = registry().discover(profile, OemIntentResolver {
            listOf("oem.settings/.Display")
        })
        val image = entries.first { it.candidate.id == "public:image-via-display" }
        assertEquals(OemAvailability.UNVERIFIED, image.availability)
        assertFalse(image.offerable)
        // Best offerable per kind excludes OEM_IMAGE entirely.
        assertFalse(SettingsKind.OEM_IMAGE in registry().bestOfferable(entries))
    }

    @Test fun resolverFailureIsUnknownNeverUnavailable() {
        val entries = registry().discover(profile, OemIntentResolver {
            throw RuntimeException("pm died")
        })
        assertTrue(entries.all { it.availability == OemAvailability.UNKNOWN })
        assertTrue(entries.none { it.offerable })
    }

    @Test fun familyScopedCandidateNotApplicableElsewhere() {
        val reg = registry()
        reg.register(verifiedFixture(
            "adapter:fire:image", SettingsKind.OEM_IMAGE,
            "com.amazon.tv.settings/.Display").toCandidate()
            .copy(families = setOf(OemPlatformFamily.FIRE_OS)))
        val entries = reg.discover(profile, OemIntentResolver { listOf("x/.Y") })
        assertEquals(OemAvailability.NOT_APPLICABLE,
            entries.first { it.candidate.id == "adapter:fire:image" }.availability)
    }

    @Test fun duplicateCandidateRejectedAndVerifiedNeedsComponent() {
        val reg = registry()
        assertFailsWith<IllegalArgumentException> {
            reg.register(publicSettingsCandidates.first())
        }
        assertFailsWith<IllegalArgumentException> {
            OemSettingsCandidate("adapter:x:image", SettingsKind.OEM_IMAGE,
                "some.action", verification = OemVerification.VERIFIED_ON_HARDWARE,
                note = "no component")
        }
    }

    @Test fun bestOfferableVerifiedSpecificOnlyOnExactIdentity() {
        val reg = registry()
        reg.register(verifiedFixture(
            "adapter:oem:sound", SettingsKind.SOUND, "oem.settings/.Sound")
            .toCandidate())
        // No identity: verified adapter is not applicable, public wins.
        val anonymous = reg.discover(profile, OemIntentResolver { listOf("x/.Y") })
        assertEquals("public:sound",
            reg.bestOfferable(anonymous)[SettingsKind.SOUND]?.candidate?.id)
        // Exact device+build identity: verified specific action wins.
        val exact = reg.discover(
            profile, OemIntentResolver { listOf("x/.Y") }, fixtureIdentity)
        assertEquals("adapter:oem:sound",
            reg.bestOfferable(exact)[SettingsKind.SOUND]?.candidate?.id)
    }

    // --- Inventory for UI + dynamic disappearance ---

    @Test fun inventoryOfferableKindsAndDiff() {
        val reg = registry()
        val before = inventoryOf(profile, reg.discover(profile,
            OemIntentResolver { listOf("x/.Y") }))
        assertTrue(SettingsKind.SOURCES in before.offerableKinds)
        assertFalse(SettingsKind.OEM_IMAGE in before.offerableKinds)
        val after = inventoryOf(profile, reg.discover(profile,
            OemIntentResolver { c ->
                if (c.id == "public:sources") emptyList() else listOf("x/.Y")
            }))
        val diff = diffInventory(before, after)
        assertEquals(listOf("public:sources"), diff.disappearedOfferable)
        assertEquals(listOf("public:sources"), diff.becameUnavailable)
        assertTrue(diff.appearedOfferable.isEmpty())
    }

    // --- Launch: started, vanished, not offerable, denied passthrough ---

    @Test fun launchReResolvesAndReportsVanished() {
        val result = launchSettings(
            "public:sources", registry(), profile,
            OemIntentResolver { emptyList() },
            OemSettingsLauncher { OemLaunchResult.Started(it.candidate.id, null) })
        assertEquals(OemLaunchResult.Vanished("public:sources"), result)
    }

    @Test fun launchUnverifiedIsNotOfferable() {
        val result = launchSettings(
            "public:image-via-display", registry(), profile,
            OemIntentResolver { listOf("x/.Y") },
            OemSettingsLauncher { OemLaunchResult.Started(it.candidate.id, null) })
        assertTrue(result is OemLaunchResult.NotOfferable)
    }

    @Test fun launchStartedAndDeniedPropagate() {
        val started = launchSettings(
            "public:system", registry(), profile,
            OemIntentResolver { listOf("x/.Y") },
            OemSettingsLauncher {
                OemLaunchResult.Started(it.candidate.id, "x/.Y") })
        assertTrue(started is OemLaunchResult.Started)
        val denied = launchSettings(
            "public:system", registry(), profile,
            OemIntentResolver { listOf("x/.Y") },
            OemSettingsLauncher { OemLaunchResult.Denied(it.candidate.id) })
        assertTrue(denied is OemLaunchResult.Denied)
    }

    // --- Capability matrix: legitimacy, grant/refusal/revocation ---

    @Test fun matrixIsExhaustiveAndPrivilegedNeverRequestable() {
        assertTrue(oemCapabilityMatrix.size >= 18)
        assertEquals(oemCapabilityMatrix.size,
            oemCapabilityMatrix.map { it.id }.distinct().size)
        oemCapabilityMatrix
            .filter { it.access == OemAccessClass.PRIVILEGED_REFUSED }
            .forEach { assertFalse(it.requestableByStandardApk, it.id) }
        oemCapabilityMatrix.forEach { assertTrue(it.fallback.isNotBlank(), it.id) }
        // ADB row exists and is owned by Diagnostics coordination.
        val adb = oemCapabilityMatrix.first {
            it.access == OemAccessClass.ADB_OPTIONAL_EXTERNAL }
        assertTrue(adb.owner.contains("Provisioning"))
        assertFalse(adb.requestableByStandardApk)
    }

    private fun state(id: String, s: OemGrantState) = OemCapabilityState(
        oemCapabilityMatrix.first { it.id == id }, s, "test")

    @Test fun revocationRemovesEffectiveCapabilityImmediately() {
        val granted = listOf(state("notifications.post", OemGrantState.GRANTED))
        assertTrue("notifications.post" in effectiveCapabilityIds(granted))
        val revoked = listOf(state("notifications.post", OemGrantState.REVOKED))
        assertFalse("notifications.post" in effectiveCapabilityIds(revoked))
        val changes = diffCapabilityStates(granted, revoked)
        assertEquals(1, changes.size)
        assertEquals(OemCapabilityChange.Kind.REVOKED, changes[0].kind)
    }

    @Test fun refusalGrantAndLossDiffKinds() {
        val before = listOf(
            state("overlay.draw", OemGrantState.NOT_REQUESTED),
            state("home.role", OemGrantState.DENIED),
            state("sources.preview", OemGrantState.GRANTED))
        val after = listOf(
            state("overlay.draw", OemGrantState.DENIED),
            state("home.role", OemGrantState.GRANTED),
            state("sources.preview", OemGrantState.UNAVAILABLE))
        val byId = diffCapabilityStates(before, after).associateBy { it.id }
        assertEquals(OemCapabilityChange.Kind.REFUSED, byId["overlay.draw"]?.kind)
        assertEquals(OemCapabilityChange.Kind.GRANTED, byId["home.role"]?.kind)
        assertEquals(OemCapabilityChange.Kind.LOST, byId["sources.preview"]?.kind)
        // NONE-access capability unavailable is not effective.
        assertFalse("sources.preview" in effectiveCapabilityIds(after))
    }

    @Test fun privilegedNeverEffectiveEvenIfClaimedGranted() {
        val claimed = listOf(state("packages.query-all", OemGrantState.GRANTED))
        assertFalse("packages.query-all" in effectiveCapabilityIds(claimed))
    }
}
