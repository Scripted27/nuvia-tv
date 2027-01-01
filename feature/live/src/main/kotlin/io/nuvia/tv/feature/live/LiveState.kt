package io.nuvia.tv.feature.live

import io.nuvia.design.core.EngineAdvancedFocusTokens
import io.nuvia.design.core.EngineFocusTokens
import io.nuvia.design.core.EngineMediaState
import io.nuvia.design.core.EngineRenderProfileTokens
import io.nuvia.design.core.RenderCapabilities
import io.nuvia.design.core.resolve
import io.nuvia.tv.model.CapabilityStatus
import io.nuvia.tv.model.ConnectionStatus
import io.nuvia.tv.model.DeviceCapabilities
import io.nuvia.tv.model.InputDiscovery
import io.nuvia.tv.model.InputKind
import io.nuvia.tv.model.LiveInput

/**
 * Alignement NUV-AMA-003 sur la référence canonique Noisette PR #7,
 * prolongée par PR #10 (capacités OEM). PR #9 reste une réserve
 * comparative, sans fusion.
 *
 * `feature:live` n'importe jamais `platform:android` : l'hôte projette
 * les événements/restrictions/refus plateforme vers les types fermés
 * ci-dessous, possède la session et la surface, et ne transmet aucun
 * texte d'exception ni raison brute à l'interface.
 */
enum class LiveLoadingPhase { TUNING, BUFFERING }

sealed interface LiveSessionState {
    data object Idle : LiveSessionState
    data class Loading(
        val inputId: String,
        val phase: LiveLoadingPhase = LiveLoadingPhase.TUNING,
    ) : LiveSessionState
    data class Playing(
        val inputId: String,
        val width: Int? = null,
        val height: Int? = null,
    ) : LiveSessionState
    data class Paused(val inputId: String?) : LiveSessionState
    data class Disconnected(val inputId: String) : LiveSessionState
    /** Contenu bloqué par contrôle parental : affiché, jamais contourné. */
    data class Blocked(val inputId: String) : LiveSessionState
    data class Unavailable(
        val reason: LiveUnavailableReason,
        val inputId: String? = null,
    ) : LiveSessionState
    /** Erreur à raison fermée localisable ; aucun texte libre. */
    data class Error(
        val inputId: String?,
        val reason: LiveUnavailableReason,
    ) : LiveSessionState
}

/** Raisons fermées, localisables côté interface ; jamais d'exception brute. */
enum class LiveUnavailableReason {
    NO_USABLE_SOURCE,
    SOURCE_DISCONNECTED,
    PREVIEW_NOT_ELIGIBLE,
    PLATFORM_UNAVAILABLE,
    PROTECTED_CONTENT,
    PARENTAL_BLOCKED,
    WEAK_SIGNAL,
    INSUFFICIENT_RESOURCE,
    AUDIO_ONLY,
    CONNECTION_FAILED,
    NOT_PASSTHROUGH,
    HIDDEN_SOURCE,
    VIDEO_UNAVAILABLE,
}

/** Restriction vidéo projetée par l'hôte depuis la plateforme (PR #7/#10). */
enum class LiveVideoRestriction {
    NONE, NOT_CONNECTED, TUNING, BUFFERING, WEAK_SIGNAL, AUDIO_ONLY,
    PROTECTED_CAS, INSUFFICIENT_RESOURCE, STOPPED, UNKNOWN,
}

/** Événement de session projeté par l'hôte ; aucun type plateforme ici. */
sealed interface LiveHostEvent {
    val inputId: String
    /** Seul événement qui prouve la vidéo effective. */
    data class VideoAvailable(override val inputId: String) : LiveHostEvent
    data class VideoUnavailable(
        override val inputId: String,
        val restriction: LiveVideoRestriction,
    ) : LiveHostEvent
    data class VideoSizeChanged(
        override val inputId: String,
        val width: Int,
        val height: Int,
    ) : LiveHostEvent
    data class Disconnected(override val inputId: String) : LiveHostEvent
    data class ConnectionFailed(override val inputId: String) : LiveHostEvent
    data class ContentBlocked(override val inputId: String) : LiveHostEvent
    data class ContentAllowed(override val inputId: String) : LiveHostEvent
}

