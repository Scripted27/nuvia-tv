package io.nuvia.tv.feature.settings

import io.nuvia.tv.model.CapabilityStatus
import io.nuvia.tv.model.DeviceCapabilities
import io.nuvia.tv.model.SettingsKind

/**
 * Réglages adaptatifs (NUV-AMA-003, alignés PR #7/#10 Android et
 * contrats Diagnostics PR #5 diagnostics / PR #6 provisionnement) :
 * rubriques constructeur, Live, diagnostics et intégration avancée
 * uniquement si les capacités réelles les déclarent. Absence totale
 * sinon, aucune capacité inventée, aucun type plateforme importé :
 * l'hôte projette inventaire OEM et contrats Diagnostics vers ces états.
 */

/** Qualité d'une entrée réglages projetée par l'hôte (sélection OEM). */
enum class ManufacturerSettingsQuality {
    /** Action spécifique résolue, vérifiée ou publique spécifique. */
    SPECIFIC,
    /** Repli générique : libellé honnête, jamais « constructeur ». */
    GENERIC_FALLBACK,
    /** Qualité non fournie par l'hôte : libellé neutre. */
    UNKNOWN_QUALITY,
}

/**
 * Entrée réglages projetée par l'hôte depuis l'inventaire OEM :
 * seules les entrées `offerable` sont affichées, l'id opaque est
 * renvoyé à la plateforme qui lance. Non vérifié/inconnu = absent.
 */
data class ManufacturerSettingsUi(
    val id: String,
    val kind: SettingsKind,
    val quality: ManufacturerSettingsQuality,
    val offerable: Boolean,
) {
    init { require(id.isNotBlank()) }
}

/** Entrée de réglages affichable, dérivée des capacités. */
sealed interface AdaptiveSettingsEntry {
    val id: String
    val label: String

    data class Base(val entry: SettingsEntry) : AdaptiveSettingsEntry {
        override val id: String get() = entry.id
        override val label: String get() = entry.label
    }

    data object Live : AdaptiveSettingsEntry {
        override val id: String = "live"
        override val label: String = "Live TV"
    }

    data class Manufacturer(
        val kind: SettingsKind,
        val quality: ManufacturerSettingsQuality =
            ManufacturerSettingsQuality.UNKNOWN_QUALITY,
        /** Id opaque d'inventaire hôte, renvoyé tel quel au lancement. */
        val entryId: String? = null,
    ) : AdaptiveSettingsEntry {
        override val id: String
            get() = entryId?.let { "manufacturer:$it" }
                ?: "manufacturer:${kind.name.lowercase()}"
        override val label: String
            get() = manufacturerSettingsLabel(kind, quality)
    }

    data object Diagnostics : AdaptiveSettingsEntry {
        override val id: String = "diagnostics"
        override val label: String = "Diagnostics"
    }

    data object AdbIntegration : AdaptiveSettingsEntry {
        override val id: String = "adb-integration"
        override val label: String = "Intégration avancée"
    }
}

/**
 * Libellé honnête selon la qualité projetée : un repli générique
 * (réglages système/affichage publics) n'est jamais présenté comme
 * menu constructeur, et l'image OEM sans action spécifique reste
 * « Affichage système ».
 */
fun manufacturerSettingsLabel(
    kind: SettingsKind,
    quality: ManufacturerSettingsQuality =
        ManufacturerSettingsQuality.UNKNOWN_QUALITY,
): String = when (quality) {
    ManufacturerSettingsQuality.SPECIFIC -> when (kind) {
        SettingsKind.SYSTEM -> "Système du constructeur"
        SettingsKind.DISPLAY -> "Image du constructeur"
        SettingsKind.SOUND -> "Son du constructeur"
        SettingsKind.SOURCES -> "Sources du constructeur"
        SettingsKind.OEM_IMAGE -> "Image du constructeur"
        SettingsKind.PROJECTION -> "Projection du constructeur"
        SettingsKind.DEVELOPER -> "Options développeur du constructeur"
    }
    ManufacturerSettingsQuality.GENERIC_FALLBACK,
    ManufacturerSettingsQuality.UNKNOWN_QUALITY -> when (kind) {
        SettingsKind.SYSTEM -> "Réglages système"
        SettingsKind.DISPLAY, SettingsKind.OEM_IMAGE -> "Affichage système"
        SettingsKind.SOUND -> "Son système"
        SettingsKind.SOURCES -> "Réglages système"
        SettingsKind.PROJECTION -> "Projection système"
        SettingsKind.DEVELOPER -> "Options développeur"
    }
}

/**
 * Fusion d'une observation découverte seule avec l'état précédent :
 * la découverte TIF ne porte ni réglages ni diagnostics étendus ;
 * brancher son émission telle quelle effacerait les rubriques à
 * chaque callback. Les réglages/diagnostics connus sont conservés
 * quand l'observation ne les fournit pas ; une observation complète
 * de l'hôte (provider capacités) reste la source de vérité.
 */
fun mergeDiscoveryObservation(
    previous: DeviceCapabilities,
    observed: DeviceCapabilities,
): DeviceCapabilities = observed.copy(
    settings = observed.settings.ifEmpty { previous.settings },
    extendedDiagnostics = if (
        observed.extendedDiagnostics == CapabilityStatus.UNKNOWN
    ) {
        previous.extendedDiagnostics
    } else {
        observed.extendedDiagnostics
    },
)

