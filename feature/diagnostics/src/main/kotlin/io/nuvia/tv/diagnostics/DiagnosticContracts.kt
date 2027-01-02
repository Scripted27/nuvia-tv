package io.nuvia.tv.diagnostics

/**
 * Contrats purs des diagnostics Nuvia TV (NUV-LUM-003).
 * Kotlin pur, aucune dépendance Android : la couche plateforme
 * (collecte réelle, SAF, FileProvider, Logcat) consomme ces contrats,
 * jamais l'inverse. Voir docs/adr/adaptive-devices.md et
 * docs/integration/adaptive-integration.md sur la branche
 * architecture/adaptive-device-capabilities.
 *
 * Invariants de confidentialité, non négociables :
 * - aucun envoi automatique, jamais ; l'export est un geste explicite
 *   de l'utilisateur après aperçu du contenu exact ;
 * - aucun identifiant d'appareil, de compte ou de réseau dans un bundle :
 *   pas de numéro de série, pas d'Android ID, pas d'adresse MAC ou IP,
 *   pas de SSID, pas d'e-mail, pas de jeton, pas de chemin personnel ;
 * - les informations matérielles sont grossières (tranches), suffisantes
 *   pour diagnostiquer, insuffisantes pour identifier ;
 * - les journaux système (Logcat) ne sont collectés que si une
 *   autorisation réelle est vérifiée sur l'appareil, jamais supposée.
 */

enum class DiagnosticLevel { DEBUG, INFO, WARN, ERROR }

enum class DiagnosticCategory {
    STARTUP, CATALOG, LAUNCH, FOCUS, UPDATE, LIVE, SETTINGS, CRASH, OTHER
}

/** Événement structuré local, avant anonymisation. Ne quitte jamais l'appareil tel quel. */
data class DiagnosticEvent(
    val timestampMillis: Long,
    val level: DiagnosticLevel,
    val category: DiagnosticCategory,
    /** Code stable et court, ex. "catalog.empty", jamais un message libre d'utilisateur. */
    val code: String,
    val message: String,
    val attributes: Map<String, String> = emptyMap(),
) {
    init {
        require(code.isNotBlank() && code.length <= 64) { "code diagnostique invalide" }
        require(timestampMillis >= 0) { "horodatage invalide" }
    }
}

/** Erreur Nuvia collectée localement, sans pile d'appels brute non anonymisée. */
data class DiagnosticError(
    val timestampMillis: Long,
    val category: DiagnosticCategory,
    val code: String,
    val exceptionClass: String?,
    val message: String?,
)

/** Tranche grossière, pour ne jamais exporter une valeur matérielle exacte identifiante. */
enum class SizeBucket { UNKNOWN, SMALL, MEDIUM, LARGE, XLARGE }

enum class FormFactor { UNKNOWN, BOX_OR_STICK, TELEVISION, PROJECTOR, OPERATOR_STB }

/**
 * Informations matérielles et capacités utiles au diagnostic, anonymisées
 * par construction : aucun champ ne peut contenir un identifiant.
 * Les capacités reprennent le vocabulaire de DeviceCapabilities
 * (UNKNOWN n'est pas UNSUPPORTED) sans dépendre de core:model ici ;
 * le raccordement exact est à coordonner avec l'architecte.
 */
data class DeviceDiagnosticSnapshot(
    val appVersionCode: Long,
    val appVersionName: String,
    val androidSdk: Int,
    val formFactor: FormFactor,
    val ramBucket: SizeBucket,
    val storageBucket: SizeBucket,
    /** Résolution d'affichage en tranche, ex. "1080p", jamais un EDID. */
    val displayBucket: String,
    /** Noms de capacités et statuts, ex. "live.hdmi=AVAILABLE". */
    val capabilities: Set<String> = emptySet(),
) {
    init {
        require(appVersionCode >= 0) { "versionCode invalide" }
        require(androidSdk in 1..100) { "SDK invalide" }
    }
}

/**
 * Anonymisation déterministe appliquée à tout texte et tout attribut
 * avant aperçu et export. Défense en profondeur : même si un appelant
 * glisse une donnée sensible dans un message, elle est masquée ici.
 */
object DiagnosticRedactor {
    const val MASK = "[masqué]"

