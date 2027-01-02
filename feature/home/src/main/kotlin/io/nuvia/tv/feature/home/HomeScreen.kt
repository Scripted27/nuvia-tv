package io.nuvia.tv.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import io.nuvia.design.core.DesignTokens
import io.nuvia.design.core.EngineFocusTokens
import io.nuvia.design.core.EngineRenderProfileTokens
import io.nuvia.design.core.EngineTransitionTokens
import io.nuvia.design.core.HeroAction
import io.nuvia.design.core.HeroArtwork
import io.nuvia.design.core.HeroContentState
import io.nuvia.design.core.HeroItem
import io.nuvia.design.core.RenderCapabilities
import io.nuvia.design.core.resolve
import io.nuvia.design.ui.EngineAnimatedVisibility
import io.nuvia.design.ui.EngineBackdrop
import io.nuvia.design.ui.EngineButton
import io.nuvia.design.ui.EngineCard
import io.nuvia.design.ui.EngineEmptyState
import io.nuvia.design.ui.EngineErrorState
import io.nuvia.design.ui.EngineLoadingState
import io.nuvia.design.ui.EnginePremium
import io.nuvia.design.ui.EngineText
import io.nuvia.design.ui.EngineUnavailableState
import io.nuvia.design.ui.HeroBannerState
import io.nuvia.design.ui.rememberEngineRenderCapabilities
import io.nuvia.tv.model.CatalogFailure
import io.nuvia.tv.model.DeviceCapabilities
import io.nuvia.tv.model.LauncherApp

/**
 * Écran d'accueil NUV-AMA-001, adapté aux composants TV du moteur
 * (NUV-PIS-002, référence provisoire nuvia-design PR #6).
 *
 * Boutons, cartes et états viennent de Nuvia Design via :design:bridge.
 * La rangée reste un LazyRow local avec état : `EngineRow` n'expose ni
 * état de défilement ni restauration, or le focus restauré (retour HOME,
 * désinstallation de l'entrée focalisée) exige de défiler jusqu'à
 * l'élément mémorisé avant de demander le focus. L'artwork des favoris
 * reste fourni par l'appelant via [appArtwork] : aucun chargeur inventé.
 */
