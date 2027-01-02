package io.nuvia.tv

import android.content.Context
import androidx.datastore.preferences.core.*
import io.nuvia.design.core.*
import io.nuvia.tv.platform.launcherDataStore
import io.nuvia.tv.feature.settings.*
import kotlinx.coroutines.flow.*

internal data class RenderChoices(
    val tier: EngineRenderProfile = EngineRenderProfile.BALANCED,
    val material: EngineMaterialKind? = null,
    val transition: EngineTransitionKind = EngineTransitionTokens().kind,
    val reduced: Boolean = false,
    val recommendationsEnabled: Boolean = false,
    val appearance: ThemeAppearanceTokens = ThemeAppearanceTokens(),
    val palette: ColorPaletteTokens = ColorPalettes.dark,
    val typography: TypographyCustomizationTokens = TypographyCustomizationTokens(),
    val tabs: TabPresentationTokens = TabPresentationTokens(),
    val menu: MenuPresentationTokens = MenuPresentationTokens(),
)

private val tierKey = stringPreferencesKey("render.tier")
private val materialKey = stringPreferencesKey("render.material")
private val transitionKey = stringPreferencesKey("render.transition")
private val reducedKey = booleanPreferencesKey("render.reduced")

private val setupStatusKey = stringPreferencesKey("setup.status")
private val setupStepKey = stringPreferencesKey("setup.step")
private val themeIdKey = stringPreferencesKey("theme_id")

internal data class SetupState(val status: String, val step: String?) {
    val inProgress: Boolean get() = status == "in_progress"
}

