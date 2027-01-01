package io.nuvia.tv.platform

import io.nuvia.tv.model.AppId
import io.nuvia.tv.model.LauncherApp

/**
 * One launchable entry point found on the device, current user only.
 * [isTvApp] is true when the entry point declares LEANBACK_LAUNCHER.
 * Icons are loaded on demand through [AndroidAppCatalog.loadIcon] so a
 * catalogue snapshot stays cheap and never holds Drawables.
 */
data class DiscoveredApp(
    val id: AppId,
    val label: String,
    val isTvApp: Boolean,
) {
    fun toLauncherApp(): LauncherApp = LauncherApp(id = id, label = label)
}

/** TV entries first, then case-insensitive label, then stable identity. */
internal fun sortDiscovered(apps: Collection<DiscoveredApp>): List<DiscoveredApp> =
    apps.sortedWith(
        compareByDescending<DiscoveredApp> { it.isTvApp }
            .thenBy { it.label.lowercase() }
            .thenBy { it.id.packageName }
            .thenBy { it.id.activityName },
    )

/** A package may expose both a TV and a phone entry point: keep the TV one. */
internal fun dedupeDiscovered(apps: List<DiscoveredApp>): List<DiscoveredApp> {
    val byId = LinkedHashMap<AppId, DiscoveredApp>()
    for (app in apps) {
        val existing = byId[app.id]
        if (existing == null || (app.isTvApp && !existing.isTvApp)) byId[app.id] = app
    }
    return sortDiscovered(byId.values)
}