/** Refus de syntonisation projeté par l'hôte (refus typés PR #7). */
enum class LiveTuneRefusal {
    NOT_PASSTHROUGH, HIDDEN, NOT_CONNECTED, NOT_ELIGIBLE, RELEASED,
}

/**
 * Normalisation d'une session projetée par l'hôte (NUV-AMA-004) :
 * `Paused(null)` ne désigne aucune source, c'est un retour au repos,
 * jamais un état « en pause » sans entrée qui bloquerait le démarrage.
 */
fun normalizeLiveSession(session: LiveSessionState): LiveSessionState =
    if (session is LiveSessionState.Paused && session.inputId == null) {
        LiveSessionState.Idle
    } else {
        session
    }

/**
 * Session réellement active : chargement, lecture, pause sur une entrée
 * nommée, ou contenu bloqué. `Blocked` reste actif : sélectionner une
 * autre source exige l'arrêt explicite de la session bloquée, comme
 * pour la lecture. Déconnecté/erreur/indisponible ne bloquent rien.
 */
fun LiveSessionState.isActiveSession(): Boolean = when (this) {
    is LiveSessionState.Loading, is LiveSessionState.Playing,
    is LiveSessionState.Blocked -> true
    is LiveSessionState.Paused -> inputId != null
    else -> false
}

fun LiveSessionState.sessionInputId(): String? = when (this) {
    LiveSessionState.Idle -> null
    is LiveSessionState.Loading -> inputId
    is LiveSessionState.Playing -> inputId
    is LiveSessionState.Paused -> inputId
    is LiveSessionState.Disconnected -> inputId
    is LiveSessionState.Blocked -> inputId
    is LiveSessionState.Unavailable -> inputId
    is LiveSessionState.Error -> inputId
}

/**
 * État après une tentative de démarrage explicite. `RELEASED` est un
 * état de cycle de vie de l'hôte : il ne se surface jamais à
 * l'utilisateur, l'écran revient à [LiveSessionState.Idle].
 */
fun liveSessionForTuneAttempt(
    inputId: String,
    refusal: LiveTuneRefusal?,
): LiveSessionState = when (refusal) {
    null -> LiveSessionState.Loading(inputId)
    LiveTuneRefusal.RELEASED -> LiveSessionState.Idle
    LiveTuneRefusal.NOT_PASSTHROUGH ->
        LiveSessionState.Error(inputId, LiveUnavailableReason.NOT_PASSTHROUGH)
    LiveTuneRefusal.HIDDEN ->
        LiveSessionState.Error(inputId, LiveUnavailableReason.HIDDEN_SOURCE)
    LiveTuneRefusal.NOT_CONNECTED -> LiveSessionState.Disconnected(inputId)
    LiveTuneRefusal.NOT_ELIGIBLE ->
        LiveSessionState.Error(inputId, LiveUnavailableReason.PREVIEW_NOT_ELIGIBLE)
}

/**
 * Projection événement hôte -> état d'écran. Les événements d'une autre
 * entrée que la session courante sont ignorés (événements périmés).
 * `ContentAllowed` revient en chargement, jamais en lecture : seule
 * `VideoAvailable` prouve la vidéo.
 */
fun liveSessionForHostEvent(
    current: LiveSessionState,
    event: LiveHostEvent,
): LiveSessionState {
    val currentId = current.sessionInputId()
    if (currentId != null && event.inputId != currentId) return current
    if (current is LiveSessionState.Idle) return current
    return when (event) {
        is LiveHostEvent.VideoAvailable -> LiveSessionState.Playing(event.inputId)
        is LiveHostEvent.VideoSizeChanged -> {
            val playing = current as? LiveSessionState.Playing
            if (playing != null && playing.inputId == event.inputId) {
                playing.copy(width = event.width, height = event.height)
            } else {
                current
            }
        }
        is LiveHostEvent.Disconnected -> LiveSessionState.Disconnected(event.inputId)
        is LiveHostEvent.ConnectionFailed -> LiveSessionState.Error(
            event.inputId, LiveUnavailableReason.CONNECTION_FAILED,
        )
        is LiveHostEvent.ContentBlocked -> LiveSessionState.Blocked(event.inputId)
        is LiveHostEvent.ContentAllowed ->
            if (current is LiveSessionState.Blocked) {
                LiveSessionState.Loading(event.inputId)
            } else {
                current
            }
        is LiveHostEvent.VideoUnavailable ->
            liveSessionForVideoRestriction(event.inputId, event.restriction)
    }
}

