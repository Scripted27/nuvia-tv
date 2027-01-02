package io.nuvia.tv.provisioning

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProvisioningContractsTest {
    @Test fun invalidScopesAndExpiryOverflowAreRejected() {
        val pending = ProvisioningConsent(state = ConsentState.PAIRING_PENDING)
        assertFalse(ConsentPolicy.scopeCoversOperation(listOf(" "), " "))
        assertTrue(ConsentPolicy.grant(pending, setOf(" "), true, 0) is ConsentDecision.Rejected)
        assertTrue(ConsentPolicy.grant(pending, setOf("read"), true, Long.MAX_VALUE) is ConsentDecision.Rejected)
        assertFalse(ProvisioningConsent(ConsentState.CONSENTED, emptySet(), 0, 20).isActiveAt(10))
    }

    @Test fun subsequentChangesCannotExtendAnAcceptedScope() {
        val requested = mutableSetOf("read")
        val accepted = ConsentPolicy.grant(
            ProvisioningConsent(state = ConsentState.PAIRING_PENDING), requested, true, 10,
        ) as ConsentDecision.Accepted
        requested += "write"
        assertEquals(setOf("read"), accepted.consent.consentedPermissions)
    }


    @Test fun classicIsDefaultMode() {
        val consent = ProvisioningConsent()
        assertEquals(ProvisioningMode.CLASSIC, consent.effectiveModeAt(nowMillis = 0L))
    }

    @Test fun pairingRequiresUserGesture() {
        val decision = ConsentPolicy.requestPairing(ProvisioningConsent(), userInitiated = false)
        assertEquals(ConsentDecision.Rejected(ConsentRejection.NOT_USER_INITIATED), decision)
    }

    @Test fun grantRequiresPairingConfirmation() {
        val decision = ConsentPolicy.grant(
            ProvisioningConsent(state = ConsentState.PAIRING_PENDING),
            permissions = setOf("android.permission.READ_LOGS"),
            pairingConfirmedByUser = false, nowMillis = 0L,
        )
        assertEquals(ConsentDecision.Rejected(ConsentRejection.PAIRING_NOT_CONFIRMED), decision)
    }

    @Test fun grantRequiresExplicitScope() {
        val decision = ConsentPolicy.grant(
            ProvisioningConsent(state = ConsentState.PAIRING_PENDING),
            permissions = emptySet(),
            pairingConfirmedByUser = true, nowMillis = 0L,
        )
        assertEquals(ConsentDecision.Rejected(ConsentRejection.EMPTY_SCOPE), decision)
    }

    @Test fun consentedModeExpiresBackToClassic() {
        val decision = ConsentPolicy.grant(
            ProvisioningConsent(state = ConsentState.PAIRING_PENDING),
            permissions = setOf("android.permission.READ_LOGS"),
            pairingConfirmedByUser = true, nowMillis = 1_000L,
            requestedDurationMillis = 5_000L,
        )
        val consent = (decision as ConsentDecision.Accepted).consent
        assertEquals(
            ProvisioningMode.EXTERNAL_ADB_OPTIONAL,
            consent.effectiveModeAt(nowMillis = 2_000L),
        )
        assertEquals(ProvisioningMode.CLASSIC, consent.effectiveModeAt(nowMillis = 7_000L))
    }

    @Test fun consentDurationOverThirtyDaysIsRefused() {
        val decision = ConsentPolicy.grant(
            ProvisioningConsent(state = ConsentState.PAIRING_PENDING),
            permissions = setOf("android.permission.DUMP"),
            pairingConfirmedByUser = true, nowMillis = 0L,
            requestedDurationMillis = ConsentPolicy.MAX_CONSENT_MILLIS + 1,
        )
        assertEquals(
            ConsentDecision.Rejected(ConsentRejection.DURATION_TOO_LONG), decision)
    }

    @Test fun revocationIsImmediateAndFinal() {
        val granted = (ConsentPolicy.grant(
            ProvisioningConsent(state = ConsentState.PAIRING_PENDING),
            permissions = setOf("android.permission.READ_LOGS"),
            pairingConfirmedByUser = true, nowMillis = 0L,
        ) as ConsentDecision.Accepted).consent
        val revoked = ConsentPolicy.revoke(granted)
        assertEquals(ProvisioningMode.CLASSIC, revoked.effectiveModeAt(nowMillis = 1L))
        assertTrue(revoked.consentedPermissions.isEmpty())
        val regrant = ConsentPolicy.grant(
            revoked, setOf("android.permission.READ_LOGS"),
            pairingConfirmedByUser = true, nowMillis = 2L,
        )
        assertEquals(ConsentDecision.Rejected(ConsentRejection.ALREADY_REVOKED), regrant)
    }

    @Test fun returnToClassicAlwaysAvailable() {
        val back = ConsentPolicy.returnToClassic(
            ProvisioningConsent(state = ConsentState.CONSENTED),
        )
        assertEquals(ProvisioningMode.CLASSIC, back.effectiveModeAt(nowMillis = 0L))
    }

    @Test fun noInventoryPermissionIsRequiredForCore() {
        assertTrue(PermissionInventory.candidates.none { it.requiredForCore })
        assertTrue(PermissionInventory.candidates.all {
            it.justification.isNotBlank() && it.revocation.isNotBlank() &&
                it.classicFallback.isNotBlank()
        })
    }

    @Test fun unverifiedPermissionsEnableNothing() {
        assertTrue(PermissionInventory.candidates.none { it.mayEnableFeature })
    }

    @Test fun accessibilityServiceIsNotGrantable() {
        val candidate = PermissionInventory.byName(
            "android.permission.BIND_ACCESSIBILITY_SERVICE",
        )
        assertEquals(GrantMechanism.NOT_GRANTABLE, candidate?.mechanism)
        assertFalse(candidate!!.mayEnableFeature)
    }

    @Test fun requiredForCoreIsRejectedByConstruction() {
        assertFailsWith<IllegalArgumentException> {
            PermissionCandidate(
                name = "x", mechanism = GrantMechanism.ADB_PM_GRANT,
                accessibility = GrantAccessibility.UNVERIFIED,
                justification = "j", risk = "r", revocation = "rev",
                classicFallback = "f", requiredForCore = true,
            )
        }
    }

    @Test fun persistentShellAndRootAreForbidden() {
        assertFailsWith<IllegalArgumentException> {
            ProvisioningSessionPolicy(persistentShellAllowed = true)
        }
        assertFailsWith<IllegalArgumentException> {
            ProvisioningSessionPolicy(rootAllowed = true)
        }
        assertFailsWith<IllegalArgumentException> {
            ProvisioningSessionPolicy(autoReconnectAllowed = true)
        }
    }
}
