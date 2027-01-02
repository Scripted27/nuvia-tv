package io.nuvia.tv.feature.diagnostics

import io.nuvia.tv.diagnostics.ConfirmedPreview
import io.nuvia.tv.diagnostics.DiagnosticRedactor
import io.nuvia.tv.diagnostics.ExportDecision
import io.nuvia.tv.diagnostics.ExportMethod
import io.nuvia.tv.diagnostics.ExportPolicy
import io.nuvia.tv.diagnostics.ExportPreview
import io.nuvia.tv.diagnostics.LogcatPolicy

/** NUV-LUM-005: operational collection contracts. Pure Kotlin, no Android,
 *  no automatic sending. Platform layer supplies raw values; everything
 *  here is bounded, masked and previewed before any export. */

data class RawDeviceInfo(
    val manufacturer: String?, val model: String?, val androidRelease: String?,
    val apiLevel: Int?, val buildFingerprint: String?,
    val totalRamMb: Long?, val availableRamMb: Long?,
    val totalStorageMb: Long?, val availableStorageMb: Long?,
    val displayWidthPx: Int?, val displayHeightPx: Int?, val densityDpi: Int?,
    val refreshRateHz: Float?, val gpuRenderer: String?,
    val networkType: String?, val ipAddress: String?, val macAddress: String?,
    val uptimeMs: Long?, val batteryPercent: Int?
)

object DiagnosticCollector {
    fun snapshot(raw: RawDeviceInfo): Map<String, String> {
        val m = linkedMapOf<String, String>()
        fun put(k: String, v: Any?) { if (v != null) m[k] = v.toString() }
        put("manufacturer", raw.manufacturer); put("model", raw.model)
        put("android", raw.androidRelease); put("api", raw.apiLevel)
        // Fingerprint can identify a build; keep only its prefix shape.
        raw.buildFingerprint?.let { m["fingerprint"] = it.take(24) + "…" }
        put("ramTotalMb", raw.totalRamMb); put("ramAvailableMb", raw.availableRamMb)
        put("storageTotalMb", raw.totalStorageMb); put("storageAvailableMb", raw.availableStorageMb)
        if (raw.displayWidthPx != null && raw.displayHeightPx != null)
            m["display"] = "${raw.displayWidthPx}x${raw.displayHeightPx}"
        put("densityDpi", raw.densityDpi); put("refreshHz", raw.refreshRateHz)
        put("gpu", raw.gpuRenderer); put("network", raw.networkType)
        // IP and MAC never leave the device in clear form.
        raw.ipAddress?.let { m["ip"] = maskIp(it) }
        raw.macAddress?.let { m["mac"] = maskMac(it) }
        put("uptimeMs", raw.uptimeMs); put("battery", raw.batteryPercent)
        return m
    }
    fun maskIp(ip: String): String =
        ip.split(".").let { if (it.size == 4) "${it[0]}.${it[1]}.x.x" else "masqué" }
    fun maskMac(mac: String): String =
        mac.split(":").let { if (it.size == 6) "${it[0]}:${it[1]}:xx:xx:xx:xx" else "masqué" }
}

data class PerfSample(val label: String, val durationMs: Long, val atMs: Long)

class PerfRecorder(private val capacity: Int = 200) {
    init { require(capacity > 0) { "capacité invalide" } }
    private val samples = ArrayDeque<PerfSample>()
    var dropped: Long = 0; private set
    fun record(label: String, durationMs: Long, atMs: Long) {
        if (samples.size >= capacity) { samples.removeFirst(); dropped++ }
        samples.addLast(PerfSample(label, durationMs, atMs))
    }
    fun summary(): Map<String, Long> {
        if (samples.isEmpty()) return emptyMap()
        val d = samples.map { it.durationMs }.sorted()
        return mapOf("count" to d.size.toLong(), "p50" to d[d.size / 2],
            "p95" to d[(d.size * 95 / 100).coerceAtMost(d.size - 1)], "max" to d.last())
    }
    fun all(): List<PerfSample> = samples.toList()
}

enum class LogcatAccess { OWN_PROCESS, FULL_WITH_PERMISSION, UNAVAILABLE }

/** Erreurs typées de collecte, exploitables par l'interface sans
 *  divulguer d'information sensible ni contenu brut. */
enum class LogcatCollectionError {
    PERMISSION_CHECK_FAILED,
    PERMISSION_REVOKED_DURING_COLLECTION,
    COLLECTION_FAILED,
}

