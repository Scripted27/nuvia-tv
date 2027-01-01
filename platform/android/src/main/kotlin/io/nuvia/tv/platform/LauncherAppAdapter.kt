package io.nuvia.tv.platform

import io.nuvia.tv.model.AppId
import io.nuvia.tv.model.LauncherApp

/** Pure preferences value, persisted by [LauncherPreferencesRepository]. */
data class LauncherPreferences(
    val favourites: Set<AppId> = emptySet(),
    /** User order of favourites, most significant first. */
    val favouriteOrder: List<AppId> = emptyList(),
    /** Opaque theme identifier owned by the design engine contract. */
    val themeId: String? = null,
    val lastLaunched: AppId? = null,
)


/**
 * Lossless bridge between platform discovery and the common contract.
 *
 * [LauncherApp] (core:model, architect-owned) carries only identity and
 * label. The TV/phone distinction discovered by the platform would be lost
 * by a bare `map { it.toLauncherApp() }`, so consumers that need it use
 * this entry: [app] is the common contract, [isTvApp] is preserved beside
 * it, and [toDiscoveredApp] round-trips exactly. Favourite state is joined
 * here too, keyed by the stable package+activity identity, so Amande's UI
 * never re-derives it and Noisette never duplicates UI logic.
 */
data class LauncherCatalogEntry(
    val app: LauncherApp,
    val isTvApp: Boolean,
    val isFavourite: Boolean = false,
    /** 0-based rank inside the user's favourite order, null if not favourite. */
    val favouriteRank: Int? = null,
) {
    fun toDiscoveredApp(): DiscoveredApp =
        DiscoveredApp(id = app.id, label = app.label, isTvApp = isTvApp)
}

fun DiscoveredApp.toCatalogEntry(preferences: LauncherPreferences): LauncherCatalogEntry {
    val rank = preferences.favouriteOrder.indexOf(id).takeIf { it >= 0 }
    return LauncherCatalogEntry(
        app = toLauncherApp(),
        isTvApp = isTvApp,
        isFavourite = id in preferences.favourites,
        favouriteRank = rank,
    )
}

/**
 * Favourites first, in the user's stored order; then the remaining apps in
 * discovery order (TV first, then label). Identity is package+activity, so
 * a label, icon or version change of the same entry point keeps its
 * favourite and rank; a renamed activity is a different identity and is
 * never silently merged.
 */
fun List<DiscoveredApp>.toCatalogEntries(
    preferences: LauncherPreferences,
): List<LauncherCatalogEntry> {
    val entries = map { it.toCatalogEntry(preferences) }
    val favourites = entries.filter { it.isFavourite }
        .sortedBy { it.favouriteRank ?: Int.MAX_VALUE }
    val rest = entries.filterNot { it.isFavourite }
    return favourites + rest
}