/**
 * Source projetée par l'hôte pour l'écran. `LiveInput` (core:model)
 * perd le libellé réel et le type fin (S-Video/SCART écrasés en
 * composite, hint tuner absent) : l'hôte, seul à voir la plateforme,
 * fournit [label] et [detailedKindLabel] quand ils sont réellement
 * connus. `null` = non fourni, l'écran n'affirme alors que le type
 * du contrat commun. Deux HDMI restent ainsi distinguables quand la
 * plateforme les nomme.
 */
data class LiveSourceUi(
    val input: LiveInput,
    val label: String? = null,
    val detailedKindLabel: String? = null,
    /**
     * Faits fins projetés par l'hôte depuis la plateforme (NUV-AMA-004),
     * que `LiveInput` (core:model) ne porte pas : candidat aperçu réel
     * (passthrough + visible + connecté + éligible), entrée cachée par
     * le système, entrée passthrough. `null` = non projeté : l'écran
     * retombe alors sur les seuls faits du contrat commun, sans rien
     * affirmer. Une contradiction entre projection et contrat ne
     * propose jamais « Démarrer » (voir [canPreview]).
     */
    val previewCandidate: Boolean? = null,
    val hidden: Boolean? = null,
    val passthrough: Boolean? = null,
) {
    val id: String get() = input.id
    val kind: InputKind get() = input.kind
    val connection: ConnectionStatus get() = input.connection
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
        val inputs: List<LiveSourceUi>,
        val selectedInputId: String?,
        val session: LiveSessionState,
    ) : LiveUiState
}

fun resolveLiveUiState(
    capabilities: DeviceCapabilities,
    session: LiveSessionState = LiveSessionState.Idle,
    selectedInputId: String? = null,
    sourceLabels: Map<String, LiveSourceUi> = emptyMap(),
): LiveUiState {
    if (!capabilities.showLive) return LiveUiState.Hidden
    val ready = capabilities.discovery as? InputDiscovery.Ready
        ?: return LiveUiState.Hidden
    val actionable = ready.inputs.filter { it.actionable }.map { input ->
        val projected = sourceLabels[input.id]
        // La projection hôte ne remplace jamais les faits du contrat :
        // libellé, type fin et faits fins (candidat/cachée/passthrough)
        // sont repris, id et états restent ceux de DeviceCapabilities.
        LiveSourceUi(
            input = input,
            label = projected?.label?.takeIf { it.isNotBlank() },
            detailedKindLabel = projected?.detailedKindLabel
                ?.takeIf { it.isNotBlank() },
            previewCandidate = projected?.previewCandidate,
            hidden = projected?.hidden,
            passthrough = projected?.passthrough,
        )
    }.filter { it.hidden != true }
    // Une entrée cachée par le système n'est ni affichée ni sélectionnable :
    // si c'était la seule « actionnable », la section est masquée, en
    // cohérence avec le refus HIDDEN de la plateforme. `showLive`
    // (core:model) ne connaît pas ce fait fin : c'est ici qu'il se tranche.
    if (actionable.isEmpty()) return LiveUiState.Hidden
    // Sélection par défaut cohérente : première source réellement
    // démarrable, sinon premier repli constructeur, sinon première
    // entrée affichée. Une sélection mémorisée encore affichée prime.
    val selected = actionable.firstOrNull { it.id == selectedInputId }?.id
        ?: actionable.firstOrNull { it.canPreview() }?.id
        ?: actionable.firstOrNull { it.isFallbackOnly() }?.id
        ?: actionable.first().id
    // Une session qui vise une entrée disparue (ou devenue cachée)
    // devient une déconnexion explicite, jamais une image figée
    // présentée comme directe. `Paused(null)` retombe en Idle.
    val normalized = normalizeLiveSession(session)
    val sessionId = normalized.sessionInputId()
    val effectiveSession = when {
        sessionId == null -> normalized
        actionable.any { it.id == sessionId } -> normalized
        normalized is LiveSessionState.Loading ||
            normalized is LiveSessionState.Playing ||
            normalized is LiveSessionState.Paused ||
            normalized is LiveSessionState.Blocked ->
            LiveSessionState.Disconnected(sessionId)
        else -> normalized
    }
    return LiveUiState.Visible(actionable, selected, effectiveSession)
}