    private val SENSITIVE_KEYS = setOf(
        "password", "passwd", "token", "secret", "api_key", "apikey",
        "authorization", "cookie", "serial", "android_id", "androidid",
        "mac", "imei", "imsi", "ssid", "email", "account", "user",
        "username", "user_name", "phone", "address", "ip", "hostname",
        "access_token", "refresh_token", "id_token", "auth_token", "oauth_token",
        "client_secret", "session_id", "session_token", "session_cookie",
        "x_api_key", "private_key", "secret_key", "set_cookie",
        "device_id", "device_serial", "wifi_ssid", "auth_password",
    )
    private val keySeparator = Regex("""[\s_.-]""")
    private fun normalizedKey(key: String) = key.lowercase().replace(keySeparator, "")
    private val normalizedSensitiveKeys = SENSITIVE_KEYS.map(::normalizedKey).toSet()

    private val EMAIL = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
    private val IPV4 = Regex("""\b(?:\d{1,3}\.){3}\d{1,3}\b""")
    private val COMPRESSED_IPV6 = Regex("""(?i)(?<![0-9a-f:])(?:[0-9a-f]{1,4}:)*[0-9a-f]{0,4}::(?:[0-9a-f]{1,4}:)*[0-9a-f]{0,4}(?:%[\w.-]+)?""")
    private val SENSITIVE_FIELD = Regex(
        """(?i)\b(""" + SENSITIVE_KEYS.sortedByDescending { it.length }.joinToString("|") { key ->
            key.split("_").joinToString("[-_. ]*") { Regex.escape(it) }
        } + """)\b["']?\s*[:=][^\r\n]*"""
    )
    private val IPV6 = Regex("""\b(?:[0-9A-Fa-f]{1,4}:){2,7}[0-9A-Fa-f]{1,4}\b""")
    private val MAC = Regex("""\b(?:[0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}\b""")
    private val LONG_HEX = Regex("""\b[0-9a-fA-F]{32,}\b""")
    private val BEARER = Regex("""(?i)\b(bearer|token|password|secret)\s*[:=]?\s*\S+""")
    private val PERSONAL_PATH = Regex("""(?i)(/storage/emulated/\d+|/sdcard|/home/[^/\s]+|/data/user/\d+)[^\s]*""")
    private val URL_QUERY = Regex("""(https?://[^\s?]+)\?[^\s]*""")

    private val KNOWN_TOKEN = Regex("""\b(?:gh[pousr]_[A-Za-z0-9_]{20,}|github_pat_[A-Za-z0-9_]{20,}|eyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+)\b""")

    private val keyBoundary = Regex(
        """(?i)-----(BEGIN|END) [A-Z0-9 ]*PRIVATE KEY(?: BLOCK)?-----"""
    )

    /** Keep block state across log records, even with timestamps or a missing footer. */
    fun redactLines(lines: List<String>): List<String> {
        var depth = 0
        return lines.map { line ->
            var hidden = depth > 0
            for (marker in keyBoundary.findAll(line)) {
                if (marker.groupValues[1].equals("BEGIN", ignoreCase = true)) depth++
                else if (depth > 0) depth--
                hidden = true
            }
            if (hidden) MASK else redactText(line)
        }
    }

    internal fun redactEvents(events: List<DiagnosticEvent>): List<DiagnosticEvent> {
        val messages = redactLines(events.map { it.message })
        return events.mapIndexed { index, event ->
            event.copy(message = messages[index], attributes = redactAttributes(event.attributes))
        }
    }

    internal fun redactErrors(errors: List<DiagnosticError>): List<DiagnosticError> {
        val messages = redactLines(errors.map { it.message.orEmpty() })
        return errors.mapIndexed { index, error ->
            error.copy(message = error.message?.let { messages[index] })
        }
    }

    fun redactText(text: String): String {
        if (keyBoundary.containsMatchIn(text)) return MASK
        var out = text
        out = KNOWN_TOKEN.replace(out, MASK)
        out = SENSITIVE_FIELD.replace(out) { it.groupValues[1] + "=" + MASK }
        out = BEARER.replace(out) { "${it.groupValues[1]} $MASK" }
        out = EMAIL.replace(out, MASK)
        out = IPV4.replace(out, MASK)
        out = COMPRESSED_IPV6.replace(out, MASK)
        out = MAC.replace(out, MASK)
        out = IPV6.replace(out, MASK)
        out = PERSONAL_PATH.replace(out, MASK)
        out = URL_QUERY.replace(out) { it.groupValues[1] }
        out = LONG_HEX.replace(out, MASK)
        return out
    }