/**
 * Rubriques réellement affichées, dans l'ordre D-pad.
 * - Live : seulement si `showLive` (ADR : masquage total sinon).
 * - Constructeur : entrées projetées offerables si fournies, sinon
 *   les [SettingsKind] déclarés, en qualité inconnue donc libellés
 *   neutres ; jamais devinés depuis la marque.
 * - Diagnostics : seulement si l'état fourni n'est pas indisponible
 *   ou si les capacités étendues sont déclarées disponibles.
 * - Intégration avancée : seulement si proposée par l'hôte ; jamais
 *   imposée, l'APK standard reste complet sans elle.
 */
fun adaptiveSettingsEntries(
    capabilities: DeviceCapabilities,
    diagnostics: DiagnosticsUiState = DiagnosticsUiState.Unavailable,
    adb: AdbIntegrationUiState = AdbIntegrationUiState.NotOffered,
    manufacturerEntries: List<ManufacturerSettingsUi> = emptyList(),
): List<AdaptiveSettingsEntry> {
    val entries = mutableListOf<AdaptiveSettingsEntry>()
    entries += SettingsEntry.entries.map { AdaptiveSettingsEntry.Base(it) }
    if (capabilities.showLive) entries += AdaptiveSettingsEntry.Live
    val selected = selectManufacturerSettings(manufacturerEntries)
    if (selected.isNotEmpty()) {
        entries += selected.map {
            AdaptiveSettingsEntry.Manufacturer(it.kind, it.quality, it.id)
        }
    } else {
        // Repli : aucune entrée projetée offerable (liste vide ou
        // toutes non offerables) -> les kinds déclarés par les
        // capacités, en qualité inconnue donc libellés neutres.
        entries += capabilities.settings
            .sortedBy { it.ordinal }
            .map { AdaptiveSettingsEntry.Manufacturer(it) }
    }
    if (diagnostics !is DiagnosticsUiState.Unavailable ||
        capabilities.extendedDiagnostics == CapabilityStatus.AVAILABLE
    ) {
        entries += AdaptiveSettingsEntry.Diagnostics
    }
    if (adb !is AdbIntegrationUiState.NotOffered) {
        entries += AdaptiveSettingsEntry.AdbIntegration
    }
    return entries
}

/**
 * Sélection OEM affichable (NUV-AMA-004) : une seule entrée par kind,
 * la meilleure qualité offerable (spécifique, puis repli générique,
 * puis qualité inconnue), départagée par id stable. La qualité
 * affichée est celle de la sélection retenue, jamais celle d'une
 * autre candidate du même kind. Aucune offerable -> liste vide,
 * l'appelant replie sur les kinds déclarés.
 */
fun selectManufacturerSettings(
    manufacturerEntries: List<ManufacturerSettingsUi>,
): List<ManufacturerSettingsUi> =
    manufacturerEntries
        .filter { it.offerable }
        .groupBy { it.kind }
        .values
        .map { candidates ->
            candidates.sortedWith(
                compareBy(
                    {
                        when (it.quality) {
                            ManufacturerSettingsQuality.SPECIFIC -> 0
                            ManufacturerSettingsQuality.GENERIC_FALLBACK -> 1
                            ManufacturerSettingsQuality.UNKNOWN_QUALITY -> 2
                        }
                    },
                    { it.id },
                ),
            ).first()
        }
        .sortedWith(compareBy({ it.kind.ordinal }, { it.id }))

/**
 * Raison fermée d'échec de lancement d'un réglage constructeur,
 * projetée par l'hôte depuis le résultat plateforme
 * (Denied/Vanished/NotOfferable) : jamais un texte d'exception.
 */
enum class ManufacturerLaunchFailure { DENIED, VANISHED, NOT_OFFERABLE }

fun manufacturerLaunchFailureLabel(failure: ManufacturerLaunchFailure): String =
    when (failure) {
        ManufacturerLaunchFailure.DENIED ->
            "Ouverture refusée par le système."
        ManufacturerLaunchFailure.VANISHED ->
            "Ce réglage n'est plus disponible sur cet appareil."
        ManufacturerLaunchFailure.NOT_OFFERABLE ->
            "Ce réglage n'est pas proposable pour le moment."
    }

/** Projection depuis le nom du résultat plateforme ; inconnu = null. */
fun manufacturerLaunchFailureFromContractName(
    name: String,
): ManufacturerLaunchFailure? = when (name.trim().uppercase()) {
    "DENIED" -> ManufacturerLaunchFailure.DENIED
    "VANISHED" -> ManufacturerLaunchFailure.VANISHED
    "NOTOFFERABLE", "NOT_OFFERABLE" -> ManufacturerLaunchFailure.NOT_OFFERABLE
    else -> null
}

/** Restauration de focus des entrées adaptatives, par identifiant stable. */
fun restoreAdaptiveSettingsFocusIndex(
    entries: List<AdaptiveSettingsEntry>,
    rememberedId: String?,
): Int? {
    if (entries.isEmpty()) return null
    val exact = entries.indexOfFirst { it.id == rememberedId }
    return if (exact >= 0) exact else 0
}

/**
 * Aperçu diagnostics projeté par l'hôte depuis le contrat Diagnostics
 * (ExportPreview, PR #5) : contenu exact déjà anonymisé, sections
 * incluses et exclues par conception toujours explicites.
 */