/** Aperçu vidéo dans la fenêtre : seulement si prouvé éligible et connecté. */
fun LiveInput.canPreview(): Boolean =
    preview == CapabilityStatus.AVAILABLE &&
        connection == ConnectionStatus.CONNECTED

/**
 * Aperçu démarrable, faits fins compris : une entrée cachée, non
 * passthrough ou déclarée non candidate par l'hôte n'est jamais
 * proposée « Démarrer », même si le contrat commun la dit éligible.
 * Non projeté (`null`) ne bloque pas : le contrat commun tranche seul.
 */
fun LiveSourceUi.canPreview(): Boolean =
    input.canPreview() &&
        previewCandidate != false &&
        hidden != true &&
        passthrough != false

/** Repli constructeur vérifié, sans aperçu : ouverture externe par l'hôte. */
fun LiveInput.isFallbackOnly(): Boolean =
    !canPreview() && manufacturerFallback == CapabilityStatus.AVAILABLE

/**
 * Repli constructeur affichable : jamais pour une entrée cachée.
 * Une entrée non passthrough (tuner) peut en revanche relever du
 * repli : c'est précisément son chemin d'ouverture.
 */
fun LiveSourceUi.isFallbackOnly(): Boolean =
    hidden != true && !canPreview() &&
        input.manufacturerFallback == CapabilityStatus.AVAILABLE

/**
 * Raison fermée pour laquelle « Démarrer » n'est pas proposé sur cette
 * source, `null` si elle est démarrable. L'écran affiche cette raison
 * au lieu d'un état de connexion muet.
 */
fun LiveSourceUi.startBlockReason(): LiveUnavailableReason? = when {
    canPreview() -> null
    hidden == true -> LiveUnavailableReason.HIDDEN_SOURCE
    passthrough == false -> LiveUnavailableReason.NOT_PASSTHROUGH
    previewCandidate == false -> LiveUnavailableReason.PREVIEW_NOT_ELIGIBLE
    input.connection != ConnectionStatus.CONNECTED ->
        LiveUnavailableReason.SOURCE_DISCONNECTED
    else -> LiveUnavailableReason.PREVIEW_NOT_ELIGIBLE
}

/**
 * Intention de sélection pendant une session. Règle arbitrée :
 * sélectionner est une intention seule, jamais un démarrage. Si une
 * autre source est en chargement/lecture, l'hôte arrête proprement la
 * session courante (il émet ensuite Idle) avant tout démarrage
 * explicite de la nouvelle source : aucune session orpheline côté UI,
 * aucun démarrage au focus ni à la sélection.
 */
data class LiveSelectionIntent(
    val selectedInputId: String,
    val startRequested: Boolean = false,
    val stopCurrentFirst: Boolean = false,
)

fun liveSelectionIntent(
    state: LiveUiState.Visible,
    inputId: String,
): LiveSelectionIntent? {
    if (state.inputs.none { it.id == inputId }) return null
    // Blocked compris : une session bloquée par le contrôle parental
    // reste une session, changer de source demande son arrêt d'abord.
    val session = normalizeLiveSession(state.session)
    val activeId = if (session.isActiveSession()) session.sessionInputId() else null
    return LiveSelectionIntent(
        selectedInputId = inputId,
        startRequested = false,
        stopCurrentFirst = activeId != null && activeId != inputId,
    )
}

/** Le démarrage explicite n'est proposé que hors session active. */
fun LiveUiState.Visible.canStartSelected(): Boolean {
    val selected = inputs.firstOrNull { it.id == selectedInputId } ?: return false
    return !normalizeLiveSession(session).isActiveSession() &&
        selected.canPreview()
}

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

