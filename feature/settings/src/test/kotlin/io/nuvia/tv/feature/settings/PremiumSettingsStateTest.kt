package io.nuvia.tv.feature.settings

import io.nuvia.design.core.EngineBackdropKind
import io.nuvia.design.core.EngineBackdropTokens
import io.nuvia.design.core.EngineMaterialKind
import io.nuvia.design.core.EngineMaterialTokens
import io.nuvia.design.core.EngineRenderProfile
import io.nuvia.design.core.EngineRenderProfileTokens
import io.nuvia.design.core.EngineTransitionKind
import io.nuvia.design.core.EngineTransitionTokens
import io.nuvia.design.core.RenderCapabilities
import io.nuvia.design.core.ThemeAppearanceTokens
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Lot C premium : résolution, replis, mapping, transitions/focus. */
class PremiumSettingsStateTest {
    private val blurCaps = RenderCapabilities(
        supportsBlur = true,
        supportsTransparency = true,
    )
    private val noBlurCaps = RenderCapabilities(
        supportsBlur = false,
        supportsTransparency = true,
    )
    private val opaqueCaps = RenderCapabilities(
        supportsBlur = false,
        supportsTransparency = false,
    )

    @Test fun reducedRawProfileLosesGlassAndBlurAfterResolve() {
        // Le thème fournit le profil brut : verre + flou présents.
        val raw = EngineRenderProfileTokens(profile = EngineRenderProfile.REDUCED)
        assertEquals(EngineMaterialKind.GLASS, raw.material.kind)
        assertTrue(raw.material.blurRadiusDp > 0f)
        val resolved = resolvePremiumProfile(raw, blurCaps)
        assertEquals(EngineMaterialKind.TRANSLUCENT, resolved.material.kind)
        assertEquals(0f, resolved.material.blurRadiusDp)
        assertEquals(0f, resolved.material.depthDp)
        assertTrue(resolved.reduceMotion)
        assertEquals(0, resolved.focus.animationDurationMs)
    }

    @Test fun enrichedOnlyEnrichesWithRealBlurSupport() {
        val raw = EngineRenderProfileTokens(profile = EngineRenderProfile.ENRICHED)
        val enriched = resolvePremiumProfile(raw, blurCaps)
        assertEquals(EngineMaterialKind.FROSTED, enriched.material.kind)
        assertTrue(enriched.material.blurRadiusDp >= 32f)
        val notEnriched = resolvePremiumProfile(raw, noBlurCaps)
        assertEquals(EngineMaterialKind.GLASS, notEnriched.material.kind)
        assertEquals(raw.material.blurRadiusDp, notEnriched.material.blurRadiusDp)
    }

    @Test fun customPassesMaterialThroughAndAppliesReduceMotionToFocus() {
        val material = EngineMaterialTokens(
            kind = EngineMaterialKind.TRANSLUCENT,
            opacity = 0.5f,
            blurRadiusDp = 0f,
        )
        val raw = EngineRenderProfileTokens(
            profile = EngineRenderProfile.CUSTOM,
            material = material,
            reduceMotion = true,
        )
        val resolved = resolvePremiumProfile(raw, blurCaps)
        assertEquals(material, resolved.material)
        assertEquals(0, resolved.focus.animationDurationMs)
        // Halo/contour restent visibles sans animation.
        assertTrue(resolved.focus.haloWidthDp > 0f)
        assertTrue(resolved.focus.outlineWidthDp > 0f)
    }

    @Test fun balancedKeepsMaterialAndHonoursReduceMotion() {
        val raw = EngineRenderProfileTokens(
            profile = EngineRenderProfile.BALANCED,
            reduceMotion = true,
        )
        val resolved = resolvePremiumProfile(raw, noBlurCaps)
        assertEquals(raw.material, resolved.material)
        assertEquals(0, resolved.focus.animationDurationMs)
    }

    @Test fun profileChoicePreservesCurrentValues() {
        val raw = EngineRenderProfileTokens(
            material = EngineMaterialTokens(opacity = 0.4f),
            reduceMotion = true,
        )
        val chosen = raw.withProfile(EngineRenderProfile.ENRICHED)
        assertEquals(EngineRenderProfile.ENRICHED, chosen.profile)
        assertEquals(0.4f, chosen.material.opacity)
        assertTrue(chosen.reduceMotion)
    }

