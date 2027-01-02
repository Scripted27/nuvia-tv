package io.nuvia.tv.feature.settings

import io.nuvia.design.core.ColorPalettes
import io.nuvia.design.core.EngineMaterialKind
import io.nuvia.design.core.ThemeAppearanceTokens
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** MUSE-DEV-003 préréglages thème + MUSE-DEV-007 assistant initial. */
class ThemePresetsOnboardingTest {

    @Test fun everyPresetAppliesAndIsDetectedAsActive() {
        ThemePreset.entries.forEach { preset ->
            val selection = themePresetSelection(preset)
            assertEquals(
                preset,
                activeThemePreset(selection.palette, selection.appearance),
            )
        }
    }

    @Test fun presetsAreDistinct() {
        val selections = ThemePreset.entries.map { themePresetSelection(it) }
        assertEquals(selections.size, selections.toSet().size)
    }

    @Test fun glassPresetMatchesEngineMaterialMapping() {
        val verre = themePresetSelection(ThemePreset.VERRE)
        assertEquals(EngineMaterialKind.GLASS, verre.materialKind)
        // Même couple opacité/flou que appearanceForMaterialKind(GLASS).
        val viaMaterial = appearanceForMaterialKind(
            ThemeAppearanceTokens(),
            EngineMaterialKind.GLASS,
        )
        assertEquals(viaMaterial.materialOpacity, verre.appearance.materialOpacity)
        assertEquals(viaMaterial.blurRadiusDp, verre.appearance.blurRadiusDp)
    }

    @Test fun customisedAppearanceIsNoPreset() {
        val sombre = themePresetSelection(ThemePreset.SOMBRE)
        val retouched = sombre.appearance.copy(contrast = 1.3f)
        assertNull(activeThemePreset(sombre.palette, retouched))
        assertNull(
            activeThemePreset(ColorPalettes.light, sombre.appearance),
        )
    }

    @Test fun onboardingOmitsLiveWithoutCapability() {
        assertEquals(
            listOf(
                OnboardingStep.BIENVENUE,
                OnboardingStep.FAVORIS,
                OnboardingStep.APPARENCE,
                OnboardingStep.TERMINE,
            ),
            onboardingSteps(showLive = false),
        )
        assertTrue(OnboardingStep.LIVE in onboardingSteps(showLive = true))
    }

    @Test fun onboardingNavigationIsBounded() {
        var state = OnboardingState(showLive = false)
        assertEquals(OnboardingStep.BIENVENUE, state.currentStep)
        assertEquals(state, state.back())
        repeat(10) { state = state.next() }
        assertEquals(OnboardingStep.TERMINE, state.currentStep)
        assertEquals(state, state.next())
        assertEquals(OnboardingStep.APPARENCE, state.back().currentStep)
    }

    @Test fun onboardingOutcomesAreExplicitAndDistinct() {
        val start = OnboardingState(showLive = true)
        assertNull(start.confirmOutcome())
        assertEquals(
            OnboardingOutcome.Skipped(OnboardingStep.BIENVENUE),
            start.skipOutcome(),
        )
        var end = start
        while (!end.isLastStep) end = end.next()
        assertEquals(OnboardingOutcome.Completed, end.confirmOutcome())
        assertNull(end.skipOutcome())
    }
}
