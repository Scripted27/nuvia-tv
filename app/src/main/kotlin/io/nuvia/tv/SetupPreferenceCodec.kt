package io.nuvia.tv

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import io.nuvia.tv.feature.settings.OnboardingStep

internal data class SetupState(val status: String, val step: String?) {
    val inProgress: Boolean get() = status == "in_progress"
}

/** Migration is atomic with the rest of the launcher preferences. */
internal object SetupPreferenceCodec {
    val statusKey = stringPreferencesKey("setup.status")
    val stepKey = stringPreferencesKey("setup.step")

    fun decode(prefs: Preferences): SetupState =
        SetupState(prefs[statusKey].orEmpty(), prefs[stepKey])

    fun initialize(prefs: MutablePreferences) {
        if (prefs[statusKey] in setOf("in_progress", "completed", "skipped", "legacy")) return
        // Refresh can create empty favourite/order keys on a brand-new install.
        // Only meaningful legacy values or an actual saved render choice count.
        val legacy = prefs.asMap().keys.any { it.name.startsWith("render.") } ||
            !prefs[stringSetPreferencesKey("favourites")].isNullOrEmpty() ||
            !prefs[stringPreferencesKey("favourite_order")].isNullOrBlank() ||
            !prefs[stringPreferencesKey("theme_id")].isNullOrBlank() ||
            !prefs[stringPreferencesKey("last_launched")].isNullOrBlank()
        prefs[statusKey] = if (legacy) "legacy" else "in_progress"
        if (legacy) prefs.remove(stepKey) else prefs[stepKey] = OnboardingStep.BIENVENUE.name
    }
}
