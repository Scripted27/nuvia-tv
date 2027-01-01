package io.nuvia.tv.feature.live

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.nuvia.design.core.DesignTokens
import io.nuvia.design.core.EngineFocusTokens
import io.nuvia.design.ui.EngineButton
import io.nuvia.design.ui.EngineCard
import io.nuvia.design.ui.EngineErrorState
import io.nuvia.design.ui.EngineLoadingState
import io.nuvia.design.ui.EnginePanel
import io.nuvia.design.ui.EngineText
import io.nuvia.design.ui.EngineUnavailableState
import io.nuvia.tv.model.LiveInput

/**
 * Section Live TV adaptative (NUV-AMA-003, alignée PR #7/#10 Noisette).
 *
 * - [LiveUiState.Hidden] ne compose aucune rubrique : absence totale
 *   (cas MiBox), aucun arrêt D-pad fantôme. L'état de restauration est
 *   hissé au-dessus du retour Hidden pour émettre [onFocusRestore] au
 *   passage Visible -> Hidden.
 * - Le focus et la sélection ne démarrent jamais une source :
 *   sélection = intention seule, démarrage explicite hors session
 *   active, arrêt propre émis par l'hôte (Idle). La session et la
 *   surface appartiennent à l'hôte/plateforme.
 * - La fenêtre vidéo est un slot fourni par l'hôte ([videoSlot]) :
 *   `feature:live` ne crée ni TvView ni session TIF. `EngineMediaFrame`
 *   ne sera consommé que dans son API réelle stabilisée et épinglée
 *   (PIS-004) ; en attendant, libellé et état sont sous la fenêtre,
 *   jamais en surimpression non garantie au-dessus de la surface.
 * - Focus : requesters stables par id (map ordinaire hors snapshot,
 *   purgée des entrées disparues), focus initial désarmé dès le
 *   premier focus reçu sur n'importe quelle carte et jamais réarmé par
 *   un changement de liste, défilement seulement à la première
 *   composition ou sur demande explicite de restauration, résultat
 *   booléen de `requestFocus()` respecté avec repli [onFocusRestore].
 * - Arbitrage du focus initial (NUV-AMA-004) : [requestInitialFocus]
 *   vaut `false` par défaut. Composée dans l'accueil, la section ne
 *   concurrence jamais le demandeur unique de l'écran hôte ; l'hôte
 *   ne l'arme que lorsque Live est l'écran principal.
 */
