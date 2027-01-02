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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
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
import io.nuvia.design.core.EngineRenderProfileTokens
import io.nuvia.design.core.RenderCapabilities
import io.nuvia.design.ui.EngineButton
import io.nuvia.design.ui.EngineCard
import io.nuvia.design.ui.EngineEmptyState
import io.nuvia.design.ui.EngineErrorState
import io.nuvia.design.ui.EngineLoadingState
import io.nuvia.design.ui.EngineText
import io.nuvia.design.ui.EngineUnavailableState
import io.nuvia.design.ui.rememberEngineRenderCapabilities
import io.nuvia.tv.model.CatalogFailure
import io.nuvia.tv.model.LauncherApp
import io.nuvia.tv.model.LocalAppSearch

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
    /**
     * Action Retour réelle fournie par l'hôte ; `null` = aucun
     * bouton Retour composé dans les états non prêts et touche
     * Retour non consommée (NUV-AMA-008 : jamais de bouton
     * focalisé sans action).
     */
    onBack: (() -> Unit)? = null,
    /** Arbitrage hôte : un seul demandeur de focus initial. */
    requestInitialFocus: Boolean = true,
    appArtwork: @Composable (LauncherApp, Modifier) -> Unit = { _, _ -> },
    /**
     * Profil premium explicite (lot C) : résolu puis ponté vers le
     * focus des cartes. `null` = [focusTokens] inchangés.
     */
    renderProfile: EngineRenderProfileTokens? = null,
    renderCapabilities: RenderCapabilities? = null,
    modifier: Modifier = Modifier,
    onAppFocused: (String) -> Unit = {},
) {
    var query by rememberSaveable { mutableStateOf("") }
    val isSearching = LocalAppSearch.hasTerms(query)
    val filteredApps = remember(state, query) {
        if (state is AppsUiState.Ready && isSearching)
            LocalAppSearch.find(state.apps, query, state.apps.size)
        else (state as? AppsUiState.Ready)?.apps.orEmpty()
    }
    val initialFocusTarget = appsInitialFocusTarget(
        state,
        requestInitialFocus,
        hasStateAction = onBack != null,
    )
    val measuredCaps = rememberEngineRenderCapabilities()
    val renderCaps = renderCapabilities ?: measuredCaps
    val effectiveFocusTokens = appsPremiumFocusTokens(
        renderProfile,
        renderCaps,
        focusTokens,
    )
    val haloWidthDp = appsPremiumHaloWidthDp(renderProfile, renderCaps)
    val backGuard = remember { BackKeyGuard() }
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            // Réarmement après perte du focus : un KeyUp perdu
            // (lancement d'app, changement de fenêtre) ne doit
            // pas laisser Retour mort (qualification MUSE-DEV-001).
            .onFocusChanged { if (!it.hasFocus) backGuard.reset() }
            .onPreviewKeyEvent { event ->
                if (event.key == Key.Back || event.key == Key.Escape) {
                    when (event.type) {
                        KeyEventType.KeyDown -> {
                            val back: (() -> Unit)? = if (query.isNotEmpty()) ({ query = "" }) else onBack
                            if (back == null) {
                                false
                            } else {
                                if (backGuard.onKeyDown(event.key.toString())) {
                                    back()
                                }
                                true
                            }
                        }
                        KeyEventType.KeyUp -> {
                            backGuard.onKeyUp(event.key.toString())
                        }
                        else -> false
                    }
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
                // Chargement/erreur : cible D-pad réelle (Retour)
                // portant le focus initial, pas un écran mort.
                AppsUiState.Loading -> {
                    EngineLoadingState(
                        title = "Chargement des applications…",
                    )
                    onBack?.let { BackButton(effectiveFocusTokens, initialFocusTarget, it) }
                }
                AppsUiState.Empty -> {
                    EngineEmptyState(title = "Aucune application installée à afficher.")
                    onBack?.let { BackButton(effectiveFocusTokens, initialFocusTarget, it) }
                }
                is AppsUiState.Unavailable -> {
                    EngineUnavailableState(
                        title = when (state.failure) {
                            CatalogFailure.ACCESS_DENIED -> "Accès au catalogue refusé."
                            CatalogFailure.PLATFORM_UNAVAILABLE ->
                                "Catalogue indisponible sur cet appareil."
                        },
                    )
                    onBack?.let { BackButton(effectiveFocusTokens, initialFocusTarget, it) }
                }
                is AppsUiState.Error -> {
                    EngineErrorState(
                        title = "Applications momentanément indisponibles.",
                        message = state.message,
                        onRetry = onRetry,
                    )
                    onBack?.let { BackButton(effectiveFocusTokens, initialFocusTarget, it) }
                }
                is AppsUiState.Ready -> {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it.take(256) },
                        label = { EngineText(text = "Rechercher une application") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    if (filteredApps.isEmpty()) {
                        EngineEmptyState(title = "Aucun résultat")
                        EngineButton(label = "Effacer la recherche", onClick = { query = "" }, focusTokens = effectiveFocusTokens)
                    } else AppsGrid(
                    state = state.copy(apps = filteredApps),
                    columns = columns,
                    cellWidth = cellWidth,
                    requestInitialFocus = initialFocusTarget ==
                        AppsInitialFocusTarget.GRID && !isSearching,
                    focusTokens = effectiveFocusTokens,
                    haloWidthDp = haloWidthDp,
                    rememberedKey = rememberedKey,
                    rememberedIndex = rememberedIndex,
                    onAppFocused = onAppFocused,
                    onAppClick = onAppClick,
                    onToggleFavorite = onToggleFavorite,
                    appArtwork = appArtwork,
                )
                }
            }
        }
    }
}