class DiagnosticsPreviewUi(
    val eventCount: Int,
    val errorCount: Int,
    val logcatLineCount: Int = 0,
    val logcatTruncated: Boolean = false,
    val droppedEventCount: Long = 0,
    includedSections: List<String> = emptyList(),
    excludedByDesign: List<String> = listOf(
        "identifiants d'appareil et de compte",
        "adresses réseau et SSID",
        "jetons, mots de passe et secrets",
        "chemins personnels",
        "vidéo, captures et contenu des applications",
    ),
    /** Lignes d'aperçu déjà expurgées par le fournisseur. */
    previewLines: List<String> = emptyList(),
    val previewGenerationId: Long = 0,
    /** `ExportPreview.totalBytes` Diagnostics, projeté par l'hôte. */
    val totalBytes: Int = 0,
    /**
     * Empreinte canonique `ExportPreview.fingerprint()` Diagnostics
     * (référence diagnostics 23f2c4f), projetée par l'hôte.
     * L'interface ne la recalcule jamais : absente ou mal formée =
     * refus. Elle ne constitue jamais une autorisation autonome.
     */
    val contractFingerprint: String? = null,
) {
    // Projection réellement immuable : copies défensives, aucune
    // liste mutable de l'appelant n'est conservée par référence.
    val includedSections: List<String> = java.util.Collections.unmodifiableList(ArrayList(includedSections))
    val excludedByDesign: List<String> = java.util.Collections.unmodifiableList(ArrayList(excludedByDesign))
    val previewLines: List<String> = java.util.Collections.unmodifiableList(ArrayList(previewLines))

    init {
        require(eventCount >= 0 && errorCount >= 0 && logcatLineCount >= 0)
        require(droppedEventCount >= 0)
        require(totalBytes >= 0)
        require(
            contractFingerprint == null ||
                (contractFingerprint.length == 64 &&
                    contractFingerprint.all { it in '0'..'9' || it in 'a'..'f' }),
        )
    }

    /** Empreinte canonique hôte présente et bien formée. */
    fun isContractConsistent(): Boolean = contractFingerprint != null

    val totalCount: Int get() = eventCount + errorCount + logcatLineCount

    fun copy(
        eventCount: Int = this.eventCount,
        errorCount: Int = this.errorCount,
        logcatLineCount: Int = this.logcatLineCount,
        logcatTruncated: Boolean = this.logcatTruncated,
        droppedEventCount: Long = this.droppedEventCount,
        includedSections: List<String> = this.includedSections,
        excludedByDesign: List<String> = this.excludedByDesign,
        previewLines: List<String> = this.previewLines,
        previewGenerationId: Long = this.previewGenerationId,
        totalBytes: Int = this.totalBytes,
        contractFingerprint: String? =
            if (previewLines == this.previewLines && totalBytes == this.totalBytes)
                this.contractFingerprint else null,
    ): DiagnosticsPreviewUi = DiagnosticsPreviewUi(
        eventCount, errorCount, logcatLineCount, logcatTruncated,
        droppedEventCount, includedSections, excludedByDesign,
        previewLines, previewGenerationId, totalBytes,
        contractFingerprint,
    )

    override fun equals(other: Any?): Boolean =
        other is DiagnosticsPreviewUi &&
            eventCount == other.eventCount &&
            errorCount == other.errorCount &&
            logcatLineCount == other.logcatLineCount &&
            logcatTruncated == other.logcatTruncated &&
            droppedEventCount == other.droppedEventCount &&
            includedSections == other.includedSections &&
            excludedByDesign == other.excludedByDesign &&
            previewLines == other.previewLines &&
            previewGenerationId == other.previewGenerationId &&
            totalBytes == other.totalBytes &&
            contractFingerprint == other.contractFingerprint

    override fun hashCode(): Int {
        var result = eventCount
        result = 31 * result + errorCount
        result = 31 * result + previewGenerationId.hashCode()
        result = 31 * result + totalBytes
        result = 31 * result + (contractFingerprint?.hashCode() ?: 0)
        result = 31 * result + previewLines.hashCode()
        return result
    }
}

/** Méthode d'export explicite (contrat Diagnostics) : destination choisie par l'utilisateur. */
enum class DiagnosticsExportMethod {
    SAF_CREATE_DOCUMENT,
    FILE_PROVIDER_SHARE,
}

enum class DiagnosticsErrorReason {
    PREPARATION_FAILED,
    EMPTY_BUNDLE,
    EXPORT_REJECTED,
    UNAVAILABLE,
}

/**
 * Erreurs typées de collecte projetées par l'hôte (Android PR21
 * d197cea) : noms exacts du contrat plateforme, libellés fermés,
 * aucune information sensible. La vérification de permission et
 * le repli sécurisé restent à la plateforme.
 */
enum class DiagnosticsCollectionError {
    PERMISSION_CHECK_FAILED,
    PERMISSION_REVOKED_DURING_COLLECTION,
    COLLECTION_FAILED,
}

fun diagnosticsCollectionErrorLabel(
    error: DiagnosticsCollectionError,
): String = when (error) {
    DiagnosticsCollectionError.PERMISSION_CHECK_FAILED ->
        "Vérification d'autorisation impossible : collecte interrompue."
    DiagnosticsCollectionError.PERMISSION_REVOKED_DURING_COLLECTION ->
        "Autorisation révoquée pendant la collecte : collecte interrompue."
    DiagnosticsCollectionError.COLLECTION_FAILED ->
        "Collecte impossible pour le moment."
}