    fun utf8Bytes(lines: List<String>): Int =
        lines.sumOf { it.toByteArray(Charsets.UTF_8).size + 1 }

    fun redactAttributes(attributes: Map<String, String>): Map<String, String> =
        attributes.mapValues { (key, value) ->
            if (normalizedKey(key) in normalizedSensitiveKeys) MASK else redactText(value)
        }

    fun redact(event: DiagnosticEvent): DiagnosticEvent = event.copy(
        message = redactText(event.message),
        attributes = redactAttributes(event.attributes),
    )

    fun redact(error: DiagnosticError): DiagnosticError = error.copy(
        message = error.message?.let(::redactText),
    )
}

/**
 * Tampon circulaire borné de journalisation locale. Au-delà de la
 * capacité, les événements les plus anciens sont écartés et comptés :
 * la perte est explicite, jamais silencieuse. Aucune écriture disque
 * n'est imposée par ce contrat ; la persistance est côté plateforme.
 */
class StructuredLogBuffer(private val capacity: Int, private val retention: RetentionPolicy? = null, private val clock: () -> Long = System::currentTimeMillis) {
    init { require(capacity > 0) { "capacité invalide" } }

    private val events = ArrayDeque<DiagnosticEvent>()
    @Volatile var droppedCount: Long = 0
        private set

    @Synchronized fun add(event: DiagnosticEvent) {
        retention?.let { purgeExpired(it, clock()) }
        if (retention?.isExpired(event, clock()) == true) return
        if (events.size >= minOf(capacity, retention?.maxEvents ?: capacity)) {
            events.removeFirst()
            droppedCount++
        }
        events.addLast(event.copy(attributes = event.attributes.toMap()))
    }

    @Synchronized fun snapshot(): List<DiagnosticEvent> {
        retention?.let { purgeExpired(it, clock()) }
        return events.map { it.copy(attributes = it.attributes.toMap()) }
    }
    @Synchronized fun clear() { events.clear() }
    @Synchronized fun purgeExpired(policy: RetentionPolicy, nowMillis: Long) {
        val retained = events.filterNot { policy.isExpired(it, nowMillis) }
        events.clear()
        events.addAll(retained)
    }
    val size: Int @Synchronized get() {
        retention?.let { purgeExpired(it, clock()) }
        return events.size
    }
}

/** Rétention locale : bornes explicites, purge à la charge de la plateforme. */
data class RetentionPolicy(
    val maxEvents: Int = 2_000,
    val maxAgeMillis: Long = 7L * 24 * 60 * 60 * 1000,
) {
    init {
        require(maxEvents > 0 && maxAgeMillis > 0) { "rétention invalide" }
    }

    fun isExpired(event: DiagnosticEvent, nowMillis: Long): Boolean =
        nowMillis - event.timestampMillis > maxAgeMillis
}

/**
 * Limites Logcat. Un lanceur tiers ne lit en général que ses propres
 * journaux ; tout accès élargi exige une autorisation réelle vérifiée
 * sur l'appareil (voir NUV-LUM-004), jamais supposée depuis un réglage.
 * La collecte est bornée en lignes et en octets, avec marqueur de
 * troncature explicite dans l'aperçu.
 */
data class LogcatPolicy(
    val maxLines: Int = 500,
    val maxBytes: Int = 256 * 1024,
    /** Vrai seulement après vérification réelle du droit sur l'appareil. */
    val extendedAccessVerified: Boolean = false,
) {
    init { require(maxLines > 0 && maxBytes > 0) { "limites Logcat invalides" } }

    /** Accès élargi seulement si READ_LOGS est effectivement accordé
     *  au moment de l'appel ; le statut système ne donne aucun droit,
     *  et un droit retiré referme immédiatement l'accès complet. */
    /** Interne au module : seul planForCollect, avec vérification
     *  effective à chaque collecte, peut l'atteindre. */
    internal fun fullAccessGranted(hasReadLogsGranted: Boolean): Boolean =
        extendedAccessVerified && hasReadLogsGranted

    /** Tronque en gardant les lignes les plus récentes ; retourne lignes + drapeau. */
    fun truncate(lines: List<String>): Pair<List<String>, Boolean> {
        // A contiguous suffix, without repeatedly copying a shrinking list.
        var remaining = maxBytes
        val kept = ArrayDeque<String>()
        val iterator = lines.listIterator(lines.size)
        while (iterator.hasPrevious() && kept.size < maxLines) {
            val line = iterator.previous()
            if (line.length >= remaining) break
            val bytes = line.toByteArray(Charsets.UTF_8).size
            if (bytes >= remaining) break
            remaining -= bytes + 1
            kept.addFirst(line)
        }
        return kept.toList() to (kept.size < lines.size)
    }
}

