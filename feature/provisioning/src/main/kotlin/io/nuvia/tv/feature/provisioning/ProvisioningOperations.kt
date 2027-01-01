package io.nuvia.tv.feature.provisioning

import io.nuvia.tv.provisioning.ConsentPolicy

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