fun diagnosticsCollectionErrorFromContractName(
    name: String,
): DiagnosticsCollectionError? =
    DiagnosticsCollectionError.entries.firstOrNull { it.name == name.trim() }

/**
 * Rejets d'export du contrat diagnostics, projetés tels quels
 * (INVALID_FILENAME / NOT_USER_INITIATED / PREVIEW_NOT_CONFIRMED /
 * EMPTY_BUNDLE) : raisons fermées localisables, aucun texte libre.
 */
enum class DiagnosticsExportRejection {
    NOT_USER_INITIATED,
    PREVIEW_NOT_CONFIRMED,
    PREVIEW_CHANGED_AFTER_CONSENT,
    EXPORT_DIFFERS_FROM_PREVIEW,
    EMPTY_BUNDLE,
    INVALID_FILENAME,
}

fun diagnosticsExportRejectionLabel(
    rejection: DiagnosticsExportRejection,
): String = when (rejection) {
    DiagnosticsExportRejection.INVALID_FILENAME ->
        "Nom de fichier invalide : choisissez un autre nom."
    DiagnosticsExportRejection.NOT_USER_INITIATED ->
        "Export refusé : il exige votre geste explicite."
    DiagnosticsExportRejection.PREVIEW_NOT_CONFIRMED ->
        "Relisez et confirmez l'aperçu avant l'export."
    DiagnosticsExportRejection.EMPTY_BUNDLE ->
        "Aucun événement à exporter."
    DiagnosticsExportRejection.PREVIEW_CHANGED_AFTER_CONSENT ->
        "Aperçu modifié depuis la confirmation : relisez-le."
    DiagnosticsExportRejection.EXPORT_DIFFERS_FROM_PREVIEW ->
        "Export refusé : il diffère de l'aperçu confirmé."
}

/** Projection depuis le nom du rejet du contrat ; inconnu = null. */
fun diagnosticsExportRejectionFromContractName(
    name: String,
): DiagnosticsExportRejection? =
    DiagnosticsExportRejection.entries.firstOrNull { it.name == name.trim() }

/**
 * Lignes d'aperçu affichées, bornées : au-delà de [maxLines], le
 * reste est compté explicitement au lieu d'être rogné en silence par
 * le panneau. Retourne lignes affichées + nombre masqué.
 */
const val DIAGNOSTICS_PREVIEW_MAX_LINES: Int = 50

fun boundedDiagnosticsPreviewLines(
    lines: List<String>,
    maxLines: Int = DIAGNOSTICS_PREVIEW_MAX_LINES,
): Pair<List<String>, Int> {
    require(maxLines > 0)
    return if (lines.size <= maxLines) {
        lines to 0
    } else {
        lines.take(maxLines) to (lines.size - maxLines)
    }
}

fun diagnosticsErrorLabel(reason: DiagnosticsErrorReason): String = when (reason) {
    DiagnosticsErrorReason.PREPARATION_FAILED ->
        "Préparation impossible pour le moment."
    DiagnosticsErrorReason.EMPTY_BUNDLE -> "Aucun événement à exporter."
    DiagnosticsErrorReason.EXPORT_REJECTED -> "Export refusé."
    DiagnosticsErrorReason.UNAVAILABLE -> "Diagnostics indisponibles."
}

/**
 * Interface diagnostics alignée sur le contrat Diagnostics PR #5 :
 * préparation locale, aperçu exact anonymisé, confirmation de
 * l'aperçu, puis export seulement sur geste explicite. Aucun envoi
 * automatique, aucun identifiant/secret affiché ni journalisé ici.
 */
sealed interface DiagnosticsUiState {
    data object Unavailable : DiagnosticsUiState
    data object Idle : DiagnosticsUiState
    data object Preparing : DiagnosticsUiState
    data class ReadyToShare(
        val preview: DiagnosticsPreviewUi,
        /** Aperçu relu et confirmé par l'utilisateur. */
        val previewConfirmed: Boolean = false,
        /**
         * Génération effectivement confirmée ; différente de
         * `preview.previewGenerationId` = confirmation périmée,
         * partage bloqué jusqu'à relecture du nouvel aperçu.
         */
        val confirmedGenerationId: Long? = null,
        /**
         * Empreinte du contenu effectivement relu (NUV-AMA-006) :
         * un aperçu modifié après consentement, même à génération
         * égale, exige une nouvelle validation.
         */
        val confirmedFingerprint: String? = null,
    ) : DiagnosticsUiState
    data object Sharing : DiagnosticsUiState
    data class Error(
        val reason: DiagnosticsErrorReason,
        /** Rejet d'export fermé projeté par l'hôte, si c'est la cause. */
        val rejection: DiagnosticsExportRejection? = null,
        /** Erreur typée de collecte projetée par l'hôte (PR21). */
        val collectionError: DiagnosticsCollectionError? = null,
    ) : DiagnosticsUiState
}

/**
 * Partage seulement après préparation, aperçu non vide et
 * confirmation de cette génération précise d'aperçu.
 */
fun DiagnosticsUiState.canShare(): Boolean =
    this is DiagnosticsUiState.ReadyToShare &&
        preview.isContractConsistent() &&
        previewConfirmed &&
        confirmedGenerationId == preview.previewGenerationId &&
        confirmedFingerprint == preview.contractFingerprint &&
        preview.totalCount > 0

