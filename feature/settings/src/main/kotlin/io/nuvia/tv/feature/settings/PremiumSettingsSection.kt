package io.nuvia.tv.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.nuvia.design.core.ColorPaletteTokens
import io.nuvia.design.core.ColorPalettes
import io.nuvia.design.core.EngineFocusTokens
import io.nuvia.design.core.EngineMaterialKind
import io.nuvia.design.core.EngineMaterialTokens
import io.nuvia.design.core.EngineRenderProfile
import io.nuvia.design.core.EngineRenderProfileTokens
import io.nuvia.design.core.EngineTransitionKind
import io.nuvia.design.core.EngineTransitionTokens
import io.nuvia.design.core.RenderCapabilities
import io.nuvia.design.core.ThemeAppearanceTokens
import io.nuvia.design.ui.EngineAnimatedVisibility
import io.nuvia.design.ui.EngineButton
import io.nuvia.design.ui.EngineFocusFrame
import io.nuvia.design.ui.EngineMaterialSurface
import io.nuvia.design.ui.EngineText

/**
 * Personnalisation premium (lot C) : profil, matériau, transitions via
 * les tokens moteur. État hôte (callbacks), aucune persistance feature.
 * [resolvedProfile] est déjà résolu contre les capacités.
 *
 * Tuiles de profil = surfaces focalisables sans focus moteur propre :
 * [EngineFocusFrame] y porte halo/contour/échelle. Les boutons moteur,
 * qui ont déjà leur focus, ne sont jamais enveloppés (pas de double).
 */
