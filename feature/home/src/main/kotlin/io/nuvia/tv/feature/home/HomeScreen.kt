package io.nuvia.tv.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import io.nuvia.design.core.HeroAction
import io.nuvia.design.core.HeroArtwork
import io.nuvia.design.core.HeroContentState
import io.nuvia.design.core.HeroItem
import io.nuvia.design.ui.EnginePanel
import io.nuvia.design.ui.EngineText
import io.nuvia.design.ui.HeroBanner
import io.nuvia.tv.model.CatalogFailure
import io.nuvia.tv.model.LauncherApp

/**
 * Premier écran d'accueil NUV-AMA-001.
 * Le thème, le héros, les panneaux et les textes viennent de Nuvia Design via
 * :design:bridge. L'artwork reste fourni par l'appelant : aucun chargeur inventé.
 */
@Composable
fun HomeScreen(
    state: HomeUiState,
    heroState: HeroContentState,
    tokens: DesignTokens = DesignTokens(),
    rememberedFavoriteKey: String? = null,
    rememberedFavoriteIndex: Int = 0,
    onAppClick: (LauncherApp) -> Unit,
    onOpenApps: () -> Unit,
    onOpenSettings: () -> Unit,
    onHeroAction: (HeroItem, HeroAction) -> Unit = { _, _ -> },
    onBack: () -> Unit = {},
    artworkContent: @Composable (HeroArtwork, Modifier) -> Unit,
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
        val layout = homeLayoutForWidthDp(maxWidth.value.toInt())
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = layout.horizontalMarginDp.dp, vertical = 24.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                EngineText(
                    text = "Nuvia",
                    style = MaterialTheme.typography.headlineLarge,
                    modifier = Modifier.weight(1f),
                )
                HomeActionButton("Applications", onOpenApps)
                Spacer(Modifier.width(12.dp))
                HomeActionButton("Réglages", onOpenSettings)
            }
            Spacer(Modifier.height(16.dp))
            HeroBanner(
                state = heroState,
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(layout.heroHeightFraction),
                onAction = onHeroAction,
                artworkContent = artworkContent,
            )
            Spacer(Modifier.height(20.dp))
            EngineText(text = "Favoris", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(10.dp))
            when (state) {
                HomeUiState.Loading -> HomeMessage(tokens, "Chargement des applications…")
                HomeUiState.Empty -> HomeMessage(tokens, "Aucune application installée à afficher.")
                is HomeUiState.Unavailable -> HomeMessage(
                    tokens,
                    when (state.failure) {
                        CatalogFailure.ACCESS_DENIED -> "Accès au catalogue refusé."
                        CatalogFailure.PLATFORM_UNAVAILABLE -> "Catalogue indisponible sur cet appareil."
                    },
                )
                is HomeUiState.Error -> HomeMessage(tokens, state.message)
                is HomeUiState.Ready -> {
                    if (state.favorites.isEmpty()) {
                        HomeMessage(
                            tokens,
                            "Aucun favori pour le moment. ${state.appCount} application(s) dans Applications.",
                        )
                    } else {
                        FavoritesRow(
                            favorites = state.favorites,
                            tileWidthDp = layout.favoriteTileWidthDp,
                            rememberedKey = rememberedFavoriteKey,
                            rememberedIndex = rememberedFavoriteIndex,
                            onAppClick = onAppClick,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FavoritesRow(
    favorites: List<LauncherApp>,
    tileWidthDp: Int,
    rememberedKey: String?,
    rememberedIndex: Int,
    onAppClick: (LauncherApp) -> Unit,
) {
    val listState = rememberLazyListState()
    val keys = remember(favorites) { favorites.map { it.stableKey() } }
    val initialIndex = remember(keys, rememberedKey, rememberedIndex) {
        restoreFocusIndex(keys, rememberedKey, rememberedIndex) ?: 0
    }
    val focusRequesters = remember(keys) { keys.associateWith { FocusRequester() } }
    LaunchedEffect(keys, initialIndex) {
        listState.scrollToItem(initialIndex)
        // Focus initial / restauré, une seule autorité : cet écran.
        runCatching { focusRequesters[keys[initialIndex]]?.requestFocus() }
    }
    LazyRow(
        state = listState,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        itemsIndexed(favorites, key = { _, app -> app.stableKey() }) { _, app ->
            AppTile(
                app = app,
                widthDp = tileWidthDp,
                focusRequester = focusRequesters.getValue(app.stableKey()),
                onClick = { onAppClick(app) },
            )
        }
    }
}

@Composable
private fun AppTile(
    app: LauncherApp,
    widthDp: Int,
    focusRequester: FocusRequester,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = Modifier
            .width(widthDp.dp)
            .height((widthDp * 9 / 16).dp)
            .clip(shape)
            .background(
                if (focused) MaterialTheme.colorScheme.secondaryContainer
                else MaterialTheme.colorScheme.surfaceVariant,
            )
            .border(
                width = if (focused) 3.dp else 1.dp,
                color = if (focused) MaterialTheme.colorScheme.secondary
                else MaterialTheme.colorScheme.outline,
                shape = shape,
            )
            .focusRequester(focusRequester)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick)
            .semantics { contentDescription = "Lancer ${app.label}" }
            .padding(16.dp),
        contentAlignment = Alignment.BottomStart,
    ) {
        EngineText(
            text = app.label,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun HomeActionButton(label: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier = Modifier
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
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick)
            .semantics { contentDescription = label }
            .padding(horizontal = 20.dp, vertical = 10.dp),
    ) {
        EngineText(text = label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun HomeMessage(tokens: DesignTokens, message: String) {
    EnginePanel(tokens = tokens, modifier = Modifier.fillMaxWidth()) {
        EngineText(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.semantics { contentDescription = message },
        )
    }
}
