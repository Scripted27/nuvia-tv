package io.nuvia.tv.feature.settings

import io.nuvia.tv.model.CapabilityStatus
import io.nuvia.tv.model.DeviceCapabilities
import io.nuvia.tv.model.SettingsKind

/**
 * Réglages adaptatifs (NUV-AMA-003, alignés PR #7/#10 Noisette et
 * contrats Lumo PR #5 diagnostics / PR #6 provisionnement) :
 * rubriques constructeur, Live, diagnostics et intégration avancée
 * uniquement si les capacités réelles les déclarent. Absence totale
 * sinon, aucune capacité inventée, aucun type plateforme importé :
 * l'hôte projette inventaire OEM et contrats Lumo vers ces états.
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
    if (manufacturerEntries.isNotEmpty()) {
        entries += manufacturerEntries
            .filter { it.offerable }
            .sortedWith(compareBy({ it.kind.ordinal }, { it.id }))
            .map {
                AdaptiveSettingsEntry.Manufacturer(it.kind, it.quality, it.id)
            }
    } else {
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
 * Aperçu diagnostics projeté par l'hôte depuis le contrat Lumo
 * (ExportPreview, PR #5) : contenu exact déjà anonymisé, sections
 * incluses et exclues par conception toujours explicites.
 */
data class DiagnosticsPreviewUi(
    val eventCount: Int,
    val errorCount: Int,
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
    /** Lignes d'aperçu déjà expurgées par le fournisseur. */
    val previewLines: List<String> = emptyList(),
) {
    init {
        require(eventCount >= 0 && errorCount >= 0 && logcatLineCount >= 0)
        require(droppedEventCount >= 0)
    }

    val totalCount: Int get() = eventCount + errorCount + logcatLineCount
}

/** Méthode d'export explicite (contrat Lumo) : destination choisie par l'utilisateur. */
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

fun diagnosticsErrorLabel(reason: DiagnosticsErrorReason): String = when (reason) {
    DiagnosticsErrorReason.PREPARATION_FAILED ->
        "Préparation impossible pour le moment."
    DiagnosticsErrorReason.EMPTY_BUNDLE -> "Aucun événement à exporter."
    DiagnosticsErrorReason.EXPORT_REJECTED -> "Export refusé."
    DiagnosticsErrorReason.UNAVAILABLE -> "Diagnostics indisponibles."
}

/**
 * Interface diagnostics alignée sur le contrat Lumo PR #5 :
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
    ) : DiagnosticsUiState
    data object Sharing : DiagnosticsUiState
    data class Error(val reason: DiagnosticsErrorReason) : DiagnosticsUiState
}

/** Partage seulement après préparation, aperçu non vide et confirmation. */
fun DiagnosticsUiState.canShare(): Boolean =
    this is DiagnosticsUiState.ReadyToShare &&
        previewConfirmed && preview.totalCount > 0

fun DiagnosticsUiState.canConfirmPreview(): Boolean =
    this is DiagnosticsUiState.ReadyToShare && !previewConfirmed

fun confirmDiagnosticsPreview(state: DiagnosticsUiState): DiagnosticsUiState =
    if (state is DiagnosticsUiState.ReadyToShare) {
        state.copy(previewConfirmed = true)
    } else {
        state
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
 * provisionnement Lumo PR #6 : mode classique par défaut complet,
 * provisionnement externe facultatif, consenti, borné en périmètre
 * et en durée, révocable, retour au classique toujours possible.
 * Aucun code d'appairage ni secret affiché, aucun ADB direct ici ;
 * un droit n'est « vérifié » qu'après mesure réelle sur l'appareil,
 * jamais depuis le seul réglage ADB.
 */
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
        val expiresAtMillis: Long? = null,
    ) : AdbIntegrationUiState {
        init { require(consentedPermissions.isNotEmpty()) }
    }
    data object Revoked : AdbIntegrationUiState
    /** Retour au mode classique : l'état normal, pas une dégradation. */
    data object ReturnedToClassic : AdbIntegrationUiState
    data class Unavailable(val reason: AdbUnavailableReason) :
        AdbIntegrationUiState
}

fun AdbIntegrationUiState.canRequestConsent(): Boolean =
    this is AdbIntegrationUiState.OfferedOptional ||
        this is AdbIntegrationUiState.ReturnedToClassic

fun AdbIntegrationUiState.canRevoke(): Boolean =
    this is AdbIntegrationUiState.ConsentedVerified ||
        this is AdbIntegrationUiState.PairingPending

fun AdbIntegrationUiState.canReturnToClassic(): Boolean =
    this is AdbIntegrationUiState.Revoked ||
        this is AdbIntegrationUiState.ConsentedVerified ||
        this is AdbIntegrationUiState.PairingPending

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
