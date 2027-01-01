package io.nuvia.tv.platform

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.nuvia.tv.model.AppId
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import java.io.IOException

/**
 * Last known catalogue, persisted locally so the launcher opens with real
 * content offline and after process death, before any fresh query returns.
 * Encoding is line based: package/activity, label and TV flag separated by
 * tabs; labels containing tabs or newlines are sanitised on write.
 */
class CatalogCache(private val dataStore: DataStore<Preferences>) {

    constructor(context: Context) : this(context.applicationContext.launcherDataStore)

    suspend fun store(apps: List<DiscoveredApp>) {
        val encoded = apps.joinToString("\n") { app ->
            listOf(
                encodeAppId(app.id),
                app.label.replace('\t', ' ').replace('\n', ' '),
                if (app.isTvApp) "tv" else "app",
            ).joinToString("\t")
        }
        dataStore.edit { prefs -> prefs[KEY_CATALOG] = encoded }
    }

    suspend fun load(): List<DiscoveredApp> {
        val raw = runCatching {
            dataStore.data
                .catch { error -> if (error is IOException) emit(androidx.datastore.preferences.core.emptyPreferences()) else throw error }
                .first()[KEY_CATALOG]
        }.getOrNull() ?: return emptyList()
        return decodeCatalog(raw)
    }

    private companion object {
        val KEY_CATALOG = stringPreferencesKey("catalog_cache_v1")
    }
}

internal fun decodeCatalog(raw: String): List<DiscoveredApp> =
    raw.lineSequence().mapNotNull { line ->
        val parts = line.split('\t')
        if (parts.size != 3) return@mapNotNull null
        val id: AppId = decodeAppId(parts[0]) ?: return@mapNotNull null
        DiscoveredApp(id = id, label = parts[1].ifBlank { id.packageName }, isTvApp = parts[2] == "tv")
    }.toList()