data class LogcatPlan(
    val access: LogcatAccess, val maxLines: Int, val note: String,
    val error: LogcatCollectionError? = null,
)

data class LogcatCollection(
    val lines: List<String>, val access: LogcatAccess,
    val error: LogcatCollectionError? = null,
)

/** Plan d'accès logcat branché sur la politique canonique unique
 *  [LogcatPolicy] : complet uniquement si READ_LOGS est effectivement
 *  accordé, le statut système ne donne aucun droit supplémentaire. */
object LogcatPlanner {
    /**
     * Contrat de raccordement réel : [verifyReadLogs] est la
     * vérification Android effective du droit READ_LOGS, appelée à
     * chaque collecte, jamais un état mis en cache. Permission
     * retirée entre deux collectes : la collecte suivante retombe
     * immédiatement en OWN_PROCESS, statut système sans effet.
     */
    fun planForCollect(verifyReadLogs: () -> Boolean, isSystemApp: Boolean): LogcatPlan =
        try {
            plan(hasReadLogs = verifyReadLogs(), isSystemApp = isSystemApp)
        } catch (e: Exception) {
            // Erreur système pendant la vérification : repli sécurisé
            // OWN_PROCESS, erreur typée, aucun détail sensible exposé.
            LogcatPlan(LogcatAccess.OWN_PROCESS, 1000,
                "Vérification READ_LOGS impossible, repli journaux propres à Nuvia.",
                LogcatCollectionError.PERMISSION_CHECK_FAILED)
        }

    /**
     * Collecte réelle coordonnée : vérification effective avant,
     * collecte complète seulement si accordée, revérification après.
     * Révocation ou erreur pendant l'opération : lignes complètes
     * écartées, repli OWN_PROCESS, erreur typée. Toutes les lignes
     * rendues sont filtrées et bornées, jamais journalisées brutes.
     */
    fun collectLogcat(
        verifyReadLogs: () -> Boolean, isSystemApp: Boolean,
        collectFull: () -> List<String>, collectOwn: () -> List<String>,
    ): LogcatCollection {
        fun own(error: LogcatCollectionError?): LogcatCollection {
            val lines = try { collectOwn() } catch (e: Exception) {
                return LogcatCollection(emptyList(), LogcatAccess.UNAVAILABLE,
                    LogcatCollectionError.COLLECTION_FAILED)
            }
            val (kept, _) = LogcatPolicy(maxLines = 1000).truncate(
                lines.map(DiagnosticRedactor::redactText))
            return LogcatCollection(kept, LogcatAccess.OWN_PROCESS, error)
        }
        val plan = planForCollect(verifyReadLogs, isSystemApp)
        if (plan.access != LogcatAccess.FULL_WITH_PERMISSION) return own(plan.error)
        val full = try {
            collectFull()
        } catch (e: Exception) {
            return own(LogcatCollectionError.COLLECTION_FAILED)
        }
        val stillGranted = try { verifyReadLogs() } catch (e: Exception) {
            return own(LogcatCollectionError.PERMISSION_CHECK_FAILED)
        }
        if (!stillGranted) {
            return own(LogcatCollectionError.PERMISSION_REVOKED_DURING_COLLECTION)
        }
        val (kept, _) = LogcatPolicy(
            maxLines = plan.maxLines, extendedAccessVerified = true,
        ).truncate(full.map(DiagnosticRedactor::redactText))
        return LogcatCollection(kept, LogcatAccess.FULL_WITH_PERMISSION)
    }

    /** Interne au module : aucun appelant produit ne peut fournir un
     *  booléen mis en cache, DataStore, historique ou manifeste. */
    internal fun plan(hasReadLogs: Boolean, isSystemApp: Boolean): LogcatPlan {
        val policy = LogcatPolicy(
            maxLines = if (hasReadLogs) 2000 else 1000,
            extendedAccessVerified = hasReadLogs,
        )
        return if (policy.fullAccessGranted(hasReadLogs)) {
            LogcatPlan(LogcatAccess.FULL_WITH_PERMISSION, policy.maxLines,
                "Logcat complet seulement si READ_LOGS est réellement accordé.")
        } else {
            LogcatPlan(LogcatAccess.OWN_PROCESS, policy.maxLines,
                "Sans READ_LOGS, Android limite logcat au processus de Nuvia, statut système sans effet.")
        }
    }
}

