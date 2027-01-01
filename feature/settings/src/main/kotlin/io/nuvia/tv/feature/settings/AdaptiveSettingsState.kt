package io.nuvia.tv.feature.settings

import io.nuvia.tv.model.CapabilityStatus
import io.nuvia.tv.model.DeviceCapabilities
import io.nuvia.tv.model.SettingsKind

/**
 * Réglages adaptatifs (NUV-AMA-003) : rubriques constructeur, Live,
 * diagnostics et intégration ADB uniquement si les capacités réelles
 * les déclarent. Absence totale sinon, aucune capacité inventée.
 */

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

    data class Manufacturer(val kind: SettingsKind) : AdaptiveSettingsEntry {
        override val id: String get() = "manufacturer:${kind.name.lowercase()}"
        override val label: String get() = manufacturerSettingsLabel(kind)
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

fun manufacturerSettingsLabel(kind: SettingsKind): String = when (kind) {
    SettingsKind.SYSTEM -> "Système du constructeur"
    SettingsKind.DISPLAY -> "Image du constructeur"
    SettingsKind.SOUND -> "Son du constructeur"
    SettingsKind.SOURCES -> "Sources du constructeur"
    SettingsKind.OEM_IMAGE -> "Réglages image constructeur"
    SettingsKind.PROJECTION -> "Projection du constructeur"
    SettingsKind.DEVELOPER -> "Options développeur du constructeur"
}

/**
 * Rubriques réellement affichées, dans l'ordre D-pad.
 * - Live : seulement si `showLive` (ADR : masquage total sinon).
 * - Constructeur : seulement les [SettingsKind] déclarés résolus par
 *   la plateforme (NUV-NOI-006), jamais devinés depuis la marque.
 * - Diagnostics : seulement si l'état fourni n'est pas indisponible
 *   ou si les capacités étendues sont déclarées disponibles.
 * - ADB : seulement si l'intégration optionnelle est proposée par
 *   l'hôte ; jamais imposée, l'APK standard reste complet sans elle.
 */
fun adaptiveSettingsEntries(
    capabilities: DeviceCapabilities,
    diagnostics: DiagnosticsUiState = DiagnosticsUiState.Unavailable,
    adb: AdbIntegrationUiState = AdbIntegrationUiState.NotOffered,
): List<AdaptiveSettingsEntry> {
    val entries = mutableListOf<AdaptiveSettingsEntry>()
    entries += SettingsEntry.entries.map { AdaptiveSettingsEntry.Base(it) }
    if (capabilities.showLive) entries += AdaptiveSettingsEntry.Live
    entries += capabilities.settings
        .sortedBy { it.ordinal }
        .map { AdaptiveSettingsEntry.Manufacturer(it) }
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
 * Interface diagnostics (états fournis par Lumo, NUV-LUM-003).
 * Préparation et partage seulement sur action explicite de
 * l'utilisateur, aperçu expurgé avant partage, aucun envoi
 * automatique, aucun secret affiché ni journalisé ici.
 */
sealed interface DiagnosticsUiState {
    data object Unavailable : DiagnosticsUiState
    data object Idle : DiagnosticsUiState
    data object Preparing : DiagnosticsUiState
    data class ReadyToShare(
        /** Lignes d'aperçu déjà expurgées par le fournisseur. */
        val previewLines: List<String>,
        val eventCount: Int,
    ) : DiagnosticsUiState {
        init { require(eventCount >= 0) }
    }
    data object Sharing : DiagnosticsUiState
    data class Error(val message: String) : DiagnosticsUiState
}

/** Le partage n'est possible qu'après préparation et aperçu. */
fun DiagnosticsUiState.canShare(): Boolean =
    this is DiagnosticsUiState.ReadyToShare

fun DiagnosticsUiState.canPrepare(): Boolean =
    this is DiagnosticsUiState.Idle || this is DiagnosticsUiState.Error

/**
 * Interface d'intégration avancée ADB (NUV-LUM-004), facultative et
 * non coercitive : proposée seulement par l'hôte, consentement
 * explicite, révocable, aucun code ni secret affiché dans l'écran,
 * aucun ADB direct depuis l'interface.
 */
sealed interface AdbIntegrationUiState {
    /** Non proposée sur cet appareil : rubrique absente. */
    data object NotOffered : AdbIntegrationUiState
    /** Proposée, non activée : l'application reste complète sans elle. */
    data object OfferedOptional : AdbIntegrationUiState
    /** Consentement demandé à l'utilisateur, en attente de sa réponse. */
    data object ConsentRequired : AdbIntegrationUiState
    /** Accès vérifié réellement accordé (pas seulement ADB activé). */
    data object EnabledVerified : AdbIntegrationUiState
    data object Revoked : AdbIntegrationUiState
    data class Unavailable(val reason: String) : AdbIntegrationUiState
}

fun AdbIntegrationUiState.canRequestConsent(): Boolean =
    this is AdbIntegrationUiState.OfferedOptional ||
        this is AdbIntegrationUiState.Revoked

fun AdbIntegrationUiState.canRevoke(): Boolean =
    this is AdbIntegrationUiState.EnabledVerified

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