fun DiagnosticsUiState.canConfirmPreview(
    generationId: Long? = null,
): Boolean =
    this is DiagnosticsUiState.ReadyToShare &&
        (generationId == null || generationId == preview.previewGenerationId) &&
        !(previewConfirmed &&
            confirmedGenerationId == preview.previewGenerationId &&
            confirmedFingerprint == preview.contractFingerprint)

/**
 * Confirme l'aperçu courant. Une confirmation portant une génération
 * périmée (aperçu régénéré entre relecture et geste) est ignorée :
 * elle ne confirme jamais un contenu non relu.
 */
fun confirmDiagnosticsPreview(
    state: DiagnosticsUiState,
    generationId: Long? = null,
): DiagnosticsUiState =
    if (state is DiagnosticsUiState.ReadyToShare &&
        (generationId == null ||
            generationId == state.preview.previewGenerationId)
    ) {
        state.copy(
            previewConfirmed = true,
            confirmedGenerationId = state.preview.previewGenerationId,
            confirmedFingerprint = state.preview.contractFingerprint,
        )
    } else {
        state
    }

/**
 * Blocage d'export côté interface, dans l'ordre du contrat :
 * geste utilisateur, aperçu confirmé (génération comprise), bundle
 * non vide, nom de fichier valide. `null` = export proposable.
 * Le contrat plateforme reste l'autorité finale.
 */
fun diagnosticsExportBlock(
    state: DiagnosticsUiState,
    userInitiated: Boolean,
    requestedFileName: String? = null,
): DiagnosticsExportRejection? {
    if (!userInitiated) {
        return DiagnosticsExportRejection.NOT_USER_INITIATED
    }
    val ready = state as? DiagnosticsUiState.ReadyToShare
        ?: return DiagnosticsExportRejection.PREVIEW_NOT_CONFIRMED
    if (!ready.previewConfirmed ||
        ready.confirmedGenerationId != ready.preview.previewGenerationId ||
        ready.confirmedFingerprint != ready.preview.contractFingerprint
    ) {
        return DiagnosticsExportRejection.PREVIEW_NOT_CONFIRMED
    }
    if (ready.preview.totalCount <= 0) {
        return DiagnosticsExportRejection.EMPTY_BUNDLE
    }
    if (requestedFileName != null && !isValidDiagnosticsFileName(requestedFileName)) {
        return DiagnosticsExportRejection.INVALID_FILENAME
    }
    return null
}

/** Nom sûr : pas de chemin, pas de fichier caché, un caractère utile. */
fun isValidDiagnosticsFileName(name: String): Boolean {
    val base = name.trim()
    if (base.isEmpty() || base.startsWith(".")) return false
    if (base.contains('/') || base.contains('\\')) return false
    return base.any { it.isLetterOrDigit() }
}

fun DiagnosticsUiState.canPrepare(): Boolean =
    this is DiagnosticsUiState.Idle || this is DiagnosticsUiState.Error

enum class AdbUnavailableReason {
    NOT_SUPPORTED,
    PAIRING_FAILED,
    CONSENT_EXPIRED,
    PLATFORM_UNAVAILABLE,
}

fun adbUnavailableLabel(reason: AdbUnavailableReason): String = when (reason) {
    AdbUnavailableReason.NOT_SUPPORTED ->
        "Intégration avancée non prise en charge sur cet appareil."
    AdbUnavailableReason.PAIRING_FAILED -> "Appairage non confirmé."
    AdbUnavailableReason.CONSENT_EXPIRED ->
        "Consentement expiré : une nouvelle confirmation est requise."
    AdbUnavailableReason.PLATFORM_UNAVAILABLE ->
        "Intégration avancée indisponible pour le moment."
}

/**
 * Interface d'intégration avancée alignée sur le contrat de
 * provisionnement Diagnostics PR #6 : mode classique par défaut complet,
 * provisionnement externe facultatif, consenti, borné en périmètre
 * et en durée, révocable, retour au classique toujours possible.
 * Aucun code d'appairage ni secret affiché, aucun ADB direct ici ;
 * un droit n'est « vérifié » qu'après mesure réelle sur l'appareil,
 * jamais depuis le seul réglage ADB.
 */
/** État réel d'un droit, mesuré sur l'appareil (NUV-AMA-004). */
enum class AdbPermissionAccessibility {
    VERIFIED_ON_DEVICE,
    /** Consenti mais non mesuré : jamais présenté comme vérifié. */
    UNVERIFIED,
    NOT_ACCESSIBLE,
}

fun adbPermissionAccessibilityLabel(
    accessibility: AdbPermissionAccessibility,
): String = when (accessibility) {
    AdbPermissionAccessibility.VERIFIED_ON_DEVICE -> "vérifié sur l'appareil"
    AdbPermissionAccessibility.UNVERIFIED -> "non vérifié sur l'appareil"
    AdbPermissionAccessibility.NOT_ACCESSIBLE -> "non accessible sur cet appareil"
}

/** Un droit consenti et son état mesuré, projetés par l'hôte. */
data class AdbPermissionUi(
    val name: String,
    val accessibility: AdbPermissionAccessibility =
        AdbPermissionAccessibility.UNVERIFIED,
) {
    init { require(name.isNotBlank()) }
}

