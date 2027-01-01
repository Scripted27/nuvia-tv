package io.nuvia.tv.feature.home

import io.nuvia.tv.model.CatalogFailure
import io.nuvia.tv.model.CatalogSnapshot
import io.nuvia.tv.model.DeviceCapabilities
import io.nuvia.tv.model.LauncherApp

/** États d'accueil indépendants des services Android (NUV-AMA-001). */
sealed interface HomeUiState {
    data object Loading : HomeUiState
    data object Empty : HomeUiState
    data class Unavailable(val failure: CatalogFailure) : HomeUiState
    data class Error(val message: String) : HomeUiState
    data class Ready(
        val favorites: List<LauncherApp>,
        val appCount: Int,
        /**
         * Clés (package/activité) des entrées TV, telles que découvertes par
         * la plateforme et transmises par l'hôte. `null` = information non
         * fournie : l'écran n'affirme alors rien sur le type d'entrée.
         * Jamais reconstruit côté interface.
         */
        val tvAppKeys: Set<String>? = null,
    ) : HomeUiState
}

/**
 * Résout l'accueil depuis le contrat métier existant.
 * Un échec catalogue n'est jamais assimilé à un catalogue vide.
 */
fun resolveHomeState(
    snapshot: CatalogSnapshot,
    favoriteIds: Set<String>,
    tvAppKeys: Set<String>? = null,
): HomeUiState = when (snapshot) {
    CatalogSnapshot.Loading -> HomeUiState.Loading
    is CatalogSnapshot.Unavailable -> HomeUiState.Unavailable(snapshot.reason)
    is CatalogSnapshot.Ready -> {
        if (snapshot.apps.isEmpty()) {
            HomeUiState.Empty
        } else {
            val byKey = snapshot.apps.associateBy { it.id.packageName + "/" + it.id.activityName }
            // Ordre des favoris = ordre d'insertion de l'ensemble fourni par l'appelant.
            val favorites = favoriteIds.mapNotNull { byKey[it] }
            HomeUiState.Ready(
                favorites = favorites,
                appCount = snapshot.apps.size,
                tvAppKeys = tvAppKeys?.intersect(byKey.keys),
            )
        }
    }
}

fun LauncherApp.stableKey(): String = id.packageName + "/" + id.activityName

/**
 * Restauration de focus déterministe : élément mémorisé s'il existe encore,
 * sinon voisin qui a pris sa place, sinon premier, sinon aucun.
 */
fun restoreFocusIndex(
    itemKeys: List<String>,
    rememberedKey: String?,
    rememberedIndex: Int,
): Int? {
    if (itemKeys.isEmpty()) return null
    val exact = itemKeys.indexOf(rememberedKey)
    if (exact >= 0) return exact
    return rememberedIndex.coerceIn(0, itemKeys.lastIndex)
}

/** Adaptation 720p / 1080p / 4K exprimée en dp logiques, sans supposer un appareil. */
data class HomeLayout(val horizontalMarginDp: Int, val favoriteTileWidthDp: Int, val heroHeightFraction: Float)

fun homeLayoutForWidthDp(widthDp: Int): HomeLayout = when {
    widthDp < 960 -> HomeLayout(horizontalMarginDp = 32, favoriteTileWidthDp = 160, heroHeightFraction = 0.52f)
    widthDp < 1600 -> HomeLayout(horizontalMarginDp = 48, favoriteTileWidthDp = 196, heroHeightFraction = 0.56f)
    else -> HomeLayout(horizontalMarginDp = 64, favoriteTileWidthDp = 240, heroHeightFraction = 0.60f)
}

/** Libellé de type d'entrée, seulement si la plateforme l'a réellement fourni. */
fun homeAppKindLabel(key: String, tvAppKeys: Set<String>?): String? = when {
    tvAppKeys == null -> null
    key in tvAppKeys -> "Application TV"
    else -> "Sans entrée TV"
}

/** Sections de l'accueil adaptatif (NUV-AMA-003). */
enum class HomeSection { HERO, LIVE, FAVORITES }

/**
 * Architecture d'accueil adaptative : la section Live n'existe que si
 * une source réelle utilisable est prouvée par les capacités
 * (`showLive`). Sur MiBox sans source, elle est totalement absente,
 * sans trou ni arrêt D-pad. Sans capacités fournies, accueil actuel.
 */
fun homeSections(capabilities: DeviceCapabilities): List<HomeSection> =
    if (capabilities.showLive) {
        listOf(HomeSection.HERO, HomeSection.LIVE, HomeSection.FAVORITES)
    } else {
        listOf(HomeSection.HERO, HomeSection.FAVORITES)
    }

/**
 * Voisin stable quand la section Live disparaît pendant la navigation
 * (capacité retirée) : le focus revient aux favoris, jamais perdu.
 * `null` si Live n'a pas disparu.
 */
fun homeFocusNeighborAfterLiveGone(
    previous: List<HomeSection>,
    current: List<HomeSection>,
): HomeSection? =
    if (HomeSection.LIVE in previous && HomeSection.LIVE !in current) {
        HomeSection.FAVORITES
    } else {
        null
    }