@Composable
fun PremiumPersonalizationSection(
    rawProfile: EngineRenderProfileTokens,
    resolvedProfile: EngineRenderProfileTokens,
    effectiveMaterial: EngineMaterialTokens,
    capabilities: RenderCapabilities,
    appearance: ThemeAppearanceTokens,
    transitionTokens: EngineTransitionTokens,
    onProfileChange: (EngineRenderProfileTokens) -> Unit,
    onAppearanceChange: (ThemeAppearanceTokens) -> Unit = {},
    onTransitionChange: (EngineTransitionTokens) -> Unit = {},
    // MUSE-DEV-003 : préréglages nommés (palette + apparence), état hôte.
    palette: ColorPaletteTokens = ColorPalettes.dark,
    onPaletteChange: (ColorPaletteTokens) -> Unit = {},
    focusTokens: EngineFocusTokens = EngineFocusTokens(),
    firstTileFocusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    var showDetails by remember { mutableStateOf(false) }
    val outcome = premiumMaterialOutcome(effectiveMaterial, capabilities)
    EngineMaterialSurface(
        modifier = modifier,
        material = effectiveMaterial,
        capabilities = capabilities,
        // Pas de description de surface : le titre « Rendu premium »
        // porte déjà l'annonce, sinon TalkBack la répète.
        contentDescription = null,
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
            EngineText("Rendu premium", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(6.dp))
            EngineText(
                premiumMaterialOutcomeLabel(outcome),
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(14.dp))
            // Marge de rangée : halo des tuiles de bord non rogné.
            val rowPadding = premiumRowContentPaddingDp(
                8,
                resolvedProfile.focus.haloWidthDp,
            ).dp
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
                    .padding(horizontal = rowPadding, vertical = rowPadding),
            ) {
                EngineRenderProfile.entries.forEachIndexed { index, profile ->
                    RenderProfileTile(
                        profile = profile,
                        selected = rawProfile.profile == profile,
                        resolvedProfile = resolvedProfile,
                        focusRequester = if (index == 0) firstTileFocusRequester else null,
                        onSelect = { onProfileChange(rawProfile.withProfile(profile)) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            EngineText("Thème", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            // MUSE-DEV-003/010 : même rangée de choix réutilisable que
            // matériau/transitions ; sélection déduite de l'état hôte,
            // aucune sélection forcée si personnalisé (null).
            val activePreset = activeThemePreset(palette, appearance)
            ScrollableChoiceRow {
                ThemePreset.entries.forEach { preset ->
                    EngineButton(
                        label = preset.label,
                        onClick = {
                            val selection = themePresetSelection(preset)
                            onPaletteChange(selection.palette)
                            onAppearanceChange(selection.appearance)
                            onProfileChange(
                                rawProfile.withMaterialKind(selection.materialKind),
                            )
                        },
                        selected = activePreset == preset,
                        focusTokens = focusTokens,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            EngineText("Matériau", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            ScrollableChoiceRow {
                EngineMaterialKind.entries.forEach { kind ->
                    EngineButton(
                        label = materialKindLabel(kind),
                        onClick = {
                            onProfileChange(rawProfile.withMaterialKind(kind))
                            onAppearanceChange(appearanceForMaterialKind(appearance, kind))
                        },
                        selected = effectiveMaterial.kind == kind,
                        focusTokens = focusTokens,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            EngineText("Transitions", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            ScrollableChoiceRow {
                EngineTransitionKind.entries.forEach { kind ->
                    EngineButton(
                        label = transitionKindLabel(kind),
                        onClick = { onTransitionChange(transitionTokens.withKind(kind)) },
                        selected = transitionTokens.kind == kind,
                        focusTokens = focusTokens,
                    )
                }
                EngineButton(
                    label = if (resolvedProfile.reduceMotion) {
                        "Mouvement réduit : activé"
                    } else {
                        "Mouvement réduit : désactivé"
                    },
                    onClick = {
                        onProfileChange(rawProfile.withReduceMotion(!rawProfile.reduceMotion))
                    },
                    selected = resolvedProfile.reduceMotion,
                    // REDUCED force le mouvement réduit : dit, pas muet.
                    enabled = rawProfile.profile != EngineRenderProfile.REDUCED,
                    focusTokens = focusTokens,
                )
            }
            Spacer(Modifier.height(12.dp))
            // Bascule toujours visible/focalisée : le panneau de détails,
            // sans élément focalisable, ne peut pas perdre le focus.
            EngineButton(
                label = if (showDetails) "Masquer les détails" else "Détails du rendu",
                onClick = { showDetails = !showDetails },
                focusTokens = focusTokens,
            )
            EngineAnimatedVisibility(
                visible = showDetails,
                tokens = resolvedPremiumTransition(
                    transitionTokens,
                    resolvedProfile.reduceMotion,
                ),
            ) {
                Column(modifier = Modifier.padding(top = 10.dp)) {
                    EngineText(
                        "Profil : ${renderProfileLabel(resolvedProfile.profile)}" +
                            " — ${renderProfileDescription(resolvedProfile.profile)}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    EngineText(
                        "Matériau : ${materialKindLabel(effectiveMaterial.kind)}," +
                            " opacité ${(effectiveMaterial.opacity * 100).toInt()} %," +
                            " flou demandé ${effectiveMaterial.blurRadiusDp.toInt()} dp",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    EngineText(
                        if (capabilities.supportsBlur) {
                            "Flou supporté par l'appareil (API 31+)."
                        } else {
                            "Flou non supporté : repli translucide ou solide."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun ScrollableChoiceRow(content: @Composable () -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.horizontalScroll(rememberScrollState())
            // Marge de fin : dernier choix entièrement visible au focus.
            .padding(start = 8.dp, end = 24.dp, top = 8.dp, bottom = 8.dp),
    ) { content() }
}

@Composable
private fun RenderProfileTile(
    profile: EngineRenderProfile,
    selected: Boolean,
    resolvedProfile: EngineRenderProfileTokens,
    focusRequester: FocusRequester?,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val centerGuard = remember { RemoteKeyRepeatGuard() }
    EngineFocusFrame(focused = focused, tokens = resolvedProfile.focus, modifier = modifier) {
        Box(
            modifier = Modifier.fillMaxWidth()
                .then(
                    if (focusRequester != null) {
                        Modifier.focusRequester(focusRequester)
                    } else {
                        Modifier
                    },
                )
                .onFocusChanged {
                    focused = it.isFocused
                    // KeyUp perdu (focus parti touche maintenue,
                    // changement de fenêtre) : réarmer, sinon la
                    // tuile reste morte au retour (NUV-AMA-006).
                    if (!it.isFocused) centerGuard.reset()
                }
                .onPreviewKeyEvent { event ->
                    // Appui long OK : une seule sélection. KeyDown
                    // répété filtré, KeyUp consommé pour ne pas
                    // redéclencher le clickable (double action).
                    if (event.key == Key.DirectionCenter ||
                        event.key == Key.Enter
                    ) {
                        when (event.type) {
                            KeyEventType.KeyDown -> {
                                // Répétitions système d'un appui long
                                // filtrées en plus du garde : un seul
                                // déclenchement, même si le focus a
                                // changé touche maintenue.
                                if (event.nativeKeyEvent.repeatCount == 0 &&
                                    centerGuard.onKeyDown("center")
                                ) {
                                    onSelect()
                                }
                                true
                            }
                            KeyEventType.KeyUp -> {
                                centerGuard.onKeyUp("center")
                                true
                            }
                            else -> false
                        }
                    } else {
                        false
                    }
                }
                .clip(RoundedCornerShape(18.dp))
                .background(
                    if (selected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                )
                .clickable(onClick = onSelect)
                // Un seul nœud TalkBack fusionné : libellé, état et
                // action, sans répéter les textes enfants.
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    this.selected = selected
                    contentDescription = premiumTileContentDescription(
                        renderProfileLabel(profile),
                        selected,
                    )
                }
                .padding(14.dp),
        ) {
            Column {
                EngineText(
                    renderProfileLabel(profile),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(4.dp))
                EngineText(
                    renderProfileDescription(profile),
                    style = MaterialTheme.typography.bodySmall,
                )
                if (selected) {
                    Spacer(Modifier.height(6.dp))
                    EngineText("Actif", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
