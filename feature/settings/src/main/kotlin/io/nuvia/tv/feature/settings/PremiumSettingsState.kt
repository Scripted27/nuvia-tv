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
import io.nuvia.design.core.resolve
import kotlin.math.ceil

/**
 * Logique premium pure (NUV-AMA-004 lot C, moteur NUV-PIS-005 `f1311d8`).
 * Aucune persistance : l'état du profil appartient à l'hôte, callbacks
 * seulement. `EngineTheme` fournit `renderProfile` **non résolu** (un
 * REDUCED brut garde verre et flou) : tout usage passe par
 * [resolvePremiumProfile] avant de lire matériau, focus ou backdrop.
 */
fun resolvePremiumProfile(
    raw: EngineRenderProfileTokens,
    capabilities: RenderCapabilities,
): EngineRenderProfileTokens = raw.resolve(capabilities)

fun renderProfileLabel(profile: EngineRenderProfile): String = when (profile) {
    EngineRenderProfile.REDUCED -> "Réduit"
    EngineRenderProfile.BALANCED -> "Équilibré"
    EngineRenderProfile.ENRICHED -> "Enrichi"
    EngineRenderProfile.CUSTOM -> "Personnalisé"
}

fun renderProfileDescription(profile: EngineRenderProfile): String = when (profile) {
    EngineRenderProfile.REDUCED -> "Sans flou ni profondeur coûteuse, mouvement réduit."
    EngineRenderProfile.BALANCED -> "Matériaux du thème, replis selon l'appareil."
    EngineRenderProfile.ENRICHED -> "Verre dépoli renforcé si l'appareil supporte le flou."
    EngineRenderProfile.CUSTOM -> "Vos réglages matériau et transition, tels quels."
}

/** Choix de profil : valeurs courantes conservées. */
fun EngineRenderProfileTokens.withProfile(
    profile: EngineRenderProfile,
): EngineRenderProfileTokens = copy(profile = profile)

/**
 * Choix manuel du matériau : bascule en CUSTOM, sinon la résolution
 * REDUCED/ENRICHED écraserait le choix et l'écran mentirait.
 */
fun EngineRenderProfileTokens.withMaterialKind(
    kind: EngineMaterialKind,
): EngineRenderProfileTokens =
    copy(profile = EngineRenderProfile.CUSTOM, material = material.copy(kind = kind))

fun EngineRenderProfileTokens.withReduceMotion(
    reduceMotion: Boolean,
): EngineRenderProfileTokens = copy(reduceMotion = reduceMotion)

fun materialKindLabel(kind: EngineMaterialKind): String = when (kind) {
    EngineMaterialKind.SOLID -> "Solide"
    EngineMaterialKind.TRANSLUCENT -> "Translucide"
    EngineMaterialKind.GLASS -> "Verre"
    EngineMaterialKind.FROSTED -> "Dépoli"
}

/**
 * Mapping apparence -> matériau : opacité/flou des contrôles continus
 * existants, profondeur/bordure/dégradé/contraste du profil préservés.
 */
fun premiumMaterialFromAppearance(
    appearance: ThemeAppearanceTokens,
    base: EngineMaterialTokens,
): EngineMaterialTokens {
    val fromAppearance = EngineMaterialTokens.fromAppearance(appearance)
    return base.copy(
        kind = fromAppearance.kind,
        opacity = fromAppearance.opacity,
        blurRadiusDp = fromAppearance.blurRadiusDp,
    )
}

/**
 * Matériau effectif : celui du profil résolu, sauf apparence réellement
 * personnalisée (elle prime, hors REDUCED qui garde son repli sans flou).
 * L'apparence par défaut n'écrase pas le verre du profil.
 */
fun premiumEffectiveMaterial(
    resolvedProfile: EngineRenderProfileTokens,
    appearance: ThemeAppearanceTokens,
): EngineMaterialTokens = when {
    resolvedProfile.profile == EngineRenderProfile.REDUCED -> resolvedProfile.material
    appearance == ThemeAppearanceTokens() -> resolvedProfile.material
    else -> premiumMaterialFromAppearance(appearance, resolvedProfile.material)
}

/** Préréglage d'apparence cohérent avec un choix de matériau manuel. */
fun appearanceForMaterialKind(
    appearance: ThemeAppearanceTokens,
    kind: EngineMaterialKind,
): ThemeAppearanceTokens = when (kind) {
    EngineMaterialKind.SOLID -> appearance.copy(materialOpacity = 1f, blurRadiusDp = 0f)
    EngineMaterialKind.TRANSLUCENT ->
        appearance.copy(materialOpacity = 0.72f, blurRadiusDp = 0f)
    EngineMaterialKind.GLASS -> appearance.copy(materialOpacity = 0.72f, blurRadiusDp = 24f)
    EngineMaterialKind.FROSTED -> appearance.copy(materialOpacity = 0.6f, blurRadiusDp = 32f)
}

