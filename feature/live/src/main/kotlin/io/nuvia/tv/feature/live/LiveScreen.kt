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
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
 * Section Live TV adaptative (NUV-AMA-003).
 *
 * - [LiveUiState.Hidden] ne compose rien : absence totale de rubrique
 *   incompatible (cas MiBox), aucun arrêt D-pad fantôme.
 * - Le focus ne démarre jamais une source : sélection et démarrage
 *   sont des intentions explicites (OK), la session appartient à
 *   l'hôte/plateforme (NUV-NOI-005).
 * - La fenêtre vidéo est un slot fourni par l'hôte ([videoSlot]) :
 *   `feature:live` ne crée ni TvView ni session TIF. En attendant
 *   `EngineMediaFrame` (NUV-PIS-004, non livré dans la référence
 *   moteur épinglée PR #6), le libellé et l'état sont affichés sous
 *   la fenêtre, jamais en surimpression non garantie au-dessus de
 *   la surface.
 * - Quand la fenêtre disparaît, le focus est rendu à la carte de la
 *   source concernée, ou signalé à l'appelant via [onFocusRestore]
 *   si la section entière a disparu.
 */
@Composable
fun LiveSection(
    state: LiveUiState,
    tokens: DesignTokens = DesignTokens(),
    focusTokens: EngineFocusTokens = EngineFocusTokens(),
    rememberedInputId: String? = null,
    rememberedIndex: Int = 0,
    onSelectInput: (LiveInput) -> Unit = {},
    onStartPreview: (LiveInput) -> Unit = {},
    onOpenManufacturerFallback: (LiveInput) -> Unit = {},
    onStopPreview: () -> Unit = {},
    onRetry: ((LiveInput) -> Unit)? = null,
    onFocusRestore: (String?) -> Unit = {},
    videoSlot: @Composable (LiveInput, Modifier) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    if (state !is LiveUiState.Visible) return
    val selected = state.inputs.firstOrNull { it.id == state.selectedInputId }
        ?: state.inputs.first()

    // Restauration quand la fenêtre disparaît : on mémorise la source
    // affichée, puis on rend le focus à sa carte (ou à l'appelant).
    var windowInputId by remember { mutableStateOf<String?>(null) }
    val cardFocusRequesters = remember(state.inputs) {
        state.inputs.associate { it.id to FocusRequester() }
    }
    LaunchedEffect(state.session) {
        when (val session = state.session) {
            is LiveSessionState.Loading -> windowInputId = session.inputId
            is LiveSessionState.Playing -> windowInputId = session.inputId
            else -> {
                val gone = windowInputId
                if (gone != null) {
                    windowInputId = null
                    val targetKey = focusKeyAfterWindowGone(state, gone)
                    val targetId = targetKey?.removePrefix("live:")
                    val requester = targetId?.let { cardFocusRequesters[it] }
                    if (requester != null) {
                        val restored = runCatching { requester.requestFocus() }.isSuccess
                        if (!restored) onFocusRestore(targetKey)
                    } else {
                        onFocusRestore(targetKey)
                    }
                }
            }
        }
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
            cardFocusRequesters = cardFocusRequesters,
            onSelectInput = onSelectInput,
        )
        Spacer(Modifier.height(12.dp))
        when (val session = state.session) {
            LiveSessionState.Idle -> {
                Row {
                    if (selected.canPreview()) {
                        EngineButton(
                            label = "Démarrer l'aperçu",
                            onClick = { onStartPreview(selected) },
                            focusTokens = focusTokens,
                        )
                    } else if (selected.isFallbackOnly()) {
                        EngineButton(
                            label = "Ouvrir la source du constructeur",
                            onClick = { onOpenManufacturerFallback(selected) },
                            focusTokens = focusTokens,
                        )
                    } else {
                        EngineUnavailableState(
                            title = "Source non utilisable pour le moment.",
                            message = liveConnectionLabel(selected),
                        )
                    }
                }
            }
            is LiveSessionState.Loading -> {
                LiveWindow(
                    input = state.inputs.firstOrNull { it.id == session.inputId }
                        ?: selected,
                    tokens = tokens,
                    videoSlot = videoSlot,
                )
                Spacer(Modifier.height(8.dp))
                EngineLoadingState(title = "Démarrage de la source…")
            }
            is LiveSessionState.Playing -> {
                LiveWindow(
                    input = state.inputs.firstOrNull { it.id == session.inputId }
                        ?: selected,
                    tokens = tokens,
                    videoSlot = videoSlot,
                )
                Spacer(Modifier.height(8.dp))
                Row {
                    EngineButton(
                        label = "Arrêter l'aperçu",
                        onClick = onStopPreview,
                        focusTokens = focusTokens,
                    )
                }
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
                        onClick = { onRetry(input) },
                        focusTokens = focusTokens,
                    )
                }
            }
            is LiveSessionState.Unavailable -> EngineUnavailableState(
                title = "Live TV indisponible.",
                message = when (session.reason) {
                    LiveUnavailableReason.NO_USABLE_SOURCE ->
                        "Aucune source utilisable."
                    LiveUnavailableReason.SOURCE_DISCONNECTED ->
                        "Source déconnectée."
                    LiveUnavailableReason.PREVIEW_NOT_ELIGIBLE ->
                        "Aperçu non éligible sur cette source."
                    LiveUnavailableReason.PLATFORM_UNAVAILABLE ->
                        "Plateforme indisponible."
                },
            )
            is LiveSessionState.Error -> EngineErrorState(
                title = "Live TV momentanément indisponible.",
                message = session.message,
                onRetry = session.inputId
                    ?.let { id -> state.inputs.firstOrNull { it.id == id } }
                    ?.let { input -> onRetry?.let { retry -> { retry(input) } } },
            )
        }
    }
}