/** Cible D-pad réelle quand la grille n'a aucun élément focalisable. */
@Composable
private fun BackButton(
    focusTokens: EngineFocusTokens,
    initialFocusTarget: AppsInitialFocusTarget,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        EngineButton(
            label = "Retour",
            onClick = onBack,
            focusTokens = focusTokens.copy(
                requestInitialFocus =
                    initialFocusTarget == AppsInitialFocusTarget.STATE_ACTION,
            ),
        )
    }
}

@Composable
private fun AppsGrid(
    state: AppsUiState.Ready,
    columns: Int,
    cellWidth: Dp,
    requestInitialFocus: Boolean,
    focusTokens: EngineFocusTokens,
    haloWidthDp: Float = 6f,
    rememberedKey: String?,
    rememberedIndex: Int,
    onAppFocused: (String) -> Unit,
    onAppClick: (LauncherApp) -> Unit,
    onToggleFavorite: (LauncherApp) -> Unit,
    appArtwork: @Composable (LauncherApp, Modifier) -> Unit,
) {
    val gridState = rememberLazyGridState()
    val menuGuard = remember { RemoteKeyRepeatGuard() }
    // Patron Live (NUV-AMA-004) : index initial calculé une seule
    // fois, désarmement au premier focus reçu sur n'importe quelle
    // carte ; un changement de liste ne réarme rien pendant la
    // navigation.
    var initialIndex by remember { mutableStateOf<Int?>(null) }
    var initialFocusDone by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val keys = state.apps.map { it.stableKey() }
        val index = restoreAppsFocusIndex(keys, rememberedKey, rememberedIndex) ?: 0
        initialIndex = index
        // Défiler d'abord : l'élément restauré peut être hors écran
        // (retour HOME, désinstallation de l'entrée focalisée).
        if (state.apps.isNotEmpty()) gridState.scrollToItem(index)
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        state = gridState,
        // Marge interne : halo/contour des cartes de bord non rognés.
        contentPadding = PaddingValues(
            horizontal = appsGridContentPaddingDp(12, haloWidthDp).dp,
            vertical = appsGridContentPaddingDp(12, haloWidthDp).dp,
        ),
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
                    requestInitialFocus = requestInitialFocus &&
                        index == initialIndex && !initialFocusDone,
                ),
                modifier = Modifier
                    .onFocusChanged { focusState ->
                        if (focusState.isFocused) {
                            initialFocusDone = true
                            onAppFocused(key)
                        }
                    }
                    .onPreviewKeyEvent { event ->
                        // Touche Menu : bascule favori sans quitter la
                        // grille ; appui maintenu = une seule bascule
                        // jusqu'au relâchement (anti-répétition).
                        if (event.key == Key.Menu) {
                            when (event.type) {
                                KeyEventType.KeyDown -> {
                                    if (menuGuard.onKeyDown("menu")) {
                                        onToggleFavorite(app)
                                    }
                                    true
                                }
                                KeyEventType.KeyUp -> {
                                    menuGuard.onKeyUp("menu")
                                    true
                                }
                                else -> false
                            }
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
