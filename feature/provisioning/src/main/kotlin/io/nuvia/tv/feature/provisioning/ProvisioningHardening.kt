package io.nuvia.tv.feature.provisioning

import io.nuvia.tv.provisioning.ConsentPolicy

/** Consentement lié appareil, opération, périmètre, expiration, révocation. */
data class BoundConsent(val deviceId: String, val operation: OperationKind,
    val scope: List<String>, val expiresAtMs: Long,
    val grantedAtMs: Long = 0L, val revoked: Boolean = false)

/** Façade NUV-LUM-007 : validation déléguée à la politique canonique
 *  unique [ConsentPolicy], préservation en refus par défaut. */
object ProvisioningHardening {
    fun consentValid(c: BoundConsent, deviceId: String, op: OperationKind,
                     userAccepted: Boolean, nowMs: Long): Boolean =
        ConsentPolicy.boundConsentValid(
            consentDeviceId = c.deviceId, expectedDeviceId = deviceId,
            consentOperationName = c.operation.name,
            requestedOperationName = op.name,
            scope = c.scope, grantedAtMillis = c.grantedAtMs,
            expiresAtMillis = c.expiresAtMs, revoked = c.revoked,
            userAccepted = userAccepted, nowMillis = nowMs,
        )
    /** Révocation immédiate : le consentement révoqué ne valide plus rien. */
    fun revoke(c: BoundConsent): BoundConsent = c.copy(revoked = true, scope = emptyList())
    /** Référence stricte : refus par défaut, package inconnu refusé. */
    fun mayTouchStrict(packageName: String): Boolean =
        PreservationPolicy.mayTouch(packageName)
    fun validTarget(packageName: String): Boolean =
        packageName.matches(Regex("[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+"))
}