@Composable
fun HomeScreen(
    state: HomeUiState,
    heroState: HeroContentState,
    tokens: DesignTokens = DesignTokens(),
    focusTokens: EngineFocusTokens = EngineFocusTokens(),
    rememberedFavoriteKey: String? = null,
    rememberedFavoriteIndex: Int = 0,
    onAppClick: (LauncherApp) -> Unit,
    onOpenApps: () -> Unit,
    onOpenSettings: () -> Unit,
    onHeroAction: (HeroItem, HeroAction) -> Unit = { _, _ -> },
    onRetry: (() -> Unit)? = null,
    /**
     * Action Retour réelle fournie par l'hôte ; `null` = aucun
     * bouton Retour composé dans les états non prêts et touche
     * Retour non consommée (NUV-AMA-008, constat M2 AMA-007 :
     * jamais de bouton focalisé sans action).
     */
    onBack: (() -> Unit)? = null,
    artworkContent: @Composable (HeroArtwork, Modifier) -> Unit,
    appArtwork: @Composable (LauncherApp, Modifier) -> Unit = { _, _ -> },
    capabilities: DeviceCapabilities = DeviceCapabilities(),
    /**
     * Arbitrage hôte du focus initial : l'accueil n'arme qu'un seul
     * demandeur (favoris, action d'état ou en-tête). La section Live
     * composée par l'hôte ne demande rien par défaut de son côté.
     */
    requestInitialFocus: Boolean = true,
    // Section Live composée par l'hôte (feature:live) : l'accueil ne
    // dépend pas du module Live, il ne l'affiche que si une source
    // réelle est prouvée. Absence totale sinon (MiBox).
    liveSection: @Composable () -> Unit = {},
    /**
     * Profil premium (lot C), état hôte. `null` = profil du thème,
     * toujours résolu contre les capacités avant usage (le thème le
     * fournit non résolu).
     */
    renderProfile: EngineRenderProfileTokens? = null,
    renderCapabilities: RenderCapabilities? = null,
    transitionTokens: EngineTransitionTokens = EngineTransitionTokens(),
    /**
     * Slot backdrop hôte optionnel (image/surface de l'hôte). Sans
     * slot : dégradé moteur. Aucun média chargé par la feature.
     */
    backdropHostContent: (@Composable BoxScope.() -> Unit)? = null,
    modifier: Modifier = Modifier,
    onFavoriteFocused: (String) -> Unit = {},
) {
    // Un seul demandeur de focus initial, arbitré en logique pure :
    // jamais d'écran sans cible D-pad, jamais deux demandes rivales.
    val initialFocusTarget = homeInitialFocusTarget(
        state,
        requestInitialFocus,
        hasStateAction = onBack != null,
    )
    // Entering an empty row after removal must not restart initial focus.
    val headerOnEntry = remember(state is HomeUiState.Ready, requestInitialFocus) {
        initialFocusTarget == HomeInitialFocusTarget.HEADER
    }
    val backGuard = remember { BackKeyGuard() }
    // Cibles explicites de la remontée D-pad depuis les favoris.
    val applicationsFocusRequester = remember { FocusRequester() }
    val settingsFocusRequester = remember { FocusRequester() }
    // Dernier favori supprimé (NUV-AMA-006) : la rangée quitte la
    // composition, le repli en-tête se décide ici, sans voler le
    // focus si l'utilisateur naviguait déjà ailleurs.
    val currentFavoriteKeys = (state as? HomeUiState.Ready)
        ?.favorites?.map { it.stableKey() } ?: emptyList()
    var previousFavoriteKeys by remember { mutableStateOf(currentFavoriteKeys) }
    var favoritesRowWasFocused by remember { mutableStateOf(false) }
    var favoritesRowHasFocusNow by remember { mutableStateOf(false) }
    var favoritesFocusLeftAtKeys by remember {
        mutableStateOf<List<String>?>(null)
    }
    val latestFavoriteKeys by rememberUpdatedState(currentFavoriteKeys)
    LaunchedEffect(currentFavoriteKeys) {
        if (shouldFallbackToHeaderAfterLastFavoriteRemoved(
                keysBefore = previousFavoriteKeys,
                keysAfter = currentFavoriteKeys,
                rowWasFocused = favoritesRowWasFocused,
                focusLeftRowAtKeys = favoritesFocusLeftAtKeys,
            )
        ) {
            applicationsFocusRequester.requestFocus()
            favoritesRowWasFocused = false
            favoritesFocusLeftAtKeys = null
        } else if (!favoritesRowHasFocusNow &&
            favoritesFocusLeftAtKeys != null &&
            currentFavoriteKeys.isNotEmpty()
        ) {
            // Toujours ailleurs pendant un changement de liste : la
            // perte de focus vaut pour la nouvelle liste aussi.
            favoritesFocusLeftAtKeys = currentFavoriteKeys
        }
        previousFavoriteKeys = currentFavoriteKeys
    }
    val liveVisible = HomeSection.LIVE in homeSections(capabilities)
    val measuredCaps = rememberEngineRenderCapabilities()
    val renderCaps = renderCapabilities ?: measuredCaps
    val resolvedProfile = (renderProfile ?: EnginePremium.renderProfile())
        .resolve(renderCaps)
    EngineBackdrop(
        modifier = modifier.fillMaxSize(),
        tokens = homeBackdropTokens(
            resolvedProfile.backdrop,
            hostContentPresent = backdropHostContent != null,
        ),
        hostContent = backdropHostContent,
    ) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            // Réarmement après perte du focus : un KeyUp perdu
            // (lancement d'app, changement de fenêtre) ne doit
            // pas laisser Retour mort (qualification MUSE-DEV-001).
            .onFocusChanged { if (!it.hasFocus) backGuard.reset() }
            .onPreviewKeyEvent { event ->
                if (event.key == Key.Back || event.key == Key.Escape) {
                    when (event.type) {
                        // Appui maintenu : une seule action jusqu'au
                        // relâchement (anti-répétition).
                        KeyEventType.KeyDown -> {
                            val back = onBack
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
                            // Sans action Retour réelle, ne pas
                            // consommer la touche (MUSE-DEV-001).
                            onBack != null
                        }
                        else -> false
                    }
                } else {
                    false
                }
            },
    ) {
        val viewportHeightDp = maxHeight.value.toInt()
        val layout = homeLayoutForWidthDp(
            maxWidth.value.toInt(),
            fontScale = LocalDensity.current.fontScale,
        )
        val homeScrollState = rememberScrollState()
        val homeScope = androidx.compose.runtime.rememberCoroutineScope()
        // Accueil défilant (NUV-AMA-004) : sur 540 dp de haut, héros
        // borné + Live + favoris dépassent le viewport ; le défilement
        // vertical rend les favoris atteignables au D-pad même quand
        // la section Live est visible.
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(homeScrollState)
                .padding(horizontal = layout.horizontalMarginDp.dp, vertical = 24.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                EngineText(
                    text = "Nuvia",
                    style = MaterialTheme.typography.headlineLarge,
                    modifier = Modifier.weight(1f),
                )
                EngineButton(
                    label = "Applications",
                    onClick = onOpenApps,
                    modifier = Modifier
                        .focusRequester(applicationsFocusRequester)
                        // Remontée depuis les favoris défilés :
                        // l'en-tête revient dans le champ.
                        .onFocusChanged {
                            if (it.isFocused) {
                                homeScope.launch {
                                    homeScrollState.animateScrollTo(0)
                                }
                            }
                        },
                    focusTokens = focusTokens.copy(
                        requestInitialFocus = headerOnEntry,
                    ),
                )
                Spacer(Modifier.width(12.dp))
                EngineButton(
                    label = "Réglages",
                    onClick = onOpenSettings,
                    focusTokens = focusTokens,
                    modifier = Modifier.focusRequester(settingsFocusRequester),
                )
            }
            Spacer(Modifier.height(16.dp))
            HeroBannerState(
                state = heroState,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(
                        homeHeroHeightDp(
                            viewportHeightDp,
                            layout.heroHeightFraction,
                        ).dp,
                    ),
                onAction = onHeroAction,
                artworkContent = artworkContent,
            )
            // Apparition/disparition Live en transition moteur ;
            // mouvement réduit résolu = instantané. La restauration
            // focus voisin reste portée par la section Live/hôte
            // (onFocusRestore), le contenu sortant n'est pas réarmé.
            EngineAnimatedVisibility(
                visible = liveVisible,
                tokens = transitionTokens.resolve(resolvedProfile.reduceMotion),
            ) {
                Column {
                    Spacer(Modifier.height(20.dp))
                    liveSection()
                }
            }
            Spacer(Modifier.height(20.dp))
            EngineText(text = "Favoris", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(10.dp))
            when (state) {
                // Un catalogue inaccessible n'est jamais présenté comme vide.
                // Chargement/erreur/indisponible/vide : cible D-pad
                // réelle (Retour) portant le focus initial arbitré,
                // jamais un écran mort en attendant le catalogue.
                HomeUiState.Loading -> {
                    EngineLoadingState(
                        title = "Chargement des applications…",
                    )
                    onBack?.let { HomeBackButton(focusTokens, initialFocusTarget, it) }
                }
                HomeUiState.Empty -> {
                    EngineEmptyState(
                        title = "Aucune application installée à afficher.",
                    )
                    onBack?.let { HomeBackButton(focusTokens, initialFocusTarget, it) }
                }
                is HomeUiState.Unavailable -> {
                    EngineUnavailableState(
                        title = when (state.failure) {
                            CatalogFailure.ACCESS_DENIED ->
                                "Accès au catalogue refusé."
                            CatalogFailure.PLATFORM_UNAVAILABLE ->
                                "Catalogue indisponible sur cet appareil."
                        },
                    )
                    onBack?.let { HomeBackButton(focusTokens, initialFocusTarget, it) }
                }
                is HomeUiState.Error -> {
                    EngineErrorState(
                        title = "Applications momentanément indisponibles.",
                        message = state.message,
                        onRetry = onRetry,
                    )
                    onBack?.let { HomeBackButton(focusTokens, initialFocusTarget, it) }
                }
                is HomeUiState.Ready -> {
                    if (state.favorites.isEmpty()) {
                        EngineEmptyState(
                            title = "Aucun favori pour le moment.",
                            message = "${state.appCount} application(s) dans Applications.",
                            actionLabel = "Explorer les applications",
                            onAction = onOpenApps,
                        )
                    } else {
                        FavoritesRow(
                            favorites = state.favorites,
                            tvAppKeys = state.tvAppKeys,
                            tileWidthDp = layout.favoriteTileWidthDp,
                            requestInitialFocus = initialFocusTarget ==
                                HomeInitialFocusTarget.FAVORITES,
                            focusTokens = focusTokens,
                            haloWidthDp = resolvedProfile.focus.haloWidthDp,
                            rememberedKey = rememberedFavoriteKey,
                            rememberedIndex = rememberedFavoriteIndex,
                            onFavoriteFocused = onFavoriteFocused,
                            upFocusRequester = if (
                                homeUpTargetFromFavorites(liveVisible) ==
                                HomeUpTarget.HEADER
                            ) {
                                applicationsFocusRequester
                            } else {
                                null
                            },
                            emptyFocusRequester = applicationsFocusRequester,
                            onRowFocusChanged = { rowHasFocus ->
                                favoritesRowHasFocusNow = rowHasFocus
                                if (rowHasFocus) {
                                    favoritesRowWasFocused = true
                                    favoritesFocusLeftAtKeys = null
                                } else {
                                    favoritesFocusLeftAtKeys =
                                        latestFavoriteKeys
                                }
                            },
                            onAppClick = onAppClick,
                            appArtwork = appArtwork,
                        )
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun FavoritesRow(
    favorites: List<LauncherApp>,
    tvAppKeys: Set<String>?,
    tileWidthDp: Int,
    requestInitialFocus: Boolean,
    focusTokens: EngineFocusTokens,
    haloWidthDp: Float = 6f,
    rememberedKey: String?,
    rememberedIndex: Int,
    onFavoriteFocused: (String) -> Unit,
    /** Haut D-pad sans Live : en-tête. Avec Live : recherche spatiale. */
    upFocusRequester: FocusRequester? = null,
    /** Repli quand le dernier favori focalisé disparaît. */
    emptyFocusRequester: FocusRequester? = null,
    /** Focus rangée remonté à l'écran (repli dernier favori). */
    onRowFocusChanged: (Boolean) -> Unit = {},
    onAppClick: (LauncherApp) -> Unit,
    appArtwork: @Composable (LauncherApp, Modifier) -> Unit,
) {
    val listState = rememberLazyListState()
    // Patron Live (NUV-AMA-004) : index initial calculé une seule fois
    // à la première composition, désarmement au premier focus reçu sur
    // n'importe quelle carte. Un changement de liste (désinstallation,
    // callback catalogue) ne réarme ni focus ni défilement.
    var initialIndex by remember { mutableStateOf<Int?>(null) }
    var initialFocusDone by remember { mutableStateOf(false) }
    var focusedKey by remember { mutableStateOf<String?>(null) }
    var previousKeys by remember { mutableStateOf<List<String>>(emptyList()) }
    val cardFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    // Suppression du favori focalisé (dernier compris) : restaurer
    // chez le voisin, ou à l'en-tête s'il n'en reste aucun. Sans
    // cela le focus tombe dans le vide et la télécommande est morte.
    val keys = favorites.map { it.stableKey() }
    // Snapshot the target before disposal of the focused card sends blur.
    val removal = remember(keys) {
        favoriteRemovalFocusAction(previousKeys, focusedKey, keys)
    }
    LaunchedEffect(keys) {
        cardFocusRequesters.keys.retainAll(keys.toSet())
        when (val action = removal) {
            is FavoriteRemovalFocusAction.Neighbor -> {
                listState.scrollToItem(action.index)
                // Wait for the lazy row to attach the replacement after scrolling.
                androidx.compose.runtime.withFrameNanos { }
                cardFocusRequesters[keys[action.index]]?.requestFocus()
            }
            FavoriteRemovalFocusAction.Header -> {
                focusedKey = null
                emptyFocusRequester?.requestFocus()
            }
            FavoriteRemovalFocusAction.None -> Unit
        }
        previousKeys = keys
    }
    LaunchedEffect(Unit) {
        val keys = favorites.map { it.stableKey() }
        val index = restoreFocusIndex(keys, rememberedKey, rememberedIndex) ?: 0
        initialIndex = index
        // Défiler d'abord : l'élément restauré peut être hors écran
        // (retour HOME, désinstallation de l'entrée focalisée).
        if (favorites.isNotEmpty()) listState.scrollToItem(index)
    }
    LazyRow(
        state = listState,
        // Marge interne : halo/contour des tuiles de bord non rognés,
        // élargie si le profil premium demande un halo plus large.
        contentPadding = PaddingValues(
            horizontal = homeRowContentPaddingDp(12, haloWidthDp).dp,
            vertical = homeRowContentPaddingDp(12, haloWidthDp).dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxWidth()
            .onFocusChanged { focusState ->
                onRowFocusChanged(focusState.hasFocus)
                if (shouldForgetFavoriteFocus(
                        rowHasFocus = focusState.hasFocus,
                        keysBefore = previousKeys,
                        keysNow = favorites.map { it.stableKey() },
                    )
                ) {
                    focusedKey = null
                }
            },
    ) {
        itemsIndexed(favorites, key = { _, app -> app.stableKey() }) { index, app ->
            EngineCard(
                title = app.label,
                subtitle = homeAppKindLabel(app.stableKey(), tvAppKeys),
                badge = "Favori",
                onClick = { onAppClick(app) },
                width = tileWidthDp.dp,
                artworkHeight = ((tileWidthDp * 9 / 16) - 40).coerceAtLeast(72).dp,
                focusTokens = focusTokens.copy(
                    requestInitialFocus = requestInitialFocus &&
                        index == initialIndex && !initialFocusDone,
                ),
                modifier = Modifier
                    .focusRequester(
                        cardFocusRequesters.getOrPut(app.stableKey()) {
                            FocusRequester()
                        },
                    )
                    .then(
                        if (upFocusRequester != null) {
                            Modifier.focusProperties { up = upFocusRequester }
                        } else {
                            Modifier
                        },
                    )
                    .onFocusChanged { focusState ->
                        if (focusState.isFocused) {
                            initialFocusDone = true
                            focusedKey = app.stableKey()
                            onFavoriteFocused(app.stableKey())
                        }
                    },
            ) {
                appArtwork(app, Modifier.fillMaxSize())
            }
        }
    }
}

/** Cible D-pad des états sans favori focalisable. */
@Composable
private fun HomeBackButton(
    focusTokens: EngineFocusTokens,
    initialFocusTarget: HomeInitialFocusTarget,
    onBack: () -> Unit,
) {
    Spacer(Modifier.height(12.dp))
    Row(modifier = Modifier.fillMaxWidth()) {
        EngineButton(
            label = "Retour",
            onClick = onBack,
            focusTokens = focusTokens.copy(
                requestInitialFocus =
                    initialFocusTarget == HomeInitialFocusTarget.STATE_ACTION,
            ),
        )
    }
}
