package io.nuvia.tv.feature.provisioning

/** Corrections audit architecte 2027-01-01 : validation explicite des
 *  opérations et cibles, consentement lié appareil, opération, périmètre,
 *  expiration, packages protégés par défaut refusés. */
data class BoundConsent(val deviceId: String, val operation: OperationKind,
    val scope: List<String>, val expiresAtMs: Long)

object ProvisioningHardening {
    fun consentValid(c: BoundConsent, deviceId: String, op: OperationKind,
                     userAccepted: Boolean, nowMs: Long): Boolean =
        userAccepted && c.deviceId == deviceId && c.operation == op &&
        c.scope.isNotEmpty() && nowMs < c.expiresAtMs
    /** Default deny: only Nuvia itself may be touched without explicit proof. */
    fun mayTouchStrict(packageName: String): Boolean = packageName == "io.nuvia.tv"
    fun validTarget(packageName: String): Boolean =
        packageName.matches(Regex("[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+"))
}