sealed interface AdbIntegrationUiState {
    /** Non proposée sur cet appareil : rubrique absente. */
    data object NotOffered : AdbIntegrationUiState
    /** Proposée, non activée : l'application reste complète sans elle. */
    data object OfferedOptional : AdbIntegrationUiState
    /** Appairage système en attente de confirmation par l'utilisateur. */
    data object PairingPending : AdbIntegrationUiState
    /** Consentement actif et droits vérifiés réellement sur l'appareil. */
    data class ConsentedVerified(
        /** Noms exacts des droits consentis, jamais un blanc-seing. */
        val consentedPermissions: Set<String>,
        val grantedAtMillis: Long? = null,
        val expiresAtMillis: Long? = null,
        /**
         * État mesuré par droit, projeté par l'hôte. Vide = non
         * projeté : chaque droit est alors affiché UNVERIFIED,
         * jamais « vérifié » sur la seule foi du consentement.
         */
        val permissions: List<AdbPermissionUi> = emptyList(),
    ) : AdbIntegrationUiState {
        init { require(consentedPermissions.isNotEmpty()) }
    }
    /**
     * Consentement arrivé à expiration : état explicite, distinct de
     * la révocation. Le mode effectif est déjà retombé en classique ;
     * un renouvellement exige une nouvelle demande explicite.
     */
    data object ConsentExpired : AdbIntegrationUiState
    data object Revoked : AdbIntegrationUiState
    /** Retour au mode classique : l'état normal, pas une dégradation. */
    data object ReturnedToClassic : AdbIntegrationUiState
    data class Unavailable(val reason: AdbUnavailableReason) :
        AdbIntegrationUiState
}

/**
 * Décision UI sur la contradiction du contrat de provisionnement
 * (NUV-AMA-004) : `requestPairing` y accepte un état REVOKED, mais
 * `grant` le rejette (ALREADY_REVOKED). Côté interface, pas de
 * demande directe depuis Revoked : retour au mode classique d'abord,
 * puis nouvelle demande. Aucun chemin affiché ne mène à un rejet.
 */
fun AdbIntegrationUiState.canRequestConsent(): Boolean =
    this is AdbIntegrationUiState.OfferedOptional ||
        this is AdbIntegrationUiState.ReturnedToClassic ||
        this is AdbIntegrationUiState.ConsentExpired

fun AdbIntegrationUiState.canRevoke(): Boolean =
    this is AdbIntegrationUiState.ConsentedVerified ||
        this is AdbIntegrationUiState.PairingPending

fun AdbIntegrationUiState.canReturnToClassic(): Boolean =
    this is AdbIntegrationUiState.Revoked ||
        this is AdbIntegrationUiState.ConsentExpired ||
        this is AdbIntegrationUiState.ConsentedVerified ||
        this is AdbIntegrationUiState.PairingPending

/** Lignes par droit affichées : projetées si fournies, sinon UNVERIFIED. */
fun AdbIntegrationUiState.ConsentedVerified.permissionRows():
    List<AdbPermissionUi> {
    val projected = permissions.associateBy { it.name }
    return consentedPermissions.sorted().map { name ->
        projected[name] ?: AdbPermissionUi(name)
    }
}

/**
 * Vrai si le consentement n'est plus présentable comme valide à
 * [nowMillis] : échu (borne incluse), bornes absentes ou
 * incohérentes, ou durée supérieure à 30 jours (arbitrage
 * LUM-007). Absent/corrompu/illisible projeté ainsi = refus et
 * nouvelle confirmation, jamais « vérifié » fantôme.
 */
fun AdbIntegrationUiState.isConsentExpiredAt(nowMillis: Long): Boolean {
    if (this !is AdbIntegrationUiState.ConsentedVerified) return false
    val grantedAt = grantedAtMillis ?: return true
    val expiresAt = expiresAtMillis ?: return true
    return grantedAt > nowMillis ||
        expiresAt <= grantedAt ||
        expiresAt - grantedAt > CONSENT_MAX_DURATION_MILLIS ||
        nowMillis >= expiresAt
}

/**
 * État effectif à un instant donné : un consentement échu devient
 * [AdbIntegrationUiState.ConsentExpired], jamais « vérifié » fantôme.
 */
fun AdbIntegrationUiState.effectiveAt(
    nowMillis: Long,
): AdbIntegrationUiState =
    if (isConsentExpiredAt(nowMillis)) {
        AdbIntegrationUiState.ConsentExpired
    } else {
        this
    }

/**
 * Date d'expiration affichable (jour/mois/année, heure), ou `null`
 * sans borne. Formatage `java.text` : disponible dès minSdk 24,
 * contrairement à `java.time` (API 26+).
 */
fun adbConsentExpiryLabel(expiresAtMillis: Long?): String? {
    if (expiresAtMillis == null) return null
    val format = java.text.SimpleDateFormat(
        "dd/MM/yyyy 'à' HH:mm",
        java.util.Locale.FRANCE,
    )
    return format.format(java.util.Date(expiresAtMillis))
}

/**
 * Confirmation d'installation (adaptation dialogue PIS-003).
 *
 * La référence moteur épinglée (PR #6) ne contient pas encore
 * `EngineDialog` (PR #7) : la confirmation passe par un slot fourni
 * par l'hôte, ou reste directe si aucun slot n'est fourni. Aucune
 * signature moteur inventée, aucun dialogue graphique local.
 */
sealed interface InstallConfirmationState {
    data object Closed : InstallConfirmationState
    data class Open(val versionLabel: String) : InstallConfirmationState
}

/** Ouvre la confirmation seulement si un dialogue est fourni. */
fun requestInstallConfirmation(
    updateState: UpdateUiState,
    dialogAvailable: Boolean,
): InstallConfirmationState =
    if (dialogAvailable && updateState is UpdateUiState.ReadyToInstall) {
        InstallConfirmationState.Open(updateState.versionLabel)
    } else {
        InstallConfirmationState.Closed
    }