@Composable
fun LiveSection(
    state: LiveUiState,
    tokens: DesignTokens = DesignTokens(),
    focusTokens: EngineFocusTokens = EngineFocusTokens(),
    rememberedInputId: String? = null,
    rememberedIndex: Int = 0,
    /** Armé par l'hôte seulement si Live est l'écran principal. */
    requestInitialFocus: Boolean = false,
    /** Demande explicite de restauration (retour HOME) : clé live:<id>. */
    focusRestoreRequestKey: String? = null,
    onSelectInput: (LiveInput) -> Unit = {},
    onStartPreview: (LiveInput) -> Unit = {},
    onOpenManufacturerFallback: (LiveInput) -> Unit = {},
    onStopPreview: () -> Unit = {},
    onRetry: ((LiveInput) -> Unit)? = null,
    onFocusRestore: (String?) -> Unit = {},
    onFocusedInputChanged: (inputId: String, index: Int) -> Unit = { _, _ -> },
    videoSlot: @Composable (LiveInput, Modifier) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    // État hissé au-dessus du retour Hidden : sans cela, la disparition
    // de la section emporterait la restauration avec elle.
    var wasVisible by remember { mutableStateOf(false) }
    var windowInputId by remember { mutableStateOf<String?>(null) }
    val cardFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val listState = rememberLazyListState()

    LaunchedEffect(state) {
        if (liveSectionJustHidden(wasVisible, state)) {
            windowInputId = null
            // Section entière disparue : l'accueil restaure son voisin.
            onFocusRestore(null)
        }
        wasVisible = state is LiveUiState.Visible
    }

    if (state !is LiveUiState.Visible) return
    val selected = state.inputs.firstOrNull { it.id == state.selectedInputId }
        ?: state.inputs.first()
    // Paused(null) projeté tel quel par un hôte non normalisé = repos.
    val session = normalizeLiveSession(state.session)
    val inputIds = state.inputs.map { it.id }
    LaunchedEffect(inputIds) {
        pruneLiveFocusRequesters(cardFocusRequesters, inputIds)
    }

    // Restauration quand la fenêtre disparaît : défiler jusqu'à la
    // carte cible (possiblement hors écran), puis demander le focus en
    // respectant le booléen retourné ; échec = repli appelant.
    LaunchedEffect(session) {
        when (session) {
            is LiveSessionState.Loading -> windowInputId = session.inputId
            is LiveSessionState.Playing -> windowInputId = session.inputId
            else -> {
                val gone = windowInputId
                if (gone != null) {
                    windowInputId = null
                    val targetKey = focusKeyAfterWindowGone(state, gone)
                    val targetId = targetKey?.removePrefix("live:")
                    val targetIndex = state.inputs.indexOfFirst { it.id == targetId }
                    if (targetIndex >= 0) {
                        listState.scrollToItem(targetIndex)
                    }
                    val requester = targetId?.let {
                        cardFocusRequesters.getOrPut(it) { FocusRequester() }
                    }
                    val restored = requester?.let {
                        requestFocusAfterLayout(it)
                    } ?: false
                    if (!restored) onFocusRestore(targetKey)
                }
            }
        }
    }

    // Restauration explicite demandée par l'hôte (retour HOME) : seule
    // cause de défilement après la première composition, avec la
    // disparition de fenêtre ci-dessus.
    LaunchedEffect(focusRestoreRequestKey) {
        val key = focusRestoreRequestKey ?: return@LaunchedEffect
        val targetId = key.removePrefix("live:")
        val targetIndex = state.inputs.indexOfFirst { it.id == targetId }
        if (targetIndex < 0) {
            onFocusRestore(null)
            return@LaunchedEffect
        }
        listState.scrollToItem(targetIndex)
        val requester = cardFocusRequesters.getOrPut(targetId) { FocusRequester() }
        val restored = requestFocusAfterLayout(requester)
        if (!restored) onFocusRestore(key)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        EngineText(text = "Live TV", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(10.dp))
        LiveSourceSelector(
            inputs = state.inputs,
            selectedInputId = selected.id,
            focusTokens = focusTokens,
            rememberedInputId = rememberedInputId,
            rememberedIndex = rememberedIndex,
            requestInitialFocus = requestInitialFocus,
            listState = listState,
            cardFocusRequesters = cardFocusRequesters,
            onSelectInput = { source -> onSelectInput(source.input) },
            onFocusedInputChanged = onFocusedInputChanged,
        )
        Spacer(Modifier.height(12.dp))
        when (session) {
            LiveSessionState.Idle -> {
                Row {
                    if (state.canStartSelected()) {
                        EngineButton(
                            label = "Démarrer l'aperçu",
                            onClick = { onStartPreview(selected.input) },
                            focusTokens = focusTokens,
                        )
                    } else if (selected.isFallbackOnly()) {
                        EngineButton(
                            label = "Ouvrir la source du constructeur",
                            onClick = { onOpenManufacturerFallback(selected.input) },
                            focusTokens = focusTokens,
                        )
                    } else {
                        EngineUnavailableState(
                            title = "Source non utilisable pour le moment.",
                            message = selected.startBlockReason()
                                ?.let { liveReasonLabel(it) }
                                ?: liveConnectionLabel(selected),
                        )
                    }
                }
            }
            is LiveSessionState.Loading -> {
                LiveWindow(
                    source = state.inputs.firstOrNull { it.id == session.inputId }
                        ?: selected,
                    tokens = tokens,
                    videoSlot = videoSlot,
                )
                Spacer(Modifier.height(8.dp))
                EngineLoadingState(
                    title = when (session.phase) {
                        LiveLoadingPhase.TUNING -> "Démarrage de la source…"
                        LiveLoadingPhase.BUFFERING -> "Mise en mémoire tampon…"
                    },
                )
                ActiveSessionActions(
                    state = state,
                    selected = selected,
                    sessionInputId = session.inputId,
                    focusTokens = focusTokens,
                    onStopPreview = onStopPreview,
                )
            }
            is LiveSessionState.Playing -> {
                LiveWindow(
                    source = state.inputs.firstOrNull { it.id == session.inputId }
                        ?: selected,
                    tokens = tokens,
                    videoSlot = videoSlot,
                )
                Spacer(Modifier.height(8.dp))
                ActiveSessionActions(
                    state = state,
                    selected = selected,
                    sessionInputId = session.inputId,
                    focusTokens = focusTokens,
                    onStopPreview = onStopPreview,
                )
            }
            is LiveSessionState.Paused -> {
                EngineUnavailableState(
                    title = "Aperçu en pause.",
                    message = "La source reprendra depuis l'hôte.",
                )
                Spacer(Modifier.height(8.dp))
                EngineButton(
                    label = "Arrêter l'aperçu",
                    onClick = onStopPreview,
                    focusTokens = focusTokens,
                )
            }
            is LiveSessionState.Disconnected -> {
                EngineUnavailableState(
                    title = "Source déconnectée.",
                    message = "La fenêtre vidéo a été fermée.",
                )
                val input = state.inputs.firstOrNull { it.id == session.inputId }
                if (input != null && onRetry != null) {
                    Spacer(Modifier.height(8.dp))
                    EngineButton(
                        label = "Réessayer",
                        onClick = { onRetry(input.input) },
                        focusTokens = focusTokens,
                    )
                }
            }
            is LiveSessionState.Blocked -> {
                // Session active : arrêt explicite proposé, et choisir
                // une autre source demande cet arrêt d'abord.
                EngineUnavailableState(
                    title = "Contenu bloqué.",
                    message = liveReasonLabel(
                        LiveUnavailableReason.PARENTAL_BLOCKED,
                    ),
                )
                ActiveSessionActions(
                    state = state,
                    selected = selected,
                    sessionInputId = session.inputId,
                    focusTokens = focusTokens,
                    onStopPreview = onStopPreview,
                )
            }
            is LiveSessionState.Unavailable -> EngineUnavailableState(
                title = "Live TV indisponible.",
                message = liveReasonLabel(session.reason),
            )
            is LiveSessionState.Error -> EngineErrorState(
                title = "Live TV momentanément indisponible.",
                message = liveReasonLabel(session.reason),
                onRetry = session.inputId
                    ?.let { id -> state.inputs.firstOrNull { it.id == id } }
                    ?.let { source -> onRetry?.let { retry -> { retry(source.input) } } },
            )
        }
    }
}