    @Test fun manualMaterialChoiceSwitchesToCustom() {
        val raw = EngineRenderProfileTokens(profile = EngineRenderProfile.REDUCED)
        val chosen = raw.withMaterialKind(EngineMaterialKind.FROSTED)
        assertEquals(EngineRenderProfile.CUSTOM, chosen.profile)
        assertEquals(EngineMaterialKind.FROSTED, chosen.material.kind)
    }

    @Test fun appearanceMappingPreservesDepthAndBorder() {
        val base = EngineMaterialTokens(
            gradientIntensity = 0.8f,
            depthDp = 12f,
            luminousBorderWidthDp = 2.5f,
        )
        val mapped = premiumMaterialFromAppearance(
            ThemeAppearanceTokens(materialOpacity = 0.5f, blurRadiusDp = 10f),
            base,
        )
        assertEquals(EngineMaterialKind.FROSTED, mapped.kind)
        assertEquals(0.5f, mapped.opacity)
        assertEquals(10f, mapped.blurRadiusDp)
        assertEquals(0.8f, mapped.gradientIntensity)
        assertEquals(12f, mapped.depthDp)
        assertEquals(2.5f, mapped.luminousBorderWidthDp)
        val solid = premiumMaterialFromAppearance(
            ThemeAppearanceTokens(materialOpacity = 1f, blurRadiusDp = 10f),
            base,
        )
        assertEquals(EngineMaterialKind.SOLID, solid.kind)
    }

    @Test fun effectiveMaterialDefaultAppearanceKeepsProfileGlass() {
        val resolved = resolvePremiumProfile(
            EngineRenderProfileTokens(profile = EngineRenderProfile.BALANCED),
            blurCaps,
        )
        assertEquals(
            resolved.material,
            premiumEffectiveMaterial(resolved, ThemeAppearanceTokens()),
        )
        val customized = premiumEffectiveMaterial(
            resolved,
            ThemeAppearanceTokens(materialOpacity = 0.5f, blurRadiusDp = 0f),
        )
        assertEquals(EngineMaterialKind.TRANSLUCENT, customized.kind)
        assertEquals(0.5f, customized.opacity)
    }

    @Test fun effectiveMaterialReducedIgnoresCustomizedAppearanceBlur() {
        val resolved = resolvePremiumProfile(
            EngineRenderProfileTokens(profile = EngineRenderProfile.REDUCED),
            blurCaps,
        )
        val effective = premiumEffectiveMaterial(
            resolved,
            ThemeAppearanceTokens(materialOpacity = 0.5f, blurRadiusDp = 40f),
        )
        assertEquals(0f, effective.blurRadiusDp)
        assertEquals(EngineMaterialKind.TRANSLUCENT, effective.kind)
    }

    @Test fun materialKindAppearancePresetsAreCoherent() {
        val base = ThemeAppearanceTokens(contrast = 1.4f)
        val solid = appearanceForMaterialKind(base, EngineMaterialKind.SOLID)
        assertEquals(1f, solid.materialOpacity)
        assertEquals(0f, solid.blurRadiusDp)
        assertEquals(1.4f, solid.contrast)
        val frosted = appearanceForMaterialKind(base, EngineMaterialKind.FROSTED)
        assertTrue(frosted.materialOpacity < 1f)
        assertTrue(frosted.blurRadiusDp > 0f)
        // Le mapping retour retrouve le même type.
        assertEquals(
            EngineMaterialKind.FROSTED,
            premiumMaterialFromAppearance(frosted, EngineMaterialTokens()).kind,
        )
    }

    @Test fun materialOutcomeReportsFallbacksHonestly() {
        val glass = EngineMaterialTokens(kind = EngineMaterialKind.GLASS)
        assertEquals(
            PremiumMaterialOutcome.DECORATIVE_BLUR,
            premiumMaterialOutcome(glass, blurCaps),
        )
        assertEquals(
            PremiumMaterialOutcome.TRANSLUCENT_FALLBACK,
            premiumMaterialOutcome(glass, noBlurCaps),
        )
        assertEquals(
            PremiumMaterialOutcome.SOLID,
            premiumMaterialOutcome(glass, opaqueCaps),
        )
        assertEquals(
            PremiumMaterialOutcome.TRANSLUCENT,
            premiumMaterialOutcome(
                EngineMaterialTokens(
                    kind = EngineMaterialKind.TRANSLUCENT,
                    blurRadiusDp = 0f,
                ),
                noBlurCaps,
            ),
        )
        assertEquals(
            PremiumMaterialOutcome.SOLID,
            premiumMaterialOutcome(
                EngineMaterialTokens(kind = EngineMaterialKind.SOLID),
                blurCaps,
            ),
        )
    }