/** Bundle prêt pour aperçu : déjà anonymisé, rien d'autre ne part. */
data class DiagnosticBundle(
    val generatedAtMillis: Long,
    val device: DeviceDiagnosticSnapshot,
    val events: List<DiagnosticEvent>,
    val errors: List<DiagnosticError>,
    val droppedEventCount: Long,
    val logcatLines: List<String> = emptyList(),
    val logcatTruncated: Boolean = false,
) {
    companion object {
        /** Construit un bundle en anonymisant systématiquement événements et erreurs. */
        fun build(
            generatedAtMillis: Long,
            device: DeviceDiagnosticSnapshot,
            events: List<DiagnosticEvent>,
            errors: List<DiagnosticError>,
            droppedEventCount: Long,
            logcatLines: List<String> = emptyList(),
            logcatTruncated: Boolean = false,
        ): DiagnosticBundle = DiagnosticBundle(
            generatedAtMillis = generatedAtMillis,
            device = device,
            events = DiagnosticRedactor.redactEvents(events),
            errors = DiagnosticRedactor.redactErrors(errors),
            droppedEventCount = droppedEventCount,
            logcatLines = DiagnosticRedactor.redactLines(logcatLines),
            logcatTruncated = logcatTruncated,
        )
    }
}

/** Aperçu canonique unique, montré avant tout partage : lignes exactes
 *  filtrées, exclusions, taille en octets UTF-8 réels et compteurs.
 *  L'export doit être strictement identique à ces lignes validées. */
data class ExportPreview(
    val lines: List<String> = emptyList(),
    val excluded: List<String> = emptyList(),
    val totalBytes: Int = DiagnosticRedactor.utf8Bytes(lines),
    val eventCount: Int = 0,
    val errorCount: Int = 0,
    val logcatLineCount: Int = 0,
    val logcatTruncated: Boolean = false,
    val droppedEventCount: Long = 0,
    val includedSections: List<String> = emptyList(),
    val excludedByDesign: List<String> = listOf(
        "identifiants d'appareil et de compte",
        "adresses réseau et SSID",
        "jetons, mots de passe et secrets",
        "chemins personnels",
        "vidéo, captures et contenu des applications",
    ),
) {
    fun matchesExport(exportLines: List<String>): Boolean =
        lines == exportLines && totalBytes == DiagnosticRedactor.utf8Bytes(exportLines)

    /** Octets UTF-8 définitifs après anonymisation : chaque ligne
     *  filtrée suivie d'un saut de ligne. C'est exactement le contenu
     *  exporté, et la seule entrée de l'empreinte. */
    fun canonicalBytes(): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        lines.forEach { line ->
            out.write(line.toByteArray(Charsets.UTF_8))
            out.write('\n'.code)
        }
        return out.toByteArray()
    }

    /** Empreinte SHA-256 calculée sur les octets UTF-8 définitifs
     *  après anonymisation. Toute modification après consentement
     *  change l'empreinte et exige une nouvelle validation. L'empreinte
     *  seule n'est jamais une preuve de consentement : le geste
     *  utilisateur et la confirmation restent exigés à l'export. */
    fun fingerprint(): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(canonicalBytes())
            .joinToString("") { "%02x".format(it) }

    /** Confirmation liée à un instantané immuable de cet aperçu
     *  précis : copie défensive non modifiable des lignes filtrées.
     *  L'export utilise cet instantané, jamais une nouvelle collecte. */
    fun confirm(): ConfirmedPreview = ConfirmedPreview(
        fingerprint = fingerprint(),
        totalBytes = totalBytes,
        lineCount = lines.size,
        snapshotLines = java.util.Collections.unmodifiableList(ArrayList(lines)),
    )

    fun matchesConfirmed(confirmed: ConfirmedPreview): Boolean =
        fingerprint() == confirmed.fingerprint &&
            totalBytes == confirmed.totalBytes && lines.size == confirmed.lineCount &&
            lines == confirmed.snapshotLines
}

