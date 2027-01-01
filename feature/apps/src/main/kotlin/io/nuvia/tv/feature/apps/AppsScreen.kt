package io.nuvia.tv.feature.apps

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.nuvia.design.core.DesignTokens
import io.nuvia.design.core.EngineFocusTokens
import io.nuvia.design.ui.EngineButton
import io.nuvia.design.ui.EngineCard
import io.nuvia.design.ui.EngineEmptyState
import io.nuvia.design.ui.EngineErrorState
import io.nuvia.design.ui.EngineLoadingState
import io.nuvia.design.ui.EngineText
import io.nuvia.design.ui.EngineUnavailableState
import io.nuvia.tv.model.CatalogFailure
import io.nuvia.tv.model.LauncherApp

/**
 * Grille des applications installées (NUV-AMA-001), adaptée aux
 * composants TV du moteur (NUV-PIS-002, référence provisoire
 * nuvia-design PR #6).
 *
 * Cartes, badges, boutons et états viennent de Nuvia Design via
 * :design:bridge. La grille reste un LazyVerticalGrid local avec état :
 * `EngineGrid` n'expose ni état de défilement ni restauration, or le
 * focus restauré (retour HOME, désinstallation de l'entrée focalisée
 * pendant la navigation) exige de défiler jusqu'à l'élément mémorisé.
 * Les icônes/bannières restent fournies par la plateforme via
 * [appArtwork] : aucune API d'image inventée, aucun contenu simulé
 * hors previews/tests. Touche Menu : bascule favori.
 */
@Composable
fun AppsScreen(
    state: AppsUiState,
    tokens: DesignTokens = DesignTokens(),
    focusTokens: EngineFocusTokens = EngineFocusTokens(),
    rememberedKey: String? = null,
    rememberedIndex: Int = 0,
    onAppClick: (LauncherApp) -> Unit,
    onToggleFavorite: (LauncherApp) -> Unit = {},
    onRetry: (() -> Unit)? = null,
    onBack: () -> Unit = {},
    appArtwork: @Composable (LauncherApp, Modifier) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown &&
                    (event.key == Key.Back || event.key == Key.Escape)
                ) {
                    onBack()
                    true
                } else {
                    false
                }
            },
    ) {
        val columns = appsColumnsForWidthDp(maxWidth.value.toInt())
        val margin = if (maxWidth < 960.dp) 32.dp else 48.dp
        val cellWidth = (maxWidth - margin * 2 - 16.dp * (columns - 1)) / columns
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = margin, vertical = 24.dp),
        ) {
            EngineText(text = "Applications", style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(8.dp))
            EngineText(
                text = "OK pour lancer · touche Menu : favori",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(16.dp))
            when (state) {
                // Un catalogue inaccessible n'est jamais présenté comme vide.
                AppsUiState.Loading -> EngineLoadingState(
                    title = "Chargement des applications…",
                )
                AppsUiState.Empty -> {
                    EngineEmptyState(title = "Aucune application installée à afficher.")
                    BackButton(focusTokens, onBack)
                }
                is AppsUiState.Unavailable -> {
                    EngineUnavailableState(
                        title = when (state.failure) {
                            CatalogFailure.ACCESS_DENIED -> "Accès au catalogue refusé."
                            CatalogFailure.PLATFORM_UNAVAILABLE ->
                                "Catalogue indisponible sur cet appareil."
                        },
                    )
                    BackButton(focusTokens, onBack)
                }
                is AppsUiState.Error -> EngineErrorState(
                    title = "Applications momentanément indisponibles.",
                    message = state.message,
                    onRetry = onRetry,
                )
                is AppsUiState.Ready -> AppsGrid(
                    state = state,
                    columns = columns,
                    cellWidth = cellWidth,
                    focusTokens = focusTokens,
                    rememberedKey = rememberedKey,
                    rememberedIndex = rememberedIndex,
                    onAppClick = onAppClick,
                    onToggleFavorite = onToggleFavorite,
                    appArtwork = appArtwork,
                )
            }
        }
    }
}

/** Cible D-pad réelle quand la grille n'a aucun élément focalisable. */
@Composable
private fun BackButton(focusTokens: EngineFocusTokens, onBack: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        EngineButton(
            label = "Retour",
            onClick = onBack,
            focusTokens = focusTokens.copy(requestInitialFocus = true),
        )
    }
}

@Composable
private fun AppsGrid(
    state: AppsUiState.Ready,
    columns: Int,
    cellWidth: Dp,
    focusTokens: EngineFocusTokens,
    rememberedKey: String?,
    rememberedIndex: Int,
    onAppClick: (LauncherApp) -> Unit,
    onToggleFavorite: (LauncherApp) -> Unit,
    appArtwork: @Composable (LauncherApp, Modifier) -> Unit,
) {
    val gridState = rememberLazyGridState()
    val keys = remember(state.apps) { state.apps.map { it.stableKey() } }
    val initialIndex = remember(keys, rememberedKey, rememberedIndex) {
        restoreAppsFocusIndex(keys, rememberedKey, rememberedIndex) ?: 0
    }
    // Désarme la demande de focus initial du moteur dès le premier focus
    // reçu : sinon une carte sortie puis revenue dans la grille volerait
    // le focus à l'élément en cours de navigation.
    var initialFocusDone by remember(keys, initialIndex) { mutableStateOf(false) }
    LaunchedEffect(keys, initialIndex) {
        // Défiler d'abord : l'élément restauré peut être hors écran
        // (retour HOME, désinstallation de l'entrée focalisée).
        gridState.scrollToItem(initialIndex)
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = gridState,
        contentPadding = PaddingValues(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        itemsIndexed(state.apps, key = { _, app -> app.stableKey() }) { index, app ->
            val key = app.stableKey()
            val isFavorite = key in state.favoriteKeys
            EngineCard(
                title = app.label,
                subtitle = appsAppKindLabel(key, state.tvAppKeys),
                badge = when {
                    isFavorite -> "Favori"
                    state.tvAppKeys?.contains(key) == true -> "TV"
                    else -> null
                },
                selected = isFavorite,
                onClick = { onAppClick(app) },
                width = cellWidth,
                artworkHeight = (cellWidth * (9f / 16f) - 40.dp).coerceAtLeast(72.dp),
                focusTokens = focusTokens.copy(
                    requestInitialFocus = index == initialIndex && !initialFocusDone,
                ),
                modifier = Modifier
                    .onFocusChanged { focusState ->
                        if (index == initialIndex && focusState.isFocused) {
                            initialFocusDone = true
                        }
                    }
                    .onPreviewKeyEvent { event ->
                        // Touche Menu de la télécommande : bascule favori
                        // sans quitter la grille ni perdre le focus.
                        if (event.type == KeyEventType.KeyDown && event.key == Key.Menu) {
                            onToggleFavorite(app)
                            true
                        } else {
                            false
                        }
                    },
            ) {
                appArtwork(app, Modifier.fillMaxSize())
            }
        }
    }
}
