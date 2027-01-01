package io.nuvia.tv.feature.provisioning

import io.nuvia.tv.provisioning.ConsentLoadResult
import io.nuvia.tv.provisioning.ConsentPolicy
import io.nuvia.tv.provisioning.ConsentState
import io.nuvia.tv.provisioning.ConsentStore
import io.nuvia.tv.provisioning.ProvisioningConsent
import io.nuvia.tv.provisioning.ProvisioningMode
import io.nuvia.tv.provisioning.StoredConsent
import io.nuvia.tv.provisioning.evaluateStored
import io.nuvia.tv.provisioning.BoundOperationDecision
import io.nuvia.tv.provisioning.BoundOperationRejection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** NUV-LUM-007, arbitrage ChatGPT du 2027-01-01 à 23 h 02 CET :
 *  stockage du consentement, refus absent corrompu illisible,
 *  révocation en cours sans annulation rétroactive. */
class ProvisioningArbitrationTest {
    private val day = 24L * 60 * 60 * 1000
    private fun stored(expires: Long = 1000, revoked: Boolean = false) = StoredConsent(
        deviceId = "mibox", operationName = "INSTALL_ASSISTED",
        scope = listOf("install"), grantedAtMillis = 0,
        expiresAtMillis = expires, revoked = revoked, userAccepted = true)
    private fun storeOf(result: ConsentLoadResult) = object : ConsentStore {
        override fun load(): ConsentLoadResult = result
        override fun save(consent: StoredConsent) {}
        override fun clear() {}
    }
    private fun req() = ConsentRequest(
        listOf("install"), "MiBox", 1000, deviceId = "mibox",
        operation = OperationKind.INSTALL_ASSISTED, grantedAtMs = 0)

    @Test fun absentCorruptUnreadableRefusedActionNeverCalled() {
        var called = 0
        val cases = listOf(
            ConsentLoadResult.Absent to BoundOperationRejection.CONSENT_ABSENT,
            ConsentLoadResult.Corrupt to BoundOperationRejection.CONSENT_CORRUPT,
            ConsentLoadResult.Unreadable to BoundOperationRejection.CONSENT_UNREADABLE,
        )
        cases.forEach { (load, reason) ->
            val decision = ConsentPolicy.evaluateStored(
                load, "mibox", "INSTALL_ASSISTED", 500)
            assertTrue(decision is BoundOperationDecision.Rejected)
            assertEquals(reason, (decision as BoundOperationDecision.Rejected).reason)
            val record = ProvisioningFlow.executeStoredOnce(
                storeOf(load), 500, "mibox", OperationKind.INSTALL_ASSISTED,
                "io.nuvia.tv", "MiBox",
                action = { called++; OperationOutcome.SUCCESS })
            assertEquals(OperationOutcome.REFUSED_BY_USER, record.outcome)
            assertTrue(record.detail.contains(reason.name), record.detail)
        }
        val throwing = object : ConsentStore {
            override fun load(): ConsentLoadResult = throw RuntimeException("io")
            override fun save(consent: StoredConsent) {}
            override fun clear() {}
        }
        val record = ProvisioningFlow.executeStoredOnce(
            throwing, 500, "mibox", OperationKind.INSTALL_ASSISTED,
            "io.nuvia.tv", "MiBox",
            action = { called++; OperationOutcome.SUCCESS })
        assertEquals(OperationOutcome.REFUSED_BY_USER, record.outcome)
        assertEquals(0, called)
    }
    @Test fun storedValidExecutesStoredExpiredRevokedOverThirtyRefused() {
        var called = 0
        val ok = ProvisioningFlow.executeStoredOnce(
            storeOf(ConsentLoadResult.Loaded(stored())), 500, "mibox",
            OperationKind.INSTALL_ASSISTED, "io.nuvia.tv", "MiBox",
            action = { called++; OperationOutcome.SUCCESS })
        assertEquals(OperationOutcome.SUCCESS, ok.outcome)
        listOf(stored(expires = 400), stored(revoked = true),
            stored(expires = 31 * day)).forEach { consent ->
            val record = ProvisioningFlow.executeStoredOnce(
                storeOf(ConsentLoadResult.Loaded(consent)), 500, "mibox",
                OperationKind.INSTALL_ASSISTED, "io.nuvia.tv", "MiBox",
                action = { called++; OperationOutcome.SUCCESS })
            assertEquals(OperationOutcome.REFUSED_BY_USER, record.outcome)
        }
        assertEquals(1, called)
    }
    @Test fun consentWithoutExpiryOrOverThirtyDaysNeverActive() {
        val noExpiry = ProvisioningConsent(
            state = ConsentState.CONSENTED, consentedPermissions = setOf("install"),
            grantedAtMillis = 0, expiresAtMillis = null)
        assertFalse(noExpiry.isActiveAt(500))
        assertEquals(ProvisioningMode.CLASSIC, noExpiry.effectiveModeAt(500))
        val tooLong = noExpiry.copy(expiresAtMillis = 31 * day)
        assertFalse(tooLong.isActiveAt(500))
        val bounded = noExpiry.copy(expiresAtMillis = 30 * day)
        assertTrue(bounded.isActiveAt(500))
    }
    @Test fun revocationDuringRevocableOperationInterruptsIt() {
        val signal = ConsentRevocationSignal()
        val record = ProvisioningFlow.executeRevocable(
            req(), true, 500, "mibox", OperationKind.INSTALL_ASSISTED,
            "io.nuvia.tv", signal,
            action = { shouldContinue ->
                signal.revoke()
                if (shouldContinue()) OperationOutcome.SUCCESS
                else OperationOutcome.INTERRUPTED
            })
        assertEquals(OperationOutcome.REVOKED, record.outcome)
        var called = 0
        val after = ProvisioningFlow.executeRevocable(
            req(), true, 600, "mibox", OperationKind.INSTALL_ASSISTED,
            "io.nuvia.tv", signal,
            action = { called++; OperationOutcome.SUCCESS })
        assertEquals(OperationOutcome.REVOKED, after.outcome)
        assertEquals(0, called)
    }
    @Test fun revocationAfterCompletionNotRetroactive() {
        val signal = ConsentRevocationSignal()
        val record = ProvisioningFlow.executeRevocable(
            req(), true, 500, "mibox", OperationKind.INSTALL_ASSISTED,
            "io.nuvia.tv", signal,
            action = { signal.revoke(); OperationOutcome.SUCCESS })
        assertEquals(OperationOutcome.SUCCESS, record.outcome)
        assertTrue(record.detail.contains("non annulée rétroactivement"), record.detail)
    }
}
