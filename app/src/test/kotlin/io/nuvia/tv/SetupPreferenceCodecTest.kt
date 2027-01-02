package io.nuvia.tv

import androidx.datastore.preferences.core.*
import io.nuvia.tv.feature.settings.OnboardingStep
import org.junit.Assert.*
import org.junit.Test

class SetupPreferenceCodecTest {
    @Test fun emptyCatalogueRefreshDoesNotSkipFirstRun() {
        val prefs = mutablePreferencesOf(
            stringSetPreferencesKey("favourites") to emptySet<String>(),
            stringPreferencesKey("favourite_order") to "",
        )
        SetupPreferenceCodec.initialize(prefs)
        assertEquals(SetupState("in_progress", OnboardingStep.BIENVENUE.name), SetupPreferenceCodec.decode(prefs))
        assertEquals(emptySet<String>(), prefs[stringSetPreferencesKey("favourites")])
    }

    @Test fun meaningfulExistingDataMigratesWithoutForcingSetup() {
        val data = listOf(
            mutablePreferencesOf(stringPreferencesKey("last_launched") to "existing"),
            mutablePreferencesOf(stringSetPreferencesKey("favourites") to setOf("existing")),
            mutablePreferencesOf(stringPreferencesKey("theme_id") to "dark"),
            mutablePreferencesOf(booleanPreferencesKey("render.reduced") to false),
        )
        for (prefs in data) {
            val original = prefs.asMap().toMap()
            SetupPreferenceCodec.initialize(prefs)
            assertEquals(SetupState("legacy", null), SetupPreferenceCodec.decode(prefs))
            original.forEach { (key, value) -> assertEquals(value, prefs.asMap()[key]) }
        }
    }

    @Test fun resumedOrFinishedSetupIsNeverOverwrittenByMigration() {
        for (status in listOf("in_progress", "completed", "skipped", "legacy")) {
            val prefs = mutablePreferencesOf(
                SetupPreferenceCodec.statusKey to status,
                SetupPreferenceCodec.stepKey to OnboardingStep.APPARENCE.name,
                stringPreferencesKey("last_launched") to "existing",
            )
            SetupPreferenceCodec.initialize(prefs)
            assertEquals(SetupState(status, OnboardingStep.APPARENCE.name), SetupPreferenceCodec.decode(prefs))
        }
    }
}
