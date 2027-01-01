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

data class LogcatPlan(val access: LogcatAccess, val maxLines: Int, val note: String)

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
        plan(hasReadLogs = verifyReadLogs(), isSystemApp = isSystemApp)

    fun plan(hasReadLogs: Boolean, isSystemApp: Boolean): LogcatPlan {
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
    /** Export is refused without an explicit user gesture and confirmed preview. */
    fun canExport(userGesture: Boolean, previewConfirmed: Boolean): Boolean =
        userGesture && previewConfirmed
    /** Export strictement identique à l'aperçu validé, sinon refus. */
    fun exportLines(preview: ExportPreview, userGesture: Boolean,
                    previewConfirmed: Boolean): List<String>? =
        if (canExport(userGesture, previewConfirmed) && preview.matchesExport(preview.lines))
            preview.lines else null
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
            is ExportDecision.Allowed ->
                DiagnosticExportResult.Exported(preview.lines, decision.fileName)
            is ExportDecision.Rejected -> DiagnosticExportResult.Refused(decision)
        }
}