object DiagnosticExporter {
    fun preview(snapshot: Map<String, String>, events: List<String>,
                perf: Map<String, Long>): ExportPreview {
        val lines = mutableListOf<String>()
        lines += "== Appareil =="; snapshot.forEach { (k, v) -> lines += "$k: $v" }
        lines += "== Performances =="; perf.forEach { (k, v) -> lines += "$k: $v" }
        lines += "== Événements Nuvia (${events.size}) =="; lines += events
        val excluded = listOf("adresses IP et MAC en clair", "identifiants de compte",
            "jetons et mots de passe", "chemins personnels", "liste des applications")
        // Pipeline unique : collecte, masquage et filtrage de chaque ligne,
        // taille en octets UTF-8 réels, aucun contournement.
        val filtered = lines.map(DiagnosticRedactor::redactText)
        return ExportPreview(filtered, excluded, DiagnosticRedactor.utf8Bytes(filtered))
    }
    // Aucun exporteur permissif direct : canExport/exportLines à
    // booléen de confirmation sont retirés. Seul DiagnosticExportFlow
    // exporte, depuis l'instantané immuable confirmé.
}


/** Résultat typé de l'appel produit unique d'export diagnostics. */
sealed interface DiagnosticExportResult {
    data class Exported(val lines: List<String>, val fileName: String) : DiagnosticExportResult
    data class Refused(val decision: ExportDecision.Rejected) : DiagnosticExportResult
}

/**
 * Appel produit unique collecte, aperçu, confirmation, export :
 * aucun chemin ne contourne le filtrage, l'empreinte confirmée ni
 * l'identité stricte entre aperçu autorisé et lignes exportées.
 * Aperçu modifié après consentement : refus, nouvelle validation.
 */
object DiagnosticExportFlow {
    fun preview(snapshot: Map<String, String>, events: List<String>,
                perf: Map<String, Long>): ExportPreview =
        DiagnosticExporter.preview(snapshot, events, perf)

    fun confirm(preview: ExportPreview): ConfirmedPreview = preview.confirm()

    fun export(preview: ExportPreview, confirmed: ConfirmedPreview?,
               userGesture: Boolean, requestedFileName: String,
               method: ExportMethod = ExportMethod.SAF_CREATE_DOCUMENT): DiagnosticExportResult =
        when (val decision = ExportPolicy.evaluateConfirmed(
            preview = preview, confirmed = confirmed,
            exportLines = preview.lines, method = method,
            userInitiated = userGesture, requestedFileName = requestedFileName,
        )) {
            is ExportDecision.Allowed -> DiagnosticExportResult.Exported(
                java.util.Collections.unmodifiableList(
                    ArrayList(confirmed!!.snapshotLines)), decision.fileName)
            is ExportDecision.Rejected -> DiagnosticExportResult.Refused(decision)
        }

    /**
     * Chemin produit de référence pour l'interface : exporte
     * l'instantané immuable confirmé, sans nouvelle collecte.
     * Geste utilisateur toujours exigé, empreinte revérifiée.
     */
    fun exportSnapshot(confirmed: ConfirmedPreview?,
                       userGesture: Boolean, requestedFileName: String,
                       method: ExportMethod = ExportMethod.SAF_CREATE_DOCUMENT,
    ): DiagnosticExportResult {
        // Copie d'abord, empreinte revérifiée sur la copie même qui
        // sera exportée : aucune référence mutable ne peut modifier
        // les octets entre confirmation et export.
        val exported = confirmed?.let {
            java.util.Collections.unmodifiableList(ArrayList(it.snapshotLines))
        }
        val decision = ExportPolicy.evaluateSnapshot(
            confirmed = confirmed, method = method,
            userInitiated = userGesture, requestedFileName = requestedFileName,
        )
        return when {
            decision is ExportDecision.Rejected ->
                DiagnosticExportResult.Refused(decision)
            exported == null || confirmed == null ||
                ExportPreview(lines = exported).fingerprint() != confirmed.fingerprint ->
                DiagnosticExportResult.Refused(ExportDecision.Rejected(
                    io.nuvia.tv.diagnostics.ExportRejection.PREVIEW_CHANGED_AFTER_CONSENT))
            else -> DiagnosticExportResult.Exported(
                exported, (decision as ExportDecision.Allowed).fileName)
        }
    }
}
