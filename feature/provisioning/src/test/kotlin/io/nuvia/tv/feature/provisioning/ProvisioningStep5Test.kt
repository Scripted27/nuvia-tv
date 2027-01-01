package io.nuvia.tv.feature.provisioning

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** NUV-LUM-007 étape 5 : appel produit unique, refus typés avant
 *  toute action, préservation en refus par défaut. */
class ProvisioningStep5Test {
    private val day = 24L * 60 * 60 * 1000
    private fun req(scope: List<String> = listOf("install"),
                    expires: Long = 1000, revoked: Boolean = false) =
        ConsentRequest(scope, "MiBox", expires, deviceId = "mibox",
            operation = OperationKind.INSTALL_ASSISTED, grantedAtMs = 0, revoked = revoked)

    @Test fun outOfScopeRevokedAndOverThirtyDaysRefusedActionNeverCalled() {
        var called = 0
        val action = { called++; OperationOutcome.SUCCESS }
        val cases = listOf(
            req(scope = listOf("detect")),
            req(revoked = true),
            req(expires = 31 * day),
        )
        cases.forEach { r ->
            val record = ProvisioningFlow.executeOnce(
                r, true, 500, "mibox", OperationKind.INSTALL_ASSISTED,
                "io.nuvia.tv", action = action)
            assertEquals(OperationOutcome.REFUSED_BY_USER, record.outcome)
            assertTrue(record.detail.contains("Refus typé"), record.detail)
        }
        assertEquals(0, called)
    }
    @Test fun unknownPackageAndProtectedManufacturerPreservedActionNeverCalled() {
        var called = 0
        val action = { called++; OperationOutcome.SUCCESS }
        // Package inconnu non validé : refus par défaut.
        val unknown = ProvisioningFlow.executeOnce(
            req(), true, 500, "mibox", OperationKind.INSTALL_ASSISTED,
            "com.example.inconnu", action = action)
        assertEquals(OperationOutcome.REFUSED_BY_USER, unknown.outcome)
        // Constructeur protégé : préservé même si présenté comme validé.
        listOf("com.xiaomi.tv", "com.google.android.tv").forEach { target ->
            val record = ProvisioningFlow.executeOnce(
                req(), true, 500, "mibox", OperationKind.INSTALL_ASSISTED,
                target, validatedTargets = setOf(target), action = action)
            assertEquals(OperationOutcome.REFUSED_BY_USER, record.outcome, target)
        }
        assertEquals(0, called)
    }
    @Test fun validBoundConsentSingleCallThenImmediateRevocation() {
        var called = 0
        val journal = OperationJournal()
        val ok = ProvisioningFlow.executeOnce(
            req(), true, 500, "mibox", OperationKind.INSTALL_ASSISTED,
            "io.nuvia.tv", journal = journal,
            action = { called++; OperationOutcome.SUCCESS })
        assertEquals(OperationOutcome.SUCCESS, ok.outcome)
        assertEquals(1, called)
        val (revoked, revokeRecord) = ProvisioningFlow.revoke(req(), "MiBox", 600, journal)
        assertEquals(OperationOutcome.REVOKED, revokeRecord.outcome)
        val after = ProvisioningFlow.executeOnce(
            revoked, true, 700, "mibox", OperationKind.INSTALL_ASSISTED,
            "io.nuvia.tv", journal = journal,
            action = { called++; OperationOutcome.SUCCESS })
        assertEquals(OperationOutcome.REFUSED_BY_USER, after.outcome)
        assertEquals(1, called)
        assertEquals(3, journal.all().size)
    }
}
