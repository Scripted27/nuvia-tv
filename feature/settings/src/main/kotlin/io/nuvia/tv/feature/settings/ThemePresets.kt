package io.nuvia.tv.feature.settings

import io.nuvia.design.core.ColorPaletteTokens
import io.nuvia.design.core.ColorPalettes
import io.nuvia.design.core.EngineMaterialKind
import io.nuvia.design.core.ThemeAppearanceTokens

/**
 * MUSE-DEV-003 — préréglages de thème nommés, côté interface.
 *
 * Confrontation à l'existant (base PR40 f9f56968, moteur épinglé
 * f78037ea) : le moteur fournit les tokens ([ThemeAppearanceTokens],
 * [ColorPalettes], `EngineCustomizationPanel`, `EngineThemePreview`)
 * et la feature réglages expose déjà matériau/transitions/profil,
 * mais aucun préréglage nommé combinant palette + apparence en un
 * geste télécommande. Ce fichier ne crée aucun token moteur : il
 * compose uniquement les signatures publiques existantes.
 *
 * Persistance : aucune ici. L'état reste hôte (callbacks existants
 * `onAppearanceChange`/`onPaletteChange`) ; la persistance graphique
 * durable reste le contrat hôte documenté en NUV-AMA-008, à arbitrer
 * par l'architecte/Lumo, pas inventé dans la feature.
 */
enum class ThemePreset(val label: String, val themeId: String) {
    SOMBRE("Sombre", "sombre"),
    CLAIR("Clair", "clair"),
    CONTRASTE_ELEVE("Contraste élevé", "contraste-eleve"),
    VERRE("Verre", "verre"),
}

/**
 * Résolution du `themeId` opaque persisté côté plateforme
 * (contrat Noisette `LauncherPreferencesRepository`, interface
 * consommatrice seulement) : identifiant inconnu ou absent =
 * `null`, jamais un préréglage forcé.
 */
fun themePresetFromId(themeId: String?): ThemePreset? =
    ThemePreset.entries.firstOrNull { it.themeId == themeId }

/** Application complète d'un préréglage : palette + apparence. */
data class ThemePresetSelection(
    val palette: ColorPaletteTokens,
    val appearance: ThemeAppearanceTokens,
    val materialKind: EngineMaterialKind,
)

/**
 * Valeurs du préréglage, bornées par les `init` des tokens moteur
 * (flou 0..100, opacité 0..1, contraste 0..2, intensité 0..2).
 * [current] n'est pas repris : un préréglage est déterministe, sinon
 * la détection du préréglage actif ([activeThemePreset]) serait
 * impossible après application.
 */
fun themePresetSelection(preset: ThemePreset): ThemePresetSelection =
    when (preset) {
        ThemePreset.SOMBRE -> ThemePresetSelection(
            palette = ColorPalettes.dark,
            appearance = ThemeAppearanceTokens(
                blurRadiusDp = 0f,
                materialOpacity = 1f,
                lightDarkBalance = 0.5f,
                brightness = 0f,
                contrast = 1f,
                colorIntensity = 1f,
            ),
            materialKind = EngineMaterialKind.SOLID,
        )
        ThemePreset.CLAIR -> ThemePresetSelection(
            palette = ColorPalettes.light,
            appearance = ThemeAppearanceTokens(
                blurRadiusDp = 0f,
                materialOpacity = 1f,
                lightDarkBalance = 0.85f,
                brightness = 0.1f,
                contrast = 1f,
                colorIntensity = 1f,
            ),
            materialKind = EngineMaterialKind.SOLID,
        )
        ThemePreset.CONTRASTE_ELEVE -> ThemePresetSelection(
            palette = ColorPalettes.dark,
            appearance = ThemeAppearanceTokens(
                blurRadiusDp = 0f,
                materialOpacity = 1f,
                lightDarkBalance = 0.5f,
                brightness = 0f,
                contrast = 1.6f,
                colorIntensity = 1.2f,
            ),
            materialKind = EngineMaterialKind.SOLID,
        )
        // Opacité 0,80 (qualification contraste) : à 0,72, le
        // texte secondaire sur fond clair composite tombait à
        // 3,61:1 (< AA 4,5:1) ; à 0,80 il remonte à 4,79:1.
        ThemePreset.VERRE -> ThemePresetSelection(
            palette = ColorPalettes.dark,
            appearance = ThemeAppearanceTokens(
                blurRadiusDp = 24f,
                materialOpacity = 0.80f,
                lightDarkBalance = 0.5f,
                brightness = 0f,
                contrast = 1.1f,
                colorIntensity = 1f,
            ),
            materialKind = EngineMaterialKind.GLASS,
        )
    }

/**
 * Préréglage actif déduit de l'état hôte courant, ou `null` si
 * l'utilisateur a personnalisé au-delà des préréglages (état
 * « personnalisé » explicite, jamais forcé vers un préréglage).
 * La comparaison porte sur palette + apparence exactes : toute
 * retouche via `EngineCustomizationPanel` sort du préréglage.
 */
fun activeThemePreset(
    palette: ColorPaletteTokens,
    appearance: ThemeAppearanceTokens,
): ThemePreset? = ThemePreset.entries.firstOrNull { preset ->
    val selection = themePresetSelection(preset)
    selection.palette == palette && selection.appearance == appearance
}