/** Values are encoded under the existing single DataStore, never a second file. */
internal object RenderChoiceCodec {
    fun decode(prefs: Preferences): RenderChoices {
        val d = RenderChoices()
        val material = EngineMaterialKind.entries.find { it.name == prefs[materialKey] }
        val oldAppearance = material?.let { appearanceForMaterialKind(d.appearance, it) } ?: d.appearance
        return RenderChoices(
            tier = EngineRenderProfile.entries.find { it.name == prefs[tierKey] } ?: d.tier,
            material = material,
            transition = EngineTransitionKind.entries.find { it.name == prefs[transitionKey] } ?: d.transition,
            reduced = prefs[reducedKey] ?: d.reduced,
            recommendationsEnabled = prefs[booleanPreferencesKey("recommendations.enabled")] ?: false,
            appearance = recover(oldAppearance) { ThemeAppearanceTokens(
                blurRadiusDp = prefs[floatPreferencesKey("render.appearance.blurRadiusDp")] ?: oldAppearance.blurRadiusDp,
                materialOpacity = prefs[floatPreferencesKey("render.appearance.materialOpacity")] ?: oldAppearance.materialOpacity,
                lightDarkBalance = prefs[floatPreferencesKey("render.appearance.lightDarkBalance")] ?: oldAppearance.lightDarkBalance,
                brightness = prefs[floatPreferencesKey("render.appearance.brightness")] ?: oldAppearance.brightness,
                contrast = prefs[floatPreferencesKey("render.appearance.contrast")] ?: oldAppearance.contrast,
                colorIntensity = prefs[floatPreferencesKey("render.appearance.colorIntensity")] ?: oldAppearance.colorIntensity,
            ) },
            palette = recover(d.palette) { ColorPaletteTokens(
                background = prefs[longPreferencesKey("render.palette.background")] ?: d.palette.background,
                surface = prefs[longPreferencesKey("render.palette.surface")] ?: d.palette.surface,
                elevatedSurface = prefs[longPreferencesKey("render.palette.elevatedSurface")] ?: d.palette.elevatedSurface,
                primary = prefs[longPreferencesKey("render.palette.primary")] ?: d.palette.primary,
                onPrimary = prefs[longPreferencesKey("render.palette.onPrimary")] ?: d.palette.onPrimary,
                text = prefs[longPreferencesKey("render.palette.text")] ?: d.palette.text,
                secondaryText = prefs[longPreferencesKey("render.palette.secondaryText")] ?: d.palette.secondaryText,
                outline = prefs[longPreferencesKey("render.palette.outline")] ?: d.palette.outline,
                focus = prefs[longPreferencesKey("render.palette.focus")] ?: d.palette.focus,
            ) },
            typography = recover(d.typography) { TypographyCustomizationTokens(
                fontFamilyId = prefs[stringPreferencesKey("render.typography.fontFamilyId")] ?: d.typography.fontFamilyId,
                textColorArgb = prefs[longPreferencesKey("render.typography.textColorArgb")] ?: d.typography.textColorArgb,
                fontWeight = prefs[intPreferencesKey("render.typography.fontWeight")] ?: d.typography.fontWeight,
                fontSizeSp = prefs[floatPreferencesKey("render.typography.fontSizeSp")] ?: d.typography.fontSizeSp,
                lineHeightMultiplier = prefs[floatPreferencesKey("render.typography.lineHeightMultiplier")] ?: d.typography.lineHeightMultiplier,
                minimumContrastRatio = prefs[floatPreferencesKey("render.typography.minimumContrastRatio")] ?: d.typography.minimumContrastRatio,
            ) },
            tabs = recover(d.tabs) { TabPresentationTokens(
                placement = TabBarPlacement.entries.find { it.name == prefs[stringPreferencesKey("render.tabs.placement")] } ?: d.tabs.placement,
                backgroundArgb = prefs[longPreferencesKey("render.tabs.backgroundArgb")] ?: d.tabs.backgroundArgb,
                backgroundOpacity = prefs[floatPreferencesKey("render.tabs.backgroundOpacity")] ?: d.tabs.backgroundOpacity,
                offsetXDp = prefs[floatPreferencesKey("render.tabs.offsetXDp")] ?: d.tabs.offsetXDp,
                offsetYDp = prefs[floatPreferencesKey("render.tabs.offsetYDp")] ?: d.tabs.offsetYDp,
                widthDp = prefs[floatPreferencesKey("render.tabs.widthDp")] ?: d.tabs.widthDp,
                heightDp = prefs[floatPreferencesKey("render.tabs.heightDp")] ?: d.tabs.heightDp,
                cornerRadiusDp = prefs[floatPreferencesKey("render.tabs.cornerRadiusDp")] ?: d.tabs.cornerRadiusDp,
                borderArgb = prefs[longPreferencesKey("render.tabs.borderArgb")] ?: d.tabs.borderArgb,
                borderWidthDp = prefs[floatPreferencesKey("render.tabs.borderWidthDp")] ?: d.tabs.borderWidthDp,
                itemSpacingDp = prefs[floatPreferencesKey("render.tabs.itemSpacingDp")] ?: d.tabs.itemSpacingDp,
                horizontalPaddingDp = prefs[floatPreferencesKey("render.tabs.horizontalPaddingDp")] ?: d.tabs.horizontalPaddingDp,
                verticalPaddingDp = prefs[floatPreferencesKey("render.tabs.verticalPaddingDp")] ?: d.tabs.verticalPaddingDp,
            ) },
            menu = recover(d.menu) { MenuPresentationTokens(
                placement = MenuPlacement.entries.find { it.name == prefs[stringPreferencesKey("render.menu.placement")] } ?: d.menu.placement,
                backdropMode = MenuBackdropMode.entries.find { it.name == prefs[stringPreferencesKey("render.menu.backdropMode")] } ?: d.menu.backdropMode,
                surfaceArgb = prefs[longPreferencesKey("render.menu.surfaceArgb")] ?: d.menu.surfaceArgb,
                surfaceOpacity = prefs[floatPreferencesKey("render.menu.surfaceOpacity")] ?: d.menu.surfaceOpacity,
                blurRadiusDp = prefs[floatPreferencesKey("render.menu.blurRadiusDp")] ?: d.menu.blurRadiusDp,
                offsetXDp = prefs[floatPreferencesKey("render.menu.offsetXDp")] ?: d.menu.offsetXDp,
                offsetYDp = prefs[floatPreferencesKey("render.menu.offsetYDp")] ?: d.menu.offsetYDp,
                widthDp = prefs[floatPreferencesKey("render.menu.widthDp")] ?: d.menu.widthDp,
                heightDp = prefs[floatPreferencesKey("render.menu.heightDp")] ?: d.menu.heightDp,
                cornerRadiusDp = prefs[floatPreferencesKey("render.menu.cornerRadiusDp")] ?: d.menu.cornerRadiusDp,
                borderArgb = prefs[longPreferencesKey("render.menu.borderArgb")] ?: d.menu.borderArgb,
                borderWidthDp = prefs[floatPreferencesKey("render.menu.borderWidthDp")] ?: d.menu.borderWidthDp,
                textArgb = prefs[longPreferencesKey("render.menu.textArgb")] ?: d.menu.textArgb,
                focusArgb = prefs[longPreferencesKey("render.menu.focusArgb")] ?: d.menu.focusArgb,
            ) },
        )
    }