/** Nature réelle du rendu matériau après résolution, dite sans fard. */
enum class PremiumMaterialOutcome {
    /** Flou décoratif de la surface (jamais un vrai backdrop blur). */
    DECORATIVE_BLUR,

    /** Flou demandé mais non supporté : teinte translucide. */
    TRANSLUCENT_FALLBACK,

    /** Transparence indisponible ou matériau solide : opaque. */
    SOLID,

    /** Translucide sans flou demandé. */
    TRANSLUCENT,
}

fun premiumMaterialOutcome(
    material: EngineMaterialTokens,
    capabilities: RenderCapabilities,
): PremiumMaterialOutcome {
    val resolved = material.resolve(capabilities)
    return when {
        resolved.kind == EngineMaterialKind.SOLID -> PremiumMaterialOutcome.SOLID
        resolved.blurRadiusDp > 0f -> PremiumMaterialOutcome.DECORATIVE_BLUR
        resolved.usedFallback -> PremiumMaterialOutcome.TRANSLUCENT_FALLBACK
        else -> PremiumMaterialOutcome.TRANSLUCENT
    }
}

fun premiumMaterialOutcomeLabel(outcome: PremiumMaterialOutcome): String = when (outcome) {
    PremiumMaterialOutcome.DECORATIVE_BLUR ->
        "Flou décoratif de la surface (pas un flou d'arrière-plan)"
    PremiumMaterialOutcome.TRANSLUCENT_FALLBACK ->
        "Repli translucide : flou non supporté sur cet appareil"
    PremiumMaterialOutcome.SOLID -> "Surface solide opaque"
    PremiumMaterialOutcome.TRANSLUCENT -> "Surface translucide sans flou"
}

/** Backdrop honnête : HOST_CONTENT seulement si le slot hôte existe. */
fun premiumBackdropTokens(
    base: EngineBackdropTokens,
    hostContentPresent: Boolean,
): EngineBackdropTokens = when {
    hostContentPresent -> base.copy(kind = EngineBackdropKind.HOST_CONTENT)
    base.kind == EngineBackdropKind.HOST_CONTENT ->
        base.copy(kind = EngineBackdropKind.GRADIENT)
    else -> base
}

fun transitionKindLabel(kind: EngineTransitionKind): String = when (kind) {
    EngineTransitionKind.FADE -> "Fondu"
    EngineTransitionKind.SLIDE -> "Glissement"
    EngineTransitionKind.SCALE -> "Échelle"
    EngineTransitionKind.FADE_SLIDE -> "Fondu + glissement"
    EngineTransitionKind.NONE -> "Aucune"
}

fun EngineTransitionTokens.withKind(
    kind: EngineTransitionKind,
): EngineTransitionTokens = copy(kind = kind)

/** Transition effective : mouvement réduit = instantané. */
fun resolvedPremiumTransition(
    tokens: EngineTransitionTokens,
    reduceMotion: Boolean,
): EngineTransitionTokens = tokens.resolve(reduceMotion)

/** Marge de rangée pour halo non rogné ; jamais sous l'actuelle. */
fun premiumRowContentPaddingDp(currentDp: Int, haloWidthDp: Float): Int =
    maxOf(currentDp, ceil(haloWidthDp).toInt())

/** Panneaux pouvant apparaître/disparaître en transition. */
enum class SettingsPanelId { PERSONALIZATION, UPDATE, DIAGNOSTICS, ADB }

/**
 * Voisin de focus quand un panneau disparaît : suivant visible, sinon
 * précédent, sinon aucun. `null` si le masqué n'était pas focalisé.
 */
fun settingsPanelFocusNeighbor(
    visiblePanels: List<SettingsPanelId>,
    hiddenPanel: SettingsPanelId,
    focusedPanel: SettingsPanelId?,
): SettingsPanelId? {
    if (focusedPanel != hiddenPanel) return null
    val remaining = visiblePanels.filter { it != hiddenPanel }
    if (remaining.isEmpty()) return null
    val hiddenIndex = visiblePanels.indexOf(hiddenPanel)
    return remaining.firstOrNull { visiblePanels.indexOf(it) > hiddenIndex }
        ?: remaining.last()
}

/** Garde : jamais masquer la section focalisée sans voisin visible. */
fun canHideSettingsPanel(
    visiblePanels: List<SettingsPanelId>,
    panel: SettingsPanelId,
    focusedPanel: SettingsPanelId?,
): Boolean = focusedPanel != panel ||
    settingsPanelFocusNeighbor(visiblePanels, panel, focusedPanel) != null

/**
 * Description TalkBack unique d'une tuile de profil (NUV-AMA-005
 * lot C) : nom, état actif et action, en une seule annonce.
 */
fun premiumTileContentDescription(label: String, selected: Boolean): String =
    if (selected) {
        "Profil $label, actif. Appuyer pour conserver ce profil."
    } else {
        "Profil $label. Appuyer pour appliquer ce profil."
    }
