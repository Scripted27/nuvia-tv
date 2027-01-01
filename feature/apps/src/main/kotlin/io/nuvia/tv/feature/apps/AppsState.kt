package io.nuvia.tv.feature.apps

import io.nuvia.tv.model.CatalogFailure
import io.nuvia.tv.model.CatalogSnapshot
import io.nuvia.tv.model.LauncherApp
import java.text.Collator
import java.util.Locale

sealed interface AppsUiState {
    data object Loading : AppsUiState
    data object Empty : AppsUiState
    data class Unavailable(val failure: CatalogFailure) : AppsUiState
    data class Error(val message: String) : AppsUiState
    data class Ready(val apps: List<LauncherApp>, val favoriteKeys: Set<String>) : AppsUiState
}

fun LauncherApp.stableKey(): String = id.packageName + "/" + id.activityName

fun resolveAppsState(
    snapshot: CatalogSnapshot,
    favoriteKeys: Set<String>,
    locale: Locale = Locale.getDefault(),
): AppsUiState = when (snapshot) {
    CatalogSnapshot.Loading -> AppsUiState.Loading
    is CatalogSnapshot.Unavailable -> AppsUiState.Unavailable(snapshot.reason)
    is CatalogSnapshot.Ready -> {
        if (snapshot.apps.isEmpty()) {
            AppsUiState.Empty
        } else {
            val collator = Collator.getInstance(locale)
            val sorted = snapshot.apps
                .distinctBy { it.stableKey() }
                .sortedWith(compareBy(collator) { it.label })
            AppsUiState.Ready(sorted, favoriteKeys.intersect(sorted.map { it.stableKey() }.toSet()))
        }
    }
}

/** Bascule favori pure ; la persistance appartient au contrat métier, pas à l'écran. */
fun toggleFavorite(favoriteKeys: Set<String>, key: String): Set<String> =
    if (key in favoriteKeys) favoriteKeys - key else favoriteKeys + key

enum class GridDirection { LEFT, RIGHT, UP, DOWN }

/**
 * Déplacement D-pad déterministe dans une grille à [columns] colonnes.
 * Aucun bouclage : un bord laisse le focus en place, jamais de piège ni de saut.
 */
fun moveGridFocus(index: Int, itemCount: Int, columns: Int, direction: GridDirection): Int {
    require(columns > 0)
    if (itemCount <= 0) return 0
    val current = index.coerceIn(0, itemCount - 1)
    val column = current % columns
    return when (direction) {
        GridDirection.LEFT -> if (column == 0) current else current - 1
        GridDirection.RIGHT -> if (column == columns - 1 || current == itemCount - 1) current else current + 1
        GridDirection.UP -> if (current - columns < 0) current else current - columns
        GridDirection.DOWN -> if (current + columns >= itemCount) current else current + columns
    }
}

fun restoreAppsFocusIndex(itemKeys: List<String>, rememberedKey: String?, rememberedIndex: Int): Int? {
    if (itemKeys.isEmpty()) return null
    val exact = itemKeys.indexOf(rememberedKey)
    return if (exact >= 0) exact else rememberedIndex.coerceIn(0, itemKeys.lastIndex)
}

/** Colonnes selon largeur logique : 720p, 1080p et 4K partagent la même règle. */
fun appsColumnsForWidthDp(widthDp: Int): Int = when {
    widthDp < 720 -> 3
    widthDp < 960 -> 4
    widthDp < 1600 -> 6
    else -> 8
}