/** Annulation : ferme sans installer. Confirmation : installe une fois. */
fun resolveInstallConfirmation(
    state: InstallConfirmationState,
    confirmed: Boolean,
): Pair<InstallConfirmationState, Boolean> =
    InstallConfirmationState.Closed to (confirmed && state is InstallConfirmationState.Open)

/**
 * Identité immuable de l'aperçu confirmé, projetée par l'hôte
 * depuis le contrat métier Diagnostics (diagnostics 23f2c4f,
 * provisionnement d87d713) : génération, empreinte canonique,
 * `totalBytes` et nombre de lignes. L'instantané canonique, son
 * empreinte, la confirmation métier et l'autorisation appartiennent
 * à Diagnostics ; l'hôte conserve les objets métier et projette cette
 * identité ; UI affiche, arme et recueille la confirmation
 * explicite. Aucun calcul d'empreinte, aucune reconstruction de
 * `ConfirmedPreview`, aucun contenu conservé ni journalisé ici.
 */
class DiagnosticsExportSnapshot internal constructor(
    val previewGenerationId: Long,
    val fingerprint: String,
    val totalBytes: Int,
    val lineCount: Int,
) {
    init {
        require(fingerprint.length == 64 &&
            fingerprint.all { it in '0'..'9' || it in 'a'..'f' })
        require(totalBytes >= 0 && lineCount >= 0)
    }

    override fun equals(other: Any?): Boolean =
        other is DiagnosticsExportSnapshot &&
            previewGenerationId == other.previewGenerationId &&
            fingerprint == other.fingerprint &&
            totalBytes == other.totalBytes &&
            lineCount == other.lineCount

    override fun hashCode(): Int =
        31 * (31 * (31 * previewGenerationId.hashCode() +
            fingerprint.hashCode()) + totalBytes) + lineCount

    override fun toString(): String =
        "DiagnosticsExportSnapshot(generation=$previewGenerationId, " +
            "fingerprint=$fingerprint, bytes=$totalBytes, lines=$lineCount)"
}

/**
 * Identité projetée de l'aperçu présenté, ou `null` si l'hôte n'a
 * pas projeté l'empreinte canonique : refus, jamais recalcul.
 */
fun DiagnosticsPreviewUi.snapshot(): DiagnosticsExportSnapshot? =
    contractFingerprint?.let { fingerprint ->
        DiagnosticsExportSnapshot(
            previewGenerationId = previewGenerationId,
            fingerprint = fingerprint,
            totalBytes = totalBytes,
            lineCount = previewLines.size,
        )
    }

/**
 * État fermé d'un consentement projeté par l'hôte (arbitrage
 * LUM-007) : absent, corrompu, expiré, révoqué ou illisible
 * conduisent tous au refus côté présentation. La validité métier
 * reste à Diagnostics, le stockage à Android ; l'interface présente,
 * recueille le geste et refuse tout état non explicitement consenti.
 */
enum class DiagnosticsConsentStatus {
    GRANTED,
    ABSENT,
    REVOKED,
    EXPIRED,
    CORRUPT,
    UNREADABLE,
}

fun diagnosticsConsentStatusLabel(
    status: DiagnosticsConsentStatus,
): String = when (status) {
    DiagnosticsConsentStatus.GRANTED -> "consenti"
    DiagnosticsConsentStatus.ABSENT -> "non consenti"
    DiagnosticsConsentStatus.REVOKED -> "révoqué"
    DiagnosticsConsentStatus.EXPIRED -> "expiré"
    DiagnosticsConsentStatus.CORRUPT -> "illisible, nouvelle confirmation requise"
    DiagnosticsConsentStatus.UNREADABLE -> "illisible, nouvelle confirmation requise"
}

/** Durée maximale d'un consentement : 30 jours (arbitrage LUM-007). */
const val CONSENT_MAX_DURATION_MILLIS: Long =
    30L * 24L * 60L * 60L * 1000L

/**
 * Périmètre de consentement projeté par l'hôte depuis la politique
 * métier (ConsentPolicy Diagnostics) : l'interface présente et recueille
 * le geste, elle ne décide ni des périmètres ni de leur effet.
 * [status] fait foi ; [granted] n'est qu'un raccourci de projection
 * et ne suffit jamais si le statut ou les bornes disent le contraire.
 */
data class DiagnosticsConsentScopeUi(
    val id: String,
    val label: String,
    val description: String,
    val required: Boolean = true,
    val granted: Boolean = false,
    val status: DiagnosticsConsentStatus =
        if (granted) {
            DiagnosticsConsentStatus.GRANTED
        } else {
            DiagnosticsConsentStatus.ABSENT
        },
    val grantedAtMillis: Long? = null,
    val expiresAtMillis: Long? = null,
) {
    init {
        require(id.isNotBlank() && label.isNotBlank())
    }
}

/**
 * Consentement présentable comme valide à [nowMillis] : statut
 * explicitement consenti, bornes présentes et cohérentes, durée
 * au plus 30 jours, pas encore expiré. Toute incohérence
 * (corrompu/illisible projeté, bornes absentes ou inversées,
 * durée excessive) = refus, sans dupliquer la politique Diagnostics.
 */