/** Libellé affiché : libellé réel hôte, sinon type fin, sinon type commun. */
fun liveSourceLabel(source: LiveSourceUi): String =
    source.label ?: source.detailedKindLabel ?: liveInputLabel(source.input)

fun liveConnectionLabel(input: LiveInput): String = when (input.connection) {
    ConnectionStatus.CONNECTED -> "Connectée"
    ConnectionStatus.STANDBY -> "En veille"
    ConnectionStatus.DISCONNECTED -> "Déconnectée"
    ConnectionStatus.UNKNOWN -> "État inconnu"
}

fun liveConnectionLabel(source: LiveSourceUi): String =
    liveConnectionLabel(source.input)

/** Description TalkBack unique : « Live TV, HDMI 2, Connectée ». */
fun liveContentDescription(source: LiveSourceUi): String =
    "Live TV, ${liveSourceLabel(source)}, ${liveConnectionLabel(source)}"

fun liveContentDescription(input: LiveInput): String =
    liveContentDescription(LiveSourceUi(input))

/** Message localisable d'une raison fermée ; aucun texte plateforme. */
fun liveReasonLabel(reason: LiveUnavailableReason): String = when (reason) {
    LiveUnavailableReason.NO_USABLE_SOURCE -> "Aucune source utilisable."
    LiveUnavailableReason.SOURCE_DISCONNECTED -> "Source déconnectée."
    LiveUnavailableReason.PREVIEW_NOT_ELIGIBLE ->
        "Aperçu non éligible sur cette source."
    LiveUnavailableReason.PLATFORM_UNAVAILABLE -> "Plateforme indisponible."
    LiveUnavailableReason.PROTECTED_CONTENT ->
        "Contenu protégé : la vidéo ne peut pas être affichée ici."
    LiveUnavailableReason.PARENTAL_BLOCKED ->
        "Contenu bloqué par le contrôle parental."
    LiveUnavailableReason.WEAK_SIGNAL -> "Signal trop faible."
    LiveUnavailableReason.INSUFFICIENT_RESOURCE ->
        "Ressources insuffisantes pour afficher cette source."
    LiveUnavailableReason.AUDIO_ONLY ->
        "Source audio uniquement, aucune vidéo à afficher."
    LiveUnavailableReason.CONNECTION_FAILED -> "Connexion à la source impossible."
    LiveUnavailableReason.NOT_PASSTHROUGH ->
        "Cette source ne peut pas être affichée dans l'accueil."
    LiveUnavailableReason.HIDDEN_SOURCE -> "Source masquée par le système."
    LiveUnavailableReason.VIDEO_UNAVAILABLE -> "Vidéo indisponible pour le moment."
}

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

/**
 * Transition de visibilité de la section : vrai seulement au passage
 * Visible -> Hidden, moment où l'appelant doit restaurer le focus sur
 * son voisin stable. Hidden -> Hidden n'émet rien.
 */
fun liveSectionJustHidden(previousVisible: Boolean, state: LiveUiState): Boolean =
    previousVisible && state is LiveUiState.Hidden

/**
 * Présentation du cadre média moteur (`EngineMediaFrame`, référence
 * épinglée `f1311d8`) pour une session : état moteur + message localisé
 * porté par l'overlay du cadre (spinner, badge pause).
 */
data class LiveMediaFramePresentation(
    val state: EngineMediaState,
    val stateMessage: String? = null,
)

/**
 * Mapping pur session Live -> cadre média moteur (NUV-AMA-004 lot B).
 *
 * Fenêtre présente seulement quand une surface hôte a un sens :
 * chargement (spinner), lecture (aucun overlay), pause sur une entrée
 * nommée (badge). `null` = fenêtre absente, jamais un overlay opaque
 * moteur : `Blocked` (contrôle parental), `Disconnected`, `Error`,
 * `Unavailable` et `Idle` gardent leur message unique hors fenêtre
 * dans la section, sans double message ni cadre `ERROR`/`UNAVAILABLE`
 * qui masquerait la raison fermée localisée. `Paused(null)` est un
 * retour au repos (voir [normalizeLiveSession]) : pas de fenêtre.
 */
