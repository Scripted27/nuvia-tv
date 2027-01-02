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
        // Flou identique à appearanceForMaterialKind(GLASS) ;
        // opacité relevée à 0,80 pour le contraste AA pire cas
        // (voir presetContrastMeetsAa).
        val viaMaterial = appearanceForMaterialKind(
            ThemeAppearanceTokens(),
            EngineMaterialKind.GLASS,
        )
        assertTrue(verre.appearance.materialOpacity >= 0.80f)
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

    @Test fun themeIdRoundTripsAndUnknownIsNull() {
        // Contrat Noisette : themeId opaque persisté plateforme.
        ThemePreset.entries.forEach { preset ->
            assertEquals(preset, themePresetFromId(preset.themeId))
        }
        assertEquals(
            ThemePreset.entries.size,
            ThemePreset.entries.map { it.themeId }.toSet().size,
        )
        assertNull(themePresetFromId(null))
        assertNull(themePresetFromId("inconnu"))
    }

    @Test fun presetContrastMeetsAa() {
        // Ratios WCAG calculés sur les tokens réels des palettes.
        // Texte et texte secondaire >= 4,5:1 (AA) sur fond,
        // surface et surface élevée, pour les 4 préréglages.
        ThemePreset.entries.forEach { preset ->
            val palette = themePresetSelection(preset).palette
            listOf(palette.background, palette.surface, palette.elevatedSurface)
                .forEach { bg ->
                    assertTrue(contrastRatio(palette.text, bg) >= 4.5)
                    assertTrue(contrastRatio(palette.secondaryText, bg) >= 4.5)
                    assertTrue(contrastRatio(palette.focus, bg) >= 3.0)
                }
            assertTrue(contrastRatio(palette.onPrimary, palette.primary) >= 4.5)
        }
        // Verre pire cas : surface à l'opacité du préréglage
        // composée sur fond blanc (backdrop le plus clair).
        val verre = themePresetSelection(ThemePreset.VERRE)
        val composited = compositeOverWhite(
            verre.palette.surface,
            verre.appearance.materialOpacity,
        )
        assertTrue(contrastRatio(verre.palette.text, composited) >= 4.5)
        assertTrue(
            contrastRatio(verre.palette.secondaryText, composited) >= 4.5,
        )
    }

    @Test fun onboardingResumeFromSavedIndexIsBounded() {
        assertEquals(
            OnboardingStep.APPARENCE,
            onboardingStateFromSaved(showLive = false, savedStepIndex = 2)
                .currentStep,
        )
        assertEquals(
            OnboardingStep.TERMINE,
            onboardingStateFromSaved(showLive = false, savedStepIndex = 99)
                .currentStep,
        )
        assertEquals(
            OnboardingStep.BIENVENUE,
            onboardingStateFromSaved(showLive = true, savedStepIndex = -3)
                .currentStep,
        )
        // Live disparu entre temps : index reborné, pas d'étape Live.
        val resumed = onboardingStateFromSaved(showLive = false, savedStepIndex = 3)
        assertEquals(OnboardingStep.TERMINE, resumed.currentStep)
    }

    private fun luminance(argb: Long): Double {
        fun channel(shift: Int): Double {
            val c = ((argb shr shift) and 0xFF) / 255.0
            return if (c <= 0.03928) c / 12.92
            else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) +
            0.0722 * channel(0)
    }

    private fun contrastRatio(fg: Long, bg: Long): Double {
        val lf = luminance(fg)
        val lb = luminance(bg)
        return (maxOf(lf, lb) + 0.05) / (minOf(lf, lb) + 0.05)
    }

    private fun compositeOverWhite(argb: Long, alpha: Float): Long {
        fun channel(shift: Int): Long {
            val c = (argb shr shift) and 0xFF
            return Math.round(alpha.toDouble() * c + (1.0 - alpha) * 255.0)
        }
        return (0xFFL shl 24) or (channel(16) shl 16) or
            (channel(8) shl 8) or channel(0)
    }
}
