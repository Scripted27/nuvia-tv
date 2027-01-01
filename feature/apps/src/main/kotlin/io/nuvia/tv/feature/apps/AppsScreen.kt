package io.nuvia.tv.feature.apps

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.nuvia.design.core.DesignTokens
import io.nuvia.design.ui.EnginePanel
import io.nuvia.design.ui.EngineText
import io.nuvia.tv.model.CatalogFailure
import io.nuvia.tv.model.LauncherApp

/**
 * Grille des applications installées (NUV-AMA-001).
 * Les icônes/bannières restent fournies par la plateforme via [appArtwork] :
 * aucune API d'image inventée, aucun contenu simulé hors previews/tests.
 */
@Composable
fun AppsScreen(
    state: AppsUiState,
    tokens: DesignTokens = DesignTokens(),
    rememberedKey: String? = null,
    rememberedIndex: Int = 0,
    onAppClick: (LauncherApp) -> Unit,
    onToggleFavorite: (LauncherApp) -> Unit = {},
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = margin, vertical = 24.dp),
        ) {
            EngineText(text = "Applications", style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(8.dp))
            EngineText(
                text = "OK pour lancer · appui long non requis · ★ = favori",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(16.dp))
            when (state) {
                AppsUiState.Loading -> AppsMessage(tokens, "Chargement des applications…")
                AppsUiState.Empty -> AppsMessage(tokens, "Aucune application installée à afficher.")
                is AppsUiState.Unavailable -> AppsMessage(
                    tokens,
                    when (state.failure) {
                        CatalogFailure.ACCESS_DENIED -> "Accès au catalogue refusé."
                        CatalogFailure.PLATFORM_UNAVAILABLE -> "Catalogue indisponible sur cet appareil."
                    },
                )
                is AppsUiState.Error -> AppsMessage(tokens, state.message)
                is AppsUiState.Ready -> AppsGrid(
                    state = state,
                    columns = columns,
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

@Composable
private fun AppsGrid(
    state: AppsUiState.Ready,
    columns: Int,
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
    val focusRequesters = remember(keys) { keys.associateWith { FocusRequester() } }
    LaunchedEffect(keys, initialIndex) {
        gridState.scrollToItem(initialIndex)
        runCatching { focusRequesters[keys[initialIndex]]?.requestFocus() }
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = gridState,
        contentPadding = PaddingValues(bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        itemsIndexed(state.apps, key = { _, app -> app.stableKey() }) { _, app ->
            AppGridTile(
                app = app,
                isFavorite = app.stableKey() in state.favoriteKeys,
                focusRequester = focusRequesters.getValue(app.stableKey()),
                onClick = { onAppClick(app) },
                onToggleFavorite = { onToggleFavorite(app) },
                artwork = { appArtwork(app, it) },
            )
        }
    }
}

@Composable
private fun AppGridTile(
    app: LauncherApp,
    isFavorite: Boolean,
    focusRequester: FocusRequester,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    artwork: @Composable (Modifier) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(shape)
            .background(
                if (focused) MaterialTheme.colorScheme.secondaryContainer
                else MaterialTheme.colorScheme.surfaceVariant,
            )
            .border(
                if (focused) 3.dp else 1.dp,
                if (focused) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline,
                shape,
            )
            .focusRequester(focusRequester)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick)
            .onPreviewKeyEvent { event ->
                // Touche Menu de la télécommande : bascule favori sans quitter la grille.
                if (event.type == KeyEventType.KeyDown && event.key == Key.Menu) {
                    onToggleFavorite()
                    true
                } else {
                    false
                }
            }
            .semantics {
                contentDescription =
                    "Lancer ${app.label}" + if (isFavorite) ", favori" else ""
            },
    ) {
        artwork(Modifier.fillMaxSize())
        EngineText(
            text = (if (isFavorite) "★ " else "") + app.label,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(14.dp),
        )
    }
}

@Composable
private fun AppsMessage(tokens: DesignTokens, message: String) {
    EnginePanel(tokens = tokens, modifier = Modifier.fillMaxWidth()) {
        EngineText(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.semantics { contentDescription = message },
        )
    }
}