fun LiveSessionState.liveMediaFramePresentation():
    LiveMediaFramePresentation? = when (this) {
    is LiveSessionState.Loading -> when (phase) {
        LiveLoadingPhase.TUNING -> LiveMediaFramePresentation(
            EngineMediaState.LOADING, "Démarrage de la source…",
        )
        LiveLoadingPhase.BUFFERING -> LiveMediaFramePresentation(
            EngineMediaState.BUFFERING, "Mise en mémoire tampon…",
        )
    }
    is LiveSessionState.Playing ->
        LiveMediaFramePresentation(EngineMediaState.PRESENTING)
    is LiveSessionState.Paused -> if (inputId == null) {
        null
    } else {
        LiveMediaFramePresentation(
            EngineMediaState.PAUSED, "Aperçu en pause.",
        )
    }
    LiveSessionState.Idle, is LiveSessionState.Blocked,
    is LiveSessionState.Disconnected, is LiveSessionState.Error,
    is LiveSessionState.Unavailable -> null
}

/**
 * La fenêtre vidéo existe exactement quand le cadre média a une
 * présentation : chargement, lecture prouvée, pause sur entrée nommée.
 * Source unique : [liveMediaFramePresentation].
 */
fun LiveSessionState.showsWindow(): Boolean =
    liveMediaFramePresentation() != null

/** Colonnes du sélecteur selon la largeur logique (720p/1080p/4K). */
fun liveSelectorColumnsForWidthDp(widthDp: Int): Int = when {
    widthDp < 960 -> 3
    widthDp < 1600 -> 4
    else -> 6
}

/** Restriction vidéo -> état d'écran, partagée événements et projection. */
fun liveSessionForVideoRestriction(
    inputId: String,
    restriction: LiveVideoRestriction,
): LiveSessionState = when (restriction) {
    LiveVideoRestriction.TUNING ->
        LiveSessionState.Loading(inputId, LiveLoadingPhase.TUNING)
    LiveVideoRestriction.BUFFERING ->
        LiveSessionState.Loading(inputId, LiveLoadingPhase.BUFFERING)
    LiveVideoRestriction.NOT_CONNECTED -> LiveSessionState.Disconnected(inputId)
    LiveVideoRestriction.STOPPED -> LiveSessionState.Idle
    LiveVideoRestriction.AUDIO_ONLY -> LiveSessionState.Error(
        inputId, LiveUnavailableReason.AUDIO_ONLY,
    )
    LiveVideoRestriction.PROTECTED_CAS -> LiveSessionState.Error(
        inputId, LiveUnavailableReason.PROTECTED_CONTENT,
    )
    LiveVideoRestriction.WEAK_SIGNAL -> LiveSessionState.Error(
        inputId, LiveUnavailableReason.WEAK_SIGNAL,
    )
    LiveVideoRestriction.INSUFFICIENT_RESOURCE -> LiveSessionState.Error(
        inputId, LiveUnavailableReason.INSUFFICIENT_RESOURCE,
    )
    LiveVideoRestriction.NONE, LiveVideoRestriction.UNKNOWN ->
        LiveSessionState.Error(inputId, LiveUnavailableReason.VIDEO_UNAVAILABLE)
}

/**
 * Projection unique de la machine de session plateforme (NUV-AMA-004).
 *
 * La plateforme possède sa machine (`TvViewState`, hors périmètre) ;
 * l'hôte ne doit pas en maintenir une seconde traduction divergente
 * dans le module `app` : il projette chaque état plateforme vers ce type
 * fermé, champ pour champ, et [liveSessionForHostProjection] est la
 * seule conversion vers l'état d'écran. Aucun type plateforme n'entre
 * ici, aucune raison brute non plus.
 */
sealed interface LiveHostSessionProjection {
    data object Idle : LiveHostSessionProjection
    data class Refused(
        val inputId: String,
        val refusal: LiveTuneRefusal,
    ) : LiveHostSessionProjection
    data class Tuning(val inputId: String) : LiveHostSessionProjection
    data class VideoAvailable(
        val inputId: String,
        val width: Int? = null,
        val height: Int? = null,
    ) : LiveHostSessionProjection
    data class VideoUnavailable(
        val inputId: String,
        val restriction: LiveVideoRestriction,
    ) : LiveHostSessionProjection
    data class Disconnected(val inputId: String) : LiveHostSessionProjection
    data class ConnectionFailed(val inputId: String) : LiveHostSessionProjection
    data class ContentBlocked(val inputId: String) : LiveHostSessionProjection
    data class Paused(val inputId: String?) : LiveHostSessionProjection
    data object Released : LiveHostSessionProjection
}

