package io.nuvia.tv.feature.provisioning

import io.nuvia.tv.provisioning.BoundOperationDecision
import io.nuvia.tv.provisioning.ConsentPolicy
import io.nuvia.tv.provisioning.evaluateBound

/** NUV-LUM-006: operational provisioning contracts. No concurrent mechanism
 *  to Noisette NUV-NOI-007: detection, capability and permission checks are
 *  consumed from the platform layer; this file only models consent,
 *  operations, refusals, interruptions, revocations and the report.
 *  Nuvia works fully without ADB. */

enum class OperationKind { DETECT, VERIFY_PERMISSIONS, INSTALL_ASSISTED, UPDATE_ASSISTED, REVOKE }
enum class OperationOutcome { SUCCESS, REFUSED_BY_USER, INTERRUPTED, PERMISSION_MISSING, FAILED, REVOKED }

data class OperationRecord(val kind: OperationKind, val target: String,
    val outcome: OperationOutcome, val detail: String, val atMs: Long)

class OperationJournal(private val capacity: Int = 500) {
    private val records = ArrayDeque<OperationRecord>()
    fun add(r: OperationRecord) {
        if (records.size >= capacity) records.removeFirst()
        records.addLast(r)
    }
    fun report(): List<String> = records.map {
        "${it.atMs} ${it.kind} ${it.target} -> ${it.outcome} (${it.detail})"
    }
    fun all(): List<OperationRecord> = records.toList()
}

data class ConsentRequest(
    val scope: List<String>, val deviceLabel: String,
    val expiresAtMs: Long,
    val deviceId: String = "", val operation: OperationKind? = null,
    val grantedAtMs: Long = 0L, val revoked: Boolean = false,
)

/** Demande de consentement branchée sur la politique canonique unique
 *  [ConsentPolicy] : aucune validation concurrente plus permissive. */
object ConsentRequestPolicy {
    fun valid(req: ConsentRequest, userAccepted: Boolean, nowMs: Long,
              deviceId: String = req.deviceId,
              operation: OperationKind? = req.operation): Boolean {
        val op = operation ?: return false
        return ConsentPolicy.boundConsentValid(
            consentDeviceId = req.deviceId, expectedDeviceId = deviceId,
            consentOperationName = req.operation?.name ?: "",
            requestedOperationName = op.name,
            scope = req.scope, grantedAtMillis = req.grantedAtMs,
            expiresAtMillis = req.expiresAtMs, revoked = req.revoked,
            userAccepted = userAccepted, nowMillis = nowMs,
        )
    }
    fun refusalRecord(deviceLabel: String, atMs: Long) = OperationRecord(
        OperationKind.VERIFY_PERMISSIONS, deviceLabel,
        OperationOutcome.REFUSED_BY_USER, "Refus respecté, mode classique conservé", atMs)
}

data class PermissionCheck(val name: String, val granted: Boolean,
                           val justification: String, val classicFallback: String)

object PermissionVerifier {
    /** A permission counts only when really verified on the device. */
    fun usable(checks: List<PermissionCheck>): List<PermissionCheck> =
        checks.filter { it.granted && it.justification.isNotBlank() }
    fun missing(checks: List<PermissionCheck>): List<PermissionCheck> =
        checks.filter { !it.granted }
}

object PreservationPolicy {
    /** Manufacturer settings and components are never touched by provisioning. */
    val protectedPrefixes = listOf("com.android.", "com.google.", "com.xiaomi.",
        "com.td.", "com.hikeen.", "com.gathin.")
    /** Refus par défaut : seuls io.nuvia.tv et les cibles explicitement
     *  validées, hors préfixes constructeur protégés, peuvent être touchés.
     *  Tout package inconnu est refusé. */
    fun mayTouch(packageName: String,
                 validatedTargets: Set<String> = emptySet()): Boolean =
        packageName == "io.nuvia.tv" ||
            (packageName in validatedTargets &&
                protectedPrefixes.none { packageName.startsWith(it) } &&
                ProvisioningHardening.validTarget(packageName))
}


/**
 * Appel produit unique de provisionnement : demande, validation
 * liée, préservation en refus par défaut, puis action seulement si
 * tout est autorisé. Consentement hors périmètre, révoqué ou
 * supérieur à 30 jours, package inconnu ou constructeur protégé :
 * refus typé journalisé, l'action n'est jamais appelée.
 */
object ProvisioningFlow {
    fun executeOnce(
        req: ConsentRequest, userAccepted: Boolean, nowMs: Long,
        deviceId: String, operation: OperationKind, targetPackage: String,
        validatedTargets: Set<String> = emptySet(),
        journal: OperationJournal? = null,
        action: () -> OperationOutcome,
    ): OperationRecord {
        val decision = ConsentPolicy.evaluateBound(
            consentDeviceId = req.deviceId, expectedDeviceId = deviceId,
            consentOperationName = req.operation?.name ?: "",
            requestedOperationName = operation.name,
            scope = req.scope, grantedAtMillis = req.grantedAtMs,
            expiresAtMillis = req.expiresAtMs, revoked = req.revoked,
            userAccepted = userAccepted, nowMillis = nowMs,
        )
        val record = when {
            decision is BoundOperationDecision.Rejected -> OperationRecord(
                operation, targetPackage, OperationOutcome.REFUSED_BY_USER,
                "Refus typé ${decision.reason}, mode classique conservé", nowMs)
            !PreservationPolicy.mayTouch(targetPackage, validatedTargets) ->
                OperationRecord(
                    operation, targetPackage, OperationOutcome.REFUSED_BY_USER,
                    "Cible refusée par défaut ou constructeur protégé préservé", nowMs)
            else -> OperationRecord(
                operation, targetPackage, action(),
                "Consentement lié et cible validés dans un seul appel", nowMs)
        }
        journal?.add(record)
        return record
    }

    /** Révocation immédiate journalisée : plus aucune opération ensuite. */
    fun revoke(req: ConsentRequest, deviceLabel: String, atMs: Long,
               journal: OperationJournal? = null): Pair<ConsentRequest, OperationRecord> {
        val revoked = req.copy(revoked = true, scope = emptyList())
        val record = OperationRecord(
            OperationKind.REVOKE, deviceLabel, OperationOutcome.REVOKED,
            "Révocation immédiate, retour au mode classique", atMs)
        journal?.add(record)
        return revoked to record
    }
}
