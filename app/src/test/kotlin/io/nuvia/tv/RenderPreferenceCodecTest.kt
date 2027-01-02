package io.nuvia.tv

import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import io.nuvia.design.core.*
import org.junit.Assert.*
import org.junit.Test

class RenderPreferenceCodecTest {
    @Test fun preservesAllGroupsAndUnrelatedKeys() {
        val preferences = mutablePreferencesOf(stringPreferencesKey("favourite_order") to "existing")
        val choices = RenderChoices(
            material = EngineMaterialKind.GLASS,
            appearance = ThemeAppearanceTokens(blurRadiusDp = 12f, contrast = 1.4f),
            palette = ColorPalettes.light,
            typography = TypographyCustomizationTokens(fontWeight = 700, fontSizeSp = 24f),
            tabs = TabPresentationTokens(placement = TabBarPlacement.BOTTOM, widthDp = 500f),
            menu = MenuPresentationTokens(placement = MenuPlacement.FLOATING, widthDp = 360f),
            reduced = true,
            recommendationsEnabled = true,
        )
        RenderChoiceCodec.encode(preferences, choices)
        assertEquals(choices, RenderChoiceCodec.decode(preferences))
        assertEquals("existing", preferences[stringPreferencesKey("favourite_order")])
    }

    @Test fun invalidGroupDoesNotResetOtherPreferenceGroups() {
        val preferences = mutablePreferencesOf(floatPreferencesKey("render.appearance.contrast") to Float.NaN,
            stringPreferencesKey("render.tabs.placement") to "BOTTOM")
        val decoded = RenderChoiceCodec.decode(preferences)
        assertEquals(ThemeAppearanceTokens(), decoded.appearance)
        assertEquals(TabBarPlacement.BOTTOM, decoded.tabs.placement)
    }
}
