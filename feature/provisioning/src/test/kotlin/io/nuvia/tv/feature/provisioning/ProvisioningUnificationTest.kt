package io.nuvia.tv.feature.provisioning

import io.nuvia.tv.provisioning.ConsentPolicy
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** NUV-LUM-007 : tests négatifs d'unification, refus par défaut. */
class ProvisioningUnificationTest {
    private val day = 24L * 60 * 60 * 1000
    private fun consent(scope: List<String> = listOf("install"),
                        expires: Long = 1000, granted: Long = 0,
                        revoked: Boolean = false) =
        BoundConsent("mibox", OperationKind.INSTALL_ASSISTED, scope, expires, granted, revoked)

    @Test fun unknownPackageRefusedByDefault() {
        assertFalse(PreservationPolicy.mayTouch("com.example.inconnu"))
        assertFalse(ProvisioningHardening.mayTouchStrict("org.autre.app"))
        assertTrue(PreservationPolicy.mayTouch("io.nuvia.tv"))
    }
    @Test fun targetOtherThanNuviaRefusedUnlessExplicitlyValidated() {
        assertFalse(PreservationPolicy.mayTouch("com.example.app"))
        assertTrue(PreservationPolicy.mayTouch("com.example.app", setOf("com.example.app")))
        assertFalse(PreservationPolicy.mayTouch("com.xiaomi.tv", setOf("com.xiaomi.tv")))
    }
    @Test fun expiredConsentRefusedAtBoundary() {
        assertFalse(ProvisioningHardening.consentValid(consent(), "mibox",
            OperationKind.INSTALL_ASSISTED, true, 1000))
    }
    @Test fun revokedConsentRefusedImmediately() {
        val c = ProvisioningHardening.revoke(consent())
        assertFalse(ProvisioningHardening.consentValid(c, "mibox",
            OperationKind.INSTALL_ASSISTED, true, 500))
    }
    @Test fun consentForOtherDeviceRefused() {
        assertFalse(ProvisioningHardening.consentValid(consent(), "tdsystems",
            OperationKind.INSTALL_ASSISTED, true, 500))
    }
    @Test fun insufficientScopeRefused() {
        assertFalse(ProvisioningHardening.consentValid(consent(listOf("detect")), "mibox",
            OperationKind.INSTALL_ASSISTED, true, 500))
        assertFalse(ProvisioningHardening.consentValid(consent(emptyList()), "mibox",
            OperationKind.INSTALL_ASSISTED, true, 500))
    }
    @Test fun expirationOverThirtyDaysRefused() {
        val c = consent(expires = 31 * day)
        assertFalse(ProvisioningHardening.consentValid(c, "mibox",
            OperationKind.INSTALL_ASSISTED, true, 500))
        assertTrue(ProvisioningHardening.consentValid(
            consent(expires = 30 * day), "mibox",
            OperationKind.INSTALL_ASSISTED, true, 500))
    }
    @Test fun absentConsentAndWrongOperationRefused() {
        val req = ConsentRequest(listOf("install"), "MiBox", 1000)
        assertFalse(ConsentRequestPolicy.valid(req, true, 500))
        assertFalse(ProvisioningHardening.consentValid(consent(), "mibox",
            OperationKind.UPDATE_ASSISTED, true, 500))
        assertFalse(ConsentPolicy.scopeCoversOperation(listOf("install"), "REVOKE"))
    }
}