/** Instantané immuable du contenu autorisé, créé uniquement par
 *  [ExportPreview.confirm] dans ce module : l'interface ne peut ni
 *  le fabriquer ni le réutiliser pour un autre aperçu. L'export
 *  revérifie l'empreinte sur ces lignes exactes et exige toujours
 *  le geste utilisateur ; le SHA-256 seul ne prouve aucun consentement. */
@ConsistentCopyVisibility
data class ConfirmedPreview internal constructor(
    val fingerprint: String,
    val totalBytes: Int,
    val lineCount: Int,
    val snapshotLines: List<String>,
) {
    /** Empreinte recalculée sur l'instantané : détecte toute copie
     *  modifiée après confirmation. */
    fun snapshotFingerprint(): String =
        ExportPreview(lines = snapshotLines).fingerprint()

    fun isIntact(): Boolean =
        snapshotLines.size == lineCount &&
            DiagnosticRedactor.utf8Bytes(snapshotLines) == totalBytes &&
            snapshotFingerprint() == fingerprint
}

fun DiagnosticBundle.preview(): ExportPreview {
    val lines = DiagnosticRedactor.redactLines(buildList {
        add("== Appareil ==")
        add("version: ${device.appVersionName} (${device.appVersionCode}) sdk=${device.androidSdk} forme=${device.formFactor}")
        add("ram=${device.ramBucket} stockage=${device.storageBucket} affichage=${device.displayBucket}")
        device.capabilities.sorted().forEach { add("capacite: $it") }
        add("== Événements Nuvia (${events.size}) ==")
        events.forEach { add("${it.level} ${it.category} ${it.code}: ${it.message}") }
        add("== Erreurs Nuvia (${errors.size}) ==")
        errors.forEach { add("${it.code} ${it.exceptionClass ?: ""}: ${it.message ?: ""}") }
        add("== Journaux bornés (${logcatLines.size}) ==")
        addAll(logcatLines)
    })
    val excluded = ExportPreview().excludedByDesign
    return ExportPreview(
        lines = lines,
        excluded = excluded,
        totalBytes = DiagnosticRedactor.utf8Bytes(lines),
        eventCount = events.size,
        errorCount = errors.size,
        logcatLineCount = logcatLines.size,
        logcatTruncated = logcatTruncated,
        droppedEventCount = droppedEventCount,
        includedSections = buildList {
            add("appareil anonymisé")
            if (events.isNotEmpty()) add("événements structurés")
            if (errors.isNotEmpty()) add("erreurs Nuvia")
            if (logcatLines.isNotEmpty()) add("journaux bornés")
        },
    )
}

enum class ExportMethod {
    /** Storage Access Framework : l'utilisateur choisit la destination. */
    SAF_CREATE_DOCUMENT,
    /** Partage via FileProvider : l'utilisateur choisit l'application cible. */
    FILE_PROVIDER_SHARE,
}

enum class ExportRejection {
    NOT_USER_INITIATED,
    PREVIEW_NOT_CONFIRMED,
    PREVIEW_CHANGED_AFTER_CONSENT,
    EXPORT_DIFFERS_FROM_PREVIEW,
    EMPTY_BUNDLE,
    INVALID_FILENAME,
    BUNDLE_TOO_LARGE,
}

sealed interface ExportDecision {
    data class Allowed(val method: ExportMethod, val fileName: String) : ExportDecision
    data class Rejected(val reason: ExportRejection) : ExportDecision
}

object ExportPolicy {
    const val MIME_TYPE = "text/plain"
    const val MAX_EXPORT_BYTES = 512 * 1024

    private fun exceedsLimit(lines: List<String>): Boolean {
        var bytes = 0L
        for (line in lines) {
            if (line.length > MAX_EXPORT_BYTES) return true
            bytes += line.toByteArray(Charsets.UTF_8).size.toLong() + 1
            if (bytes > MAX_EXPORT_BYTES) return true
        }
        return false
    }