    private inline fun <T> recover(default: T, decode: () -> T): T =
        try { decode() } catch (_: IllegalArgumentException) { default }

    fun encode(prefs: MutablePreferences, value: RenderChoices) {
        prefs[tierKey] = value.tier.name
        prefs[transitionKey] = value.transition.name
        prefs[reducedKey] = value.reduced
        prefs[booleanPreferencesKey("recommendations.enabled")] = value.recommendationsEnabled
        if (value.material == null) prefs.remove(materialKey) else prefs[materialKey] = value.material.name
        val themeId = activeThemePreset(value.palette, value.appearance)?.themeId
        if (themeId == null) prefs.remove(themeIdKey) else prefs[themeIdKey] = themeId
        prefs[floatPreferencesKey("render.appearance.blurRadiusDp")] = value.appearance.blurRadiusDp
        prefs[floatPreferencesKey("render.appearance.materialOpacity")] = value.appearance.materialOpacity
        prefs[floatPreferencesKey("render.appearance.lightDarkBalance")] = value.appearance.lightDarkBalance
        prefs[floatPreferencesKey("render.appearance.brightness")] = value.appearance.brightness
        prefs[floatPreferencesKey("render.appearance.contrast")] = value.appearance.contrast
        prefs[floatPreferencesKey("render.appearance.colorIntensity")] = value.appearance.colorIntensity
        prefs[longPreferencesKey("render.palette.background")] = value.palette.background
        prefs[longPreferencesKey("render.palette.surface")] = value.palette.surface
        prefs[longPreferencesKey("render.palette.elevatedSurface")] = value.palette.elevatedSurface
        prefs[longPreferencesKey("render.palette.primary")] = value.palette.primary
        prefs[longPreferencesKey("render.palette.onPrimary")] = value.palette.onPrimary
        prefs[longPreferencesKey("render.palette.text")] = value.palette.text
        prefs[longPreferencesKey("render.palette.secondaryText")] = value.palette.secondaryText
        prefs[longPreferencesKey("render.palette.outline")] = value.palette.outline
        prefs[longPreferencesKey("render.palette.focus")] = value.palette.focus
        prefs[stringPreferencesKey("render.typography.fontFamilyId")] = value.typography.fontFamilyId
        prefs[longPreferencesKey("render.typography.textColorArgb")] = value.typography.textColorArgb
        prefs[intPreferencesKey("render.typography.fontWeight")] = value.typography.fontWeight
        prefs[floatPreferencesKey("render.typography.fontSizeSp")] = value.typography.fontSizeSp
        prefs[floatPreferencesKey("render.typography.lineHeightMultiplier")] = value.typography.lineHeightMultiplier
        prefs[floatPreferencesKey("render.typography.minimumContrastRatio")] = value.typography.minimumContrastRatio
        prefs[stringPreferencesKey("render.tabs.placement")] = value.tabs.placement.name
        prefs[longPreferencesKey("render.tabs.backgroundArgb")] = value.tabs.backgroundArgb
        prefs[floatPreferencesKey("render.tabs.backgroundOpacity")] = value.tabs.backgroundOpacity
        prefs[floatPreferencesKey("render.tabs.offsetXDp")] = value.tabs.offsetXDp
        prefs[floatPreferencesKey("render.tabs.offsetYDp")] = value.tabs.offsetYDp
        prefs[floatPreferencesKey("render.tabs.widthDp")] = value.tabs.widthDp
        prefs[floatPreferencesKey("render.tabs.heightDp")] = value.tabs.heightDp
        prefs[floatPreferencesKey("render.tabs.cornerRadiusDp")] = value.tabs.cornerRadiusDp
        prefs[longPreferencesKey("render.tabs.borderArgb")] = value.tabs.borderArgb
        prefs[floatPreferencesKey("render.tabs.borderWidthDp")] = value.tabs.borderWidthDp
        prefs[floatPreferencesKey("render.tabs.itemSpacingDp")] = value.tabs.itemSpacingDp
        prefs[floatPreferencesKey("render.tabs.horizontalPaddingDp")] = value.tabs.horizontalPaddingDp
        prefs[floatPreferencesKey("render.tabs.verticalPaddingDp")] = value.tabs.verticalPaddingDp
        prefs[stringPreferencesKey("render.menu.placement")] = value.menu.placement.name
        prefs[stringPreferencesKey("render.menu.backdropMode")] = value.menu.backdropMode.name
        prefs[longPreferencesKey("render.menu.surfaceArgb")] = value.menu.surfaceArgb
        prefs[floatPreferencesKey("render.menu.surfaceOpacity")] = value.menu.surfaceOpacity
        prefs[floatPreferencesKey("render.menu.blurRadiusDp")] = value.menu.blurRadiusDp
        prefs[floatPreferencesKey("render.menu.offsetXDp")] = value.menu.offsetXDp
        prefs[floatPreferencesKey("render.menu.offsetYDp")] = value.menu.offsetYDp
        prefs[floatPreferencesKey("render.menu.widthDp")] = value.menu.widthDp
        prefs[floatPreferencesKey("render.menu.heightDp")] = value.menu.heightDp
        prefs[floatPreferencesKey("render.menu.cornerRadiusDp")] = value.menu.cornerRadiusDp
        prefs[longPreferencesKey("render.menu.borderArgb")] = value.menu.borderArgb
        prefs[floatPreferencesKey("render.menu.borderWidthDp")] = value.menu.borderWidthDp
        prefs[longPreferencesKey("render.menu.textArgb")] = value.menu.textArgb
        prefs[longPreferencesKey("render.menu.focusArgb")] = value.menu.focusArgb
    }
}