fun DiagnosticsConsentScopeUi.isValidAt(nowMillis: Long): Boolean {
    if (status != DiagnosticsConsentStatus.GRANTED || !granted) return false
    val grantedAt = grantedAtMillis ?: return false
    val expiresAt = expiresAtMillis ?: return false
    if (grantedAt < 0 || grantedAt > nowMillis || expiresAt <= grantedAt) return false
    if (expiresAt - grantedAt > CONSENT_MAX_DURATION_MILLIS) {
        return false
    }
    return nowMillis < expiresAt
}

/** Périmètres requis non valides ; vide seulement si consentement complet. */
fun missingDiagnosticsConsentScopes(
    scopes: List<DiagnosticsConsentScopeUi>,
    nowMillis: Long = System.currentTimeMillis(),
): List<DiagnosticsConsentScopeUi> =
    scopes.filter { it.required && !it.isValidAt(nowMillis) }

/**
 * Consentement complet : au moins un périmètre requis projeté et
 * tous valides, sans identifiant dupliqué (projection corrompue).
 * Aucun périmètre projeté = consentement absent = refus.
 */
fun diagnosticsConsentComplete(
    scopes: List<DiagnosticsConsentScopeUi>,
    nowMillis: Long = System.currentTimeMillis(),
): Boolean =
    scopes.any { it.required } &&
        scopes.distinctBy { it.id }.size == scopes.size &&
        missingDiagnosticsConsentScopes(scopes, nowMillis).isEmpty()

/**
 * Requête d'export transmise à l'hôte : méthode choisie par geste
 * explicite et instantané immuable exact de l'aperçu validé.
 * L'hôte doit revérifier empreinte et consentement, exporter les
 * octets de l'instantané tels quels ou refuser ; aucun exporteur
 * permissif de repli n'existe côté interface.
 */
data class DiagnosticsExportRequest(
    val method: DiagnosticsExportMethod,
    val snapshot: DiagnosticsExportSnapshot,
    /** Nom demandé, assaini et décidé par `ExportPolicy` Diagnostics. */
    val requestedFileName: String = "nuvia-diagnostics",
) {
    val previewGenerationId: Long get() = snapshot.previewGenerationId
    val previewFingerprint: String get() = snapshot.fingerprint
    /** Champs exacts de `ConfirmedPreview` Diagnostics, pour l'hôte. */
    val confirmedTotalBytes: Int get() = snapshot.totalBytes
    val confirmedLineCount: Int get() = snapshot.lineCount
}

/**
 * Export armé par un premier geste explicite, en attente de
 * confirmation distincte : sans confirmation, aucun export.
 * L'instantané est figé à l'armement ; tout changement d'aperçu
 * ou de consentement entre armement et confirmation = refus et
 * nouvelle validation exigée.
 */
data class ArmedDiagnosticsExport(
    val method: DiagnosticsExportMethod,
    val snapshot: DiagnosticsExportSnapshot,
    val requestedFileName: String = "nuvia-diagnostics",
    val approvedScopes: List<DiagnosticsConsentScopeUi> = emptyList(),
) {
    val previewGenerationId: Long get() = snapshot.previewGenerationId
    val previewFingerprint: String get() = snapshot.fingerprint
}

/**
 * Arme un export seulement si aperçu confirmé (génération +
 * empreinte), bundle non vide et consentement complet et valide ;
 * sinon `null` = refus, à afficher avec sa raison.
 */
fun armDiagnosticsExport(
    state: DiagnosticsUiState,
    method: DiagnosticsExportMethod,
    consentScopes: List<DiagnosticsConsentScopeUi> = emptyList(),
    nowMillis: Long = System.currentTimeMillis(),
    requestedFileName: String = "nuvia-diagnostics",
): ArmedDiagnosticsExport? {
    val ready = state as? DiagnosticsUiState.ReadyToShare ?: return null
    if (!state.canShare()) return null
    if (!diagnosticsConsentComplete(consentScopes, nowMillis)) return null
    val snapshot = ready.preview.snapshot() ?: return null
    if (snapshot.fingerprint != ready.confirmedFingerprint) {
        return null
    }
    return ArmedDiagnosticsExport(
        method, snapshot, requestedFileName,
        java.util.Collections.unmodifiableList(ArrayList(consentScopes)),
    )
}

/**
 * Confirmation explicite d'un export armé : produit la requête
 * seulement si l'aperçu courant est toujours exactement
 * l'identité canonique armée (génération + empreinte hôte)
 * et le consentement toujours complet et valide à cet instant ;
 * sinon `null` = refus. Une confirmation ne peut pas être
 * réutilisée pour un autre aperçu.
 */
fun confirmArmedDiagnosticsExport(
    state: DiagnosticsUiState,
    armed: ArmedDiagnosticsExport?,
    consentScopes: List<DiagnosticsConsentScopeUi> = emptyList(),
    nowMillis: Long = System.currentTimeMillis(),
): DiagnosticsExportRequest? {
    if (armed == null || armed.approvedScopes != consentScopes) return null
    val ready = state as? DiagnosticsUiState.ReadyToShare ?: return null
    if (!state.canShare()) return null
    if (!diagnosticsConsentComplete(consentScopes, nowMillis)) return null
    if (armed.previewGenerationId != ready.preview.previewGenerationId ||
        armed.snapshot != ready.preview.snapshot()
    ) {
        return null
    }
    return DiagnosticsExportRequest(
        method = armed.method,
        snapshot = armed.snapshot,
        requestedFileName = armed.requestedFileName,
    )
}
