package io.nuvia.tv.platform

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.nuvia.tv.model.AppId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

/** Single DataStore file for launcher preferences and favourites. */
val Context.launcherDataStore: DataStore<Preferences> by preferencesDataStore(name = "launcher_preferences")

/** Stable on-disk encoding of an [AppId]: "package/activity". */
internal fun encodeAppId(id: AppId): String = "${id.packageName}/${id.activityName}"

internal fun decodeAppId(raw: String): AppId? {
    val separator = raw.indexOf('/')
    if (separator <= 0 || separator == raw.lastIndex || raw.lastIndexOf('/') != separator ||
        '\n' in raw || '\r' in raw) return null
    val packageName = raw.substring(0, separator)
    val activityName = raw.substring(separator + 1)
    if (packageName.isBlank() || activityName.isBlank()) return null
    return AppId(packageName = packageName, activityName = activityName)
}

/**
 * Preferences and favourites persistence, fully local and offline.
 * A corrupted store degrades to defaults instead of crashing the launcher;
 * unknown or malformed entries are ignored, never invented.
 */
class LauncherPreferencesRepository(
    private val dataStore: DataStore<Preferences>,
) {
    constructor(context: Context) : this(context.applicationContext.launcherDataStore)

    val preferences: Flow<LauncherPreferences> = dataStore.data
        .catch { error -> if (error is IOException) emit(androidx.datastore.preferences.core.emptyPreferences()) else throw error }
        .map { prefs ->
            val favourites = prefs[KEY_FAVOURITES].orEmpty().mapNotNull(::decodeAppId).toSet()
            val order = prefs[KEY_FAVOURITE_ORDER]
                ?.split(SEPARATOR)?.mapNotNull(::decodeAppId)
                ?.filter { it in favourites }?.distinct()
                .orEmpty()
            LauncherPreferences(
                favourites = favourites,
                favouriteOrder = order + (favourites - order.toSet()),
                themeId = prefs[KEY_THEME_ID],
                lastLaunched = prefs[KEY_LAST_LAUNCHED]?.let(::decodeAppId),
            )
        }

    suspend fun setFavourite(id: AppId, favourite: Boolean) = updateFavourite(id, favourite)

    /** Read and invert inside the same serialized edit, including rapid Menu presses. */
    suspend fun toggleFavourite(id: AppId) = updateFavourite(id, null)

    private suspend fun updateFavourite(id: AppId, requested: Boolean?) {
        val key = encodeAppId(id)
        dataStore.edit { prefs ->
            val current = prefs[KEY_FAVOURITES].orEmpty().toMutableSet()
            val order = prefs[KEY_FAVOURITE_ORDER]?.split(SEPARATOR).orEmpty()
                .filter { it in current }.distinct().toMutableList()
            if (requested ?: (key !in current)) {
                current.add(key)
                if (key !in order) order.add(key)
            } else {
                current.remove(key)
                order.remove(key)
            }
            prefs[KEY_FAVOURITES] = current
            prefs[KEY_FAVOURITE_ORDER] = order.joinToString(SEPARATOR)
        }
    }

    suspend fun setFavouriteOrder(order: List<AppId>) {
        dataStore.edit { prefs ->
            val favourites = prefs[KEY_FAVOURITES].orEmpty()
            prefs[KEY_FAVOURITE_ORDER] = order.map(::encodeAppId).distinct()
                .filter { it in favourites }
                .joinToString(SEPARATOR)
        }
    }

    suspend fun setThemeId(themeId: String?) {
        dataStore.edit { prefs ->
            if (themeId == null) prefs.remove(KEY_THEME_ID) else prefs[KEY_THEME_ID] = themeId
        }
    }

    suspend fun recordLaunch(id: AppId) {
        dataStore.edit { prefs -> prefs[KEY_LAST_LAUNCHED] = encodeAppId(id) }
    }

    /** Drop favourites whose package disappeared; returns how many were removed. */
    suspend fun pruneFavourites(installedPackages: Set<String>): Int {
        var removed = 0
        dataStore.edit { prefs ->
            val current = prefs[KEY_FAVOURITES].orEmpty()
            val kept = current.filter { raw ->
                decodeAppId(raw)?.packageName in installedPackages
            }.toSet()
            removed = current.size - kept.size
            prefs[KEY_FAVOURITES] = kept
            prefs[KEY_FAVOURITE_ORDER] = prefs[KEY_FAVOURITE_ORDER]
                ?.split(SEPARATOR)?.filter { it in kept }?.joinToString(SEPARATOR).orEmpty()
        }
        return removed
    }

    /**
     * Drop favourites whose exact package+activity identity is absent from a
     * *fresh, successful* catalogue (uninstalled app, or activity renamed by
     * an update). Never call this with a cached/partial catalogue: absence
     * there proves nothing and would erase valid favourites. Returns how
     * many were removed. Order, theme and last launch are untouched.
     */
    suspend fun pruneFavouritesToCatalogue(catalogueIds: Set<AppId>): Int =
        pruneFavouritesToCatalogueIfCurrent(catalogueIds) { true } ?: 0

    /**
     * Same pruning, but only if [isCurrent] still holds when the DataStore
     * edit actually runs. This is the guard that stops a stale concurrent
     * refresh from erasing favourites against an outdated catalogue: the
     * check happens inside the serialised edit, not before it. Returns how
     * many were removed, or null when the prune was skipped as stale.
     */
    suspend fun pruneFavouritesToCatalogueIfCurrent(
        catalogueIds: Set<AppId>,
        isCurrent: () -> Boolean,
    ): Int? {
        var removed: Int? = null
        dataStore.edit { prefs ->
            if (!isCurrent()) return@edit
            val current = prefs[KEY_FAVOURITES].orEmpty()
            val kept = current.filter { raw -> decodeAppId(raw) in catalogueIds }.toSet()
            removed = current.size - kept.size
            prefs[KEY_FAVOURITES] = kept
            prefs[KEY_FAVOURITE_ORDER] = prefs[KEY_FAVOURITE_ORDER]
                ?.split(SEPARATOR)?.filter { it in kept }?.joinToString(SEPARATOR).orEmpty()
        }
        return removed
    }

    private companion object {
        const val SEPARATOR = "\n"
        val KEY_FAVOURITES = stringSetPreferencesKey("favourites")
        val KEY_FAVOURITE_ORDER = stringPreferencesKey("favourite_order")
        val KEY_THEME_ID = stringPreferencesKey("theme_id")
        val KEY_LAST_LAUNCHED = stringPreferencesKey("last_launched")
    }
}
