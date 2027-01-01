package io.nuvia.tv.feature.live

import io.nuvia.tv.model.CapabilityStatus
import io.nuvia.tv.model.ConnectionStatus
import io.nuvia.tv.model.DeviceCapabilities
import io.nuvia.tv.model.InputDiscovery
import io.nuvia.tv.model.InputKind
import io.nuvia.tv.model.LiveInput

/**
 * État de session Live fourni par l'hôte (NUV-AMA-003).
 *
 * Interface provisoire documentée : la session réelle (TIF/TvView,
 * NUV-NOI-005) appartient à la plateforme et à l'hôte `app`.
 * L'interface n'envoie que des intentions et affiche l'état reçu ;
 * elle ne crée ni session, ni surface, ni accès tuner.
 */
sealed interface LiveSessionState {
    data object Idle : LiveSessionState
    data class Loading(val inputId: String) : LiveSessionState
    data class Playing(val inputId: String) : LiveSessionState
    data class Disconnected(val inputId: String) : LiveSessionState
    data class Unavailable(val reason: LiveUnavailableReason) : LiveSessionState
    data class Error(val inputId: String?, val message: String) : LiveSessionState
}

/** Raisons fermées, localisables côté interface ; jamais d'exception brute. */
enum class LiveUnavailableReason {
    NO_USABLE_SOURCE,
    SOURCE_DISCONNECTED,
    PREVIEW_NOT_ELIGIBLE,
    PLATFORM_UNAVAILABLE,
}

/**
 * État d'écran Live dérivé des capacités réelles.
 *
 * ADR adaptive-devices : sans source utilisable ou repli constructeur
 * vérifié, l'UI Live est entièrement masquée ([Hidden]), y compris
 * dans les réglages. Inconnu n'est pas « non pris en charge », mais
 * n'affiche rien non plus tant que rien n'est prouvé.
 */
sealed interface LiveUiState {
    data object Hidden : LiveUiState
    data class Visible(
        /** Entrées actionnables uniquement ; les autres sont absentes. */
        val inputs: List<LiveInput>,
        val selectedInputId: String?,
        val session: LiveSessionState,
    ) : LiveUiState
}

fun resolveLiveUiState(
    capabilities: DeviceCapabilities,
    session: LiveSessionState = LiveSessionState.Idle,
    selectedInputId: String? = null,
): LiveUiState {
    if (!capabilities.showLive) return LiveUiState.Hidden
    val ready = capabilities.discovery as? InputDiscovery.Ready
        ?: return LiveUiState.Hidden
    val actionable = ready.inputs.filter { it.actionable }
    if (actionable.isEmpty()) return LiveUiState.Hidden
    val selected = actionable.firstOrNull { it.id == selectedInputId }?.id
        ?: actionable.first().id
    // Une session qui vise une entrée disparue devient une déconnexion
    // explicite, jamais une image figée présentée comme directe.
    val effectiveSession = when (session) {
        is LiveSessionState.Loading ->
            if (actionable.any { it.id == session.inputId }) session
            else LiveSessionState.Disconnected(session.inputId)
        is LiveSessionState.Playing ->
            if (actionable.any { it.id == session.inputId }) session
            else LiveSessionState.Disconnected(session.inputId)
        else -> session
    }
    return LiveUiState.Visible(actionable, selected, effectiveSession)
}

/** Aperçu vidéo dans la fenêtre : seulement si prouvé éligible et connecté. */
fun LiveInput.canPreview(): Boolean =
    preview == CapabilityStatus.AVAILABLE &&
        connection == ConnectionStatus.CONNECTED

/** Repli constructeur vérifié, sans aperçu : ouverture externe par l'hôte. */
fun LiveInput.isFallbackOnly(): Boolean =
    !canPreview() && manufacturerFallback == CapabilityStatus.AVAILABLE

fun liveInputLabel(input: LiveInput): String = when (input.kind) {
    InputKind.HDMI -> "HDMI"
    InputKind.VGA -> "VGA"
    InputKind.DVI -> "DVI"
    InputKind.DISPLAY_PORT -> "DisplayPort"
    InputKind.COMPONENT -> "Composante"
    InputKind.COMPOSITE -> "Composite"
    InputKind.TUNER -> "Tuner"
    InputKind.OTHER -> "Source"
}

fun liveConnectionLabel(input: LiveInput): String = when (input.connection) {
    ConnectionStatus.CONNECTED -> "Connectée"
    ConnectionStatus.STANDBY -> "En veille"
    ConnectionStatus.DISCONNECTED -> "Déconnectée"
    ConnectionStatus.UNKNOWN -> "État inconnu"
}

/** Description TalkBack unique : « Live TV, HDMI, Connectée ». */
fun liveContentDescription(input: LiveInput): String =
    "Live TV, ${liveInputLabel(input)}, ${liveConnectionLabel(input)}"

fun liveFocusKey(inputId: String): String = "live:$inputId"

/** Clés focalisables du sélecteur, dans l'ordre affiché. */
fun liveFocusKeys(state: LiveUiState): List<String> = when (state) {
    LiveUiState.Hidden -> emptyList()
    is LiveUiState.Visible -> state.inputs.map { liveFocusKey(it.id) }
}

/**
 * Restauration de focus du sélecteur : entrée mémorisée si elle existe
 * encore, sinon voisine qui a pris sa place, sinon première, sinon
 * aucune (section masquée : le focus revient à l'appelant).
 */
fun restoreLiveFocusIndex(
    keys: List<String>,
    rememberedKey: String?,
    rememberedIndex: Int,
): Int? {
    if (keys.isEmpty()) return null
    val exact = keys.indexOf(rememberedKey)
    if (exact >= 0) return exact
    return rememberedIndex.coerceIn(0, keys.lastIndex)
}

/**
 * Cible de focus quand la fenêtre vidéo disparaît (déconnexion,
 * disparition de la capacité, fin de session) : la carte de la source
 * concernée si elle reste affichée, sinon la première carte restante,
 * sinon `null` — l'accueil restaure alors son propre voisin stable
 * (héros/favoris), jamais un focus perdu.
 */
fun focusKeyAfterWindowGone(
    state: LiveUiState,
    goneInputId: String?,
): String? {
    val keys = liveFocusKeys(state)
    if (keys.isEmpty()) return null
    val exact = goneInputId?.let { liveFocusKey(it) }
    return if (exact != null && exact in keys) exact else keys.first()
}

/** La fenêtre vidéo n'existe que pendant chargement/lecture prouvés. */
fun LiveSessionState.showsWindow(): Boolean =
    this is LiveSessionState.Loading || this is LiveSessionState.Playing

/** Colonnes du sélecteur selon la largeur logique (720p/1080p/4K). */
fun liveSelectorColumnsForWidthDp(widthDp: Int): Int = when {
    widthDp < 960 -> 3
    widthDp < 1600 -> 4
    else -> 6
}