internal class RenderPreferences(context: Context) {
    private val store = context.applicationContext.launcherDataStore
    val choices = store.data.map(RenderChoiceCodec::decode)

    suspend fun save(value: RenderChoices) = store.edit { RenderChoiceCodec.encode(it, value) }

    /** Migration: an installed user with saved choices/favourites is not forced through first-run. */
    suspend fun initializeSetup(): SetupState {
        val saved = store.edit { prefs ->
            if (prefs[setupStatusKey] !in setOf("in_progress", "completed", "skipped", "legacy")) {
                val legacy = prefs.asMap().keys.any { key ->
                    key.name.startsWith("render.") || key.name in setOf("favourites", "favourite_order", "theme_id", "last_launched")
                }
                prefs[setupStatusKey] = if (legacy) "legacy" else "in_progress"
                if (!legacy) prefs[setupStepKey] = OnboardingStep.BIENVENUE.name
            }
        }
        return SetupState(checkNotNull(saved[setupStatusKey]), saved[setupStepKey])
    }

    suspend fun saveSetupStep(step: OnboardingStep) {
        store.edit { if (it[setupStatusKey] == "in_progress") it[setupStepKey] = step.name }
    }

    suspend fun finishSetup(outcome: OnboardingOutcome) {
        store.edit { prefs ->
            if (prefs[setupStatusKey] == "in_progress") {
                prefs[setupStatusKey] = if (outcome == OnboardingOutcome.Completed) "completed" else "skipped"
                prefs[setupStepKey] = when (outcome) {
                    OnboardingOutcome.Completed -> OnboardingStep.TERMINE.name
                    is OnboardingOutcome.Skipped -> outcome.atStep.name
                }
            }
        }
    }
}
