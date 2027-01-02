package io.nuvia.tv

import android.content.Context
import androidx.datastore.preferences.core.*
import io.nuvia.design.core.*
import io.nuvia.tv.platform.launcherDataStore
import kotlinx.coroutines.flow.*
import java.io.IOException

internal data class RenderChoices(
    val tier: EngineRenderProfile = EngineRenderProfile.BALANCED,
    val material: EngineMaterialKind? = null,
    val transition: EngineTransitionKind = EngineTransitionTokens().kind,
    val reduced: Boolean = false,
)

private val tierKey = stringPreferencesKey("render.tier")
private val materialKey = stringPreferencesKey("render.material")
private val transitionKey = stringPreferencesKey("render.transition")
private val reducedKey = booleanPreferencesKey("render.reduced")

internal class RenderPreferences(context: Context) {
    private val store = context.applicationContext.launcherDataStore
    val choices = store.data.map { prefs ->
        RenderChoices(
            tier = EngineRenderProfile.entries.find { it.name == prefs[tierKey] } ?: EngineRenderProfile.BALANCED,
            material = EngineMaterialKind.entries.find { it.name == prefs[materialKey] },
            transition = EngineTransitionKind.entries.find { it.name == prefs[transitionKey] }
                ?: EngineTransitionTokens().kind,
            reduced = prefs[reducedKey] ?: false,
        )
    }.catch { if (it is IOException) emit(RenderChoices()) else throw it }

    suspend fun save(value: RenderChoices) {
        store.edit { prefs ->
            prefs[tierKey] = value.tier.name
            prefs[transitionKey] = value.transition.name
            prefs[reducedKey] = value.reduced
            if (value.material == null) prefs.remove(materialKey)
            else prefs[materialKey] = value.material.name
        }
    }
}