    // Aucun exporteur permissif sans aperçu confirmé : l'ancien
    // evaluate(bundle, previewConfirmed: Boolean) est retiré, il
    // permettait de contourner l'empreinte et l'instantané. Le seul
    // chemin produit est DiagnosticExportFlow, dans ce module.

    /**
     * Appel produit unique : geste, confirmation, empreinte de
     * l'aperçu confirmé et identité stricte entre aperçu autorisé et
     * lignes exportées sont vérifiés ensemble. Aperçu modifié après
     * consentement ou export divergent : refus typé, nouvelle
     * validation exigée, jamais d'export silencieux.
     */
    internal fun evaluateConfirmed(
        preview: ExportPreview,
        confirmed: ConfirmedPreview?,
        exportLines: List<String>,
        method: ExportMethod,
        userInitiated: Boolean,
        requestedFileName: String,
    ): ExportDecision {
        if (!userInitiated) return ExportDecision.Rejected(ExportRejection.NOT_USER_INITIATED)
        if (confirmed == null) return ExportDecision.Rejected(ExportRejection.PREVIEW_NOT_CONFIRMED)
        if (exceedsLimit(confirmed.snapshotLines)) return ExportDecision.Rejected(ExportRejection.BUNDLE_TOO_LARGE)
        if (exceedsLimit(preview.lines) || exceedsLimit(exportLines)) return ExportDecision.Rejected(ExportRejection.BUNDLE_TOO_LARGE)
        if (!confirmed.isIntact() || !preview.matchesConfirmed(confirmed)) {
            return ExportDecision.Rejected(ExportRejection.PREVIEW_CHANGED_AFTER_CONSENT)
        }
        if (!preview.matchesExport(exportLines)) {
            return ExportDecision.Rejected(ExportRejection.EXPORT_DIFFERS_FROM_PREVIEW)
        }
        if (preview.lines.isEmpty()) return ExportDecision.Rejected(ExportRejection.EMPTY_BUNDLE)
        val fileName = sanitizeFileName(requestedFileName)
            ?: return ExportDecision.Rejected(ExportRejection.INVALID_FILENAME)
        return ExportDecision.Allowed(method, fileName)
    }

    /**
     * Export depuis l'instantané immuable confirmé, sans nouvelle
     * collecte ni nouvel aperçu : empreinte et geste revérifiés,
     * confirmation réutilisée pour un autre contenu impossible par
     * construction, contenu modifié après consentement refusé.
     */
    internal fun evaluateSnapshot(
        confirmed: ConfirmedPreview?,
        method: ExportMethod,
        userInitiated: Boolean,
        requestedFileName: String,
    ): ExportDecision {
        if (!userInitiated) return ExportDecision.Rejected(ExportRejection.NOT_USER_INITIATED)
        if (confirmed == null) return ExportDecision.Rejected(ExportRejection.PREVIEW_NOT_CONFIRMED)
        if (exceedsLimit(confirmed.snapshotLines)) return ExportDecision.Rejected(ExportRejection.BUNDLE_TOO_LARGE)
        if (!confirmed.isIntact()) {
            return ExportDecision.Rejected(ExportRejection.PREVIEW_CHANGED_AFTER_CONSENT)
        }
        if (confirmed.snapshotLines.isEmpty()) {
            return ExportDecision.Rejected(ExportRejection.EMPTY_BUNDLE)
        }
        val fileName = sanitizeFileName(requestedFileName)
            ?: return ExportDecision.Rejected(ExportRejection.INVALID_FILENAME)
        return ExportDecision.Allowed(method, fileName)
    }

    /** Nom de fichier sûr : pas de chemin, pas de caractère spécial, extension .txt. */
    fun sanitizeFileName(name: String): String? {
        val base = name.substringAfterLast('/').substringAfterLast('\\').trim()
        if (base.isEmpty() || base.startsWith(".")) return null
        val cleaned = base.replace(Regex("[^A-Za-z0-9._-]"), "-")
        if (cleaned.isBlank() || cleaned.all { it == '.' || it == '-' }) return null
        return when {
            cleaned.endsWith(".txt", ignoreCase = true) -> cleaned
            cleaned.endsWith(".json", ignoreCase = true) -> cleaned.dropLast(5) + ".txt"
            else -> "$cleaned.txt"
        }
    }
}