    @Test fun backdropHostContentOnlyWhenSlotPresent() {
        val gradient = EngineBackdropTokens(kind = EngineBackdropKind.GRADIENT)
        assertEquals(
            EngineBackdropKind.HOST_CONTENT,
            premiumBackdropTokens(gradient, hostContentPresent = true).kind,
        )
        assertEquals(
            EngineBackdropKind.GRADIENT,
            premiumBackdropTokens(
                EngineBackdropTokens(kind = EngineBackdropKind.HOST_CONTENT),
                hostContentPresent = false,
            ).kind,
        )
        assertEquals(
            EngineBackdropKind.SOLID,
            premiumBackdropTokens(
                EngineBackdropTokens(kind = EngineBackdropKind.SOLID),
                hostContentPresent = false,
            ).kind,
        )
    }

    @Test fun transitionReduceMotionIsInstant() {
        val tokens = EngineTransitionTokens(
            kind = EngineTransitionKind.FADE_SLIDE,
            durationMs = 220,
        )
        val reduced = resolvedPremiumTransition(tokens, reduceMotion = true)
        assertEquals(0, reduced.durationMs)
        assertEquals(EngineTransitionKind.FADE, reduced.kind)
        assertEquals(0f, reduced.slideFraction)
        assertEquals(tokens, resolvedPremiumTransition(tokens, reduceMotion = false))
        assertEquals(
            EngineTransitionKind.SCALE,
            tokens.withKind(EngineTransitionKind.SCALE).kind,
        )
    }

    @Test fun panelFocusNeighborAndHideGuard() {
        val panels = listOf(
            SettingsPanelId.PERSONALIZATION,
            SettingsPanelId.UPDATE,
            SettingsPanelId.DIAGNOSTICS,
            SettingsPanelId.ADB,
        )
        // Panneau focalisé au milieu : voisin suivant.
        assertEquals(
            SettingsPanelId.ADB,
            settingsPanelFocusNeighbor(
                panels,
                SettingsPanelId.DIAGNOSTICS,
                SettingsPanelId.DIAGNOSTICS,
            ),
        )
        // Dernier panneau focalisé : voisin précédent.
        assertEquals(
            SettingsPanelId.DIAGNOSTICS,
            settingsPanelFocusNeighbor(panels, SettingsPanelId.ADB, SettingsPanelId.ADB),
        )
        // Panneau non focalisé : rien à restaurer, masquage libre.
        assertNull(
            settingsPanelFocusNeighbor(
                panels,
                SettingsPanelId.ADB,
                SettingsPanelId.UPDATE,
            ),
        )
        assertTrue(canHideSettingsPanel(panels, SettingsPanelId.ADB, SettingsPanelId.UPDATE))
        // Section focalisée sans voisin : masquage interdit.
        val single = listOf(SettingsPanelId.DIAGNOSTICS)
        assertNull(
            settingsPanelFocusNeighbor(
                single,
                SettingsPanelId.DIAGNOSTICS,
                SettingsPanelId.DIAGNOSTICS,
            ),
        )
        assertFalse(
            canHideSettingsPanel(
                single,
                SettingsPanelId.DIAGNOSTICS,
                SettingsPanelId.DIAGNOSTICS,
            ),
        )
        // Marge de rangée : jamais sous l'actuelle, halo arrondi haut.
        assertEquals(12, premiumRowContentPaddingDp(12, 6f))
        assertEquals(21, premiumRowContentPaddingDp(12, 20.2f))
    }

    @Test fun premiumTileDescriptionSingleAnnouncement() {
        assertEquals(
            "Profil Équilibré, actif. Appuyer pour conserver ce profil.",
            premiumTileContentDescription("Équilibré", selected = true),
        )
        assertEquals(
            "Profil Réduit. Appuyer pour appliquer ce profil.",
            premiumTileContentDescription("Réduit", selected = false),
        )
    }
}