/**
 * Conversion unique projection hôte -> état d'écran. `Released` et
 * `Paused(null)` retombent en [LiveSessionState.Idle] ; un refus de
 * syntonisation garde sa raison fermée via [liveSessionForTuneAttempt].
 * Seule `VideoAvailable` produit `Playing`.
 */
fun liveSessionForHostProjection(
    projection: LiveHostSessionProjection,
): LiveSessionState = when (projection) {
    LiveHostSessionProjection.Idle -> LiveSessionState.Idle
    LiveHostSessionProjection.Released -> LiveSessionState.Idle
    is LiveHostSessionProjection.Refused ->
        liveSessionForTuneAttempt(projection.inputId, projection.refusal)
    is LiveHostSessionProjection.Tuning ->
        LiveSessionState.Loading(projection.inputId)
    is LiveHostSessionProjection.VideoAvailable -> LiveSessionState.Playing(
        projection.inputId, projection.width, projection.height,
    )
    is LiveHostSessionProjection.VideoUnavailable ->
        liveSessionForVideoRestriction(projection.inputId, projection.restriction)
    is LiveHostSessionProjection.Disconnected ->
        LiveSessionState.Disconnected(projection.inputId)
    is LiveHostSessionProjection.ConnectionFailed -> LiveSessionState.Error(
        projection.inputId, LiveUnavailableReason.CONNECTION_FAILED,
    )
    is LiveHostSessionProjection.ContentBlocked ->
        LiveSessionState.Blocked(projection.inputId)
    is LiveHostSessionProjection.Paused ->
        normalizeLiveSession(LiveSessionState.Paused(projection.inputId))
}

/**
 * Purge des requesters de focus des entrées disparues : la map de
 * l'écran est une `mutableMapOf` ordinaire (hors snapshot Compose),
 * purgée à chaque changement de liste pour ne pas retenir des
 * requesters orphelins ni restaurer vers une carte absente.
 */
fun <T> pruneLiveFocusRequesters(
    requesters: MutableMap<String, T>,
    liveInputIds: Collection<String>,
) {
    val live = liveInputIds.toSet()
    requesters.keys.retainAll(live)
}

/**
 * Restauration de focus bornée : une première demande après layout,
 * un seul nouvel essai après une frame supplémentaire si elle échoue,
 * puis repli explicite chez l'appelant. Jamais de boucle de demandes.
 */
data class FocusRestoreRetryPolicy(val maxAttempts: Int = 2) {
    init { require(maxAttempts in 1..2) }

    /** [attempt] est 1-based : vrai si un nouvel essai est encore permis. */
    fun shouldRetry(attempt: Int, succeeded: Boolean): Boolean =
        !succeeded && attempt < maxAttempts
}

/**
 * Pont focus premium Live (lot C) : même règle qu'Applications —
 * profil explicite résolu contre les capacités, converti par
 * `toEngineFocusTokens`, cartes avec leur focus propre (aucun
 * EngineFocusFrame autour d'EngineCard). Sans profil, tokens hôte.
 */
fun livePremiumFocusTokens(
    renderProfile: EngineRenderProfileTokens?,
    capabilities: RenderCapabilities,
    fallback: EngineFocusTokens,
): EngineFocusTokens = renderProfile
    ?.resolve(capabilities)
    ?.focus
    ?.toEngineFocusTokens()
    ?: fallback

fun livePremiumHaloWidthDp(
    renderProfile: EngineRenderProfileTokens?,
    capabilities: RenderCapabilities,
): Float = renderProfile?.resolve(capabilities)?.focus?.haloWidthDp
    ?: EngineAdvancedFocusTokens().haloWidthDp

fun liveRowContentPaddingDp(currentDp: Int, haloWidthDp: Float): Int =
    maxOf(currentDp, kotlin.math.ceil(haloWidthDp).toInt())