@Composable
private fun LiveSourceSelector(
    inputs: List<LiveInput>,
    selectedInputId: String,
    focusTokens: EngineFocusTokens,
    rememberedInputId: String?,
    rememberedIndex: Int,
    cardFocusRequesters: Map<String, FocusRequester>,
    onSelectInput: (LiveInput) -> Unit,
) {
    val listState = rememberLazyListState()
    val keys = remember(inputs) { inputs.map { liveFocusKey(it.id) } }
    val initialIndex = remember(keys, rememberedInputId, rememberedIndex) {
        restoreLiveFocusIndex(
            keys,
            rememberedInputId?.let { liveFocusKey(it) },
            rememberedIndex,
        ) ?: 0
    }
    // Désarme le focus initial moteur après premier focus reçu, comme
    // home/apps/settings : sinon une carte recomposée volerait le focus.
    var initialFocusDone by remember(keys, initialIndex) { mutableStateOf(false) }
    LaunchedEffect(keys, initialIndex) {
        listState.scrollToItem(initialIndex)
    }
    LazyRow(
        state = listState,
        contentPadding = PaddingValues(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        itemsIndexed(inputs, key = { _, input -> liveFocusKey(input.id) }) { index, input ->
            EngineCard(
                title = liveInputLabel(input),
                subtitle = liveConnectionLabel(input),
                badge = when {
                    input.id == selectedInputId -> "Sélectionnée"
                    input.isFallbackOnly() -> "Constructeur"
                    else -> null
                },
                selected = input.id == selectedInputId,
                onClick = { onSelectInput(input) },
                width = 220.dp,
                artworkHeight = 72.dp,
                focusTokens = focusTokens.copy(
                    requestInitialFocus = index == initialIndex && !initialFocusDone,
                ),
                modifier = Modifier
                    .semantics { contentDescription = liveContentDescription(input) }
                    .then(
                        cardFocusRequesters[input.id]
                            ?.let { Modifier.focusRequester(it) }
                            ?: Modifier,
                    )
                    .onFocusChanged { focusState ->
                        if (index == initialIndex && focusState.isFocused) {
                            initialFocusDone = true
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
    input: LiveInput,
    tokens: DesignTokens,
    videoSlot: @Composable (LiveInput, Modifier) -> Unit,
) {
    EnginePanel(tokens = tokens, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .semantics {
                        contentDescription = liveContentDescription(input)
                    },
            ) {
                // Slot hôte non focalisable : le cadre et les cartes
                // restent les seuls arrêts D-pad de la section.
                videoSlot(input, Modifier.fillMaxSize())
            }
            Spacer(Modifier.height(8.dp))
            Row {
                EngineText(
                    text = "Live TV · ${liveInputLabel(input)}",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                EngineText(
                    text = liveConnectionLabel(input),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}