/**
 * Pendant une session active, sélectionner une autre source ne démarre
 * rien : seul l'arrêt explicite est proposé, puis l'hôte émet Idle et
 * le démarrage de la nouvelle source redevient explicite.
 */
@Composable
private fun ActiveSessionActions(
    state: LiveUiState.Visible,
    selected: LiveSourceUi,
    sessionInputId: String,
    focusTokens: EngineFocusTokens,
    onStopPreview: () -> Unit,
) {
    if (selected.id != sessionInputId) {
        val intent = liveSelectionIntent(state, selected.id)
        if (intent?.stopCurrentFirst == true) {
            Spacer(Modifier.height(8.dp))
            EngineText(
                text = "Arrêtez l'aperçu en cours pour démarrer " +
                    "${liveSourceLabel(selected)}.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
    Spacer(Modifier.height(8.dp))
    Row {
        EngineButton(
            label = "Arrêter l'aperçu",
            onClick = onStopPreview,
            focusTokens = focusTokens,
        )
    }
}

@Composable
private fun LiveSourceSelector(
    inputs: List<LiveSourceUi>,
    selectedInputId: String,
    focusTokens: EngineFocusTokens,
    rememberedInputId: String?,
    rememberedIndex: Int,
    requestInitialFocus: Boolean,
    listState: LazyListState,
    cardFocusRequesters: MutableMap<String, FocusRequester>,
    onSelectInput: (LiveSourceUi) -> Unit,
    onFocusedInputChanged: (inputId: String, index: Int) -> Unit,
) {
    // Index initial calculé une seule fois, à la première composition :
    // un changement de liste (callbacks plateforme) ne réarme ni le
    // focus initial ni le défilement pendant la navigation.
    var initialIndex by remember { mutableStateOf<Int?>(null) }
    var initialFocusDone by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val keys = inputs.map { liveFocusKey(it.id) }
        val index = restoreLiveFocusIndex(
            keys,
            rememberedInputId?.let { liveFocusKey(it) },
            rememberedIndex,
        ) ?: 0
        initialIndex = index
        if (inputs.isNotEmpty()) listState.scrollToItem(index)
    }
    LazyRow(
        state = listState,
        // Marge interne : le contour de focus (échelle + bordure) des
        // cartes de bord n'est pas rogné par la rangée.
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        itemsIndexed(inputs, key = { _, source -> liveFocusKey(source.id) }) { index, source ->
            EngineCard(
                title = liveSourceLabel(source),
                subtitle = liveConnectionLabel(source),
                badge = when {
                    source.id == selectedInputId -> "Sélectionnée"
                    source.isFallbackOnly() -> "Constructeur"
                    else -> null
                },
                selected = source.id == selectedInputId,
                onClick = { onSelectInput(source) },
                width = 220.dp,
                artworkHeight = 72.dp,
                focusTokens = focusTokens.copy(
                    requestInitialFocus = requestInitialFocus &&
                        index == initialIndex && !initialFocusDone,
                ),
                // Pas de sémantique externe : EngineCard porte déjà le
                // nœud TalkBack unique (titre, sous-titre, badge), un
                // contentDescription ici créerait un double arrêt.
                modifier = Modifier
                    .focusRequester(
                        cardFocusRequesters.getOrPut(source.id) { FocusRequester() },
                    )
                    .onFocusChanged { focusState ->
                        if (focusState.isFocused) {
                            // Premier focus reçu, sur n'importe quelle
                            // carte : désarmement définitif.
                            initialFocusDone = true
                            onFocusedInputChanged(source.id, index)
                        }
                    },
            ) {
                // Aucune fausse image de chaîne : le cadre reste moteur.
                Box(Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
private fun LiveWindow(
    source: LiveSourceUi,
    tokens: DesignTokens,
    videoSlot: @Composable (LiveInput, Modifier) -> Unit,
) {
    // Hauteur non bornée : le défaut moteur (menu) rognerait la
    // fenêtre 16:9 et son libellé sur les écrans bas.
    EnginePanel(
        tokens = tokens,
        maxHeight = Dp.Infinity,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .semantics {
                        contentDescription = liveContentDescription(source)
                    },
            ) {
                // Slot hôte non focalisable : le cadre et les cartes
                // restent les seuls arrêts D-pad de la section. Aucun
                // cadre vidéo concurrent : EngineMediaFrame seulement
                // dans son API réelle stabilisée.
                videoSlot(source.input, Modifier.fillMaxSize())
            }
            Spacer(Modifier.height(8.dp))
            Row {
                EngineText(
                    text = "Live TV · ${liveSourceLabel(source)}",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                EngineText(
                    text = liveConnectionLabel(source),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

/**
 * Demande de focus après layout : attendre une frame (la carte cible
 * vient d'être défilée/composée), demander, et réessayer une seule
 * fois après une frame de plus si la demande échoue. Le booléen
 * retourné décide du repli chez l'appelant.
 */
private suspend fun requestFocusAfterLayout(requester: FocusRequester): Boolean {
    val policy = FocusRestoreRetryPolicy()
    var attempt = 0
    while (true) {
        attempt++
        withFrameNanos { }
        val restored = runCatching { requester.requestFocus() }
            .getOrDefault(false)
        if (!policy.shouldRetry(attempt, restored)) return restored
    }
}
