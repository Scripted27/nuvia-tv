package io.nuvia.tv.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import io.nuvia.design.core.ColorPaletteTokens
import io.nuvia.design.core.ColorPalettes
import io.nuvia.design.core.DesignTokens
import io.nuvia.design.core.EngineFocusTokens
import io.nuvia.design.core.MenuPresentationTokens
import io.nuvia.design.core.TabPresentationTokens
import io.nuvia.design.core.ThemeAppearanceTokens
import io.nuvia.design.core.TypographyCustomizationTokens
import io.nuvia.design.ui.EngineBadge
import io.nuvia.design.ui.EngineButton
import io.nuvia.design.ui.EngineCustomizationPanel
import io.nuvia.design.ui.EngineErrorState
import io.nuvia.design.ui.EngineLoadingState
import io.nuvia.design.ui.EnginePanel
import io.nuvia.design.ui.EngineText
import io.nuvia.design.ui.EngineThemePreview
import io.nuvia.design.ui.EngineUnavailableState

/**
 * Écran de paramètres (NUV-AMA-001), adapté aux composants TV du moteur
 * (NUV-PIS-002, référence provisoire nuvia-design PR #6).
 *
 * La personnalisation utilise le panneau réel du moteur, complété par
 * `EngineThemePreview` sur les valeurs d'apparence courantes ; boutons,
 * badge et états viennent aussi du moteur. Les réglages génériques
 * slider/switch/sélection du moteur ne sont pas branchés ici : aucun
 * réglage booléen/choix/curseur propre au client n'existe encore dans
 * cet écran, et en inventer un créerait une capacité fictive. La section
 * mise à jour est l'intégration visuelle de l'état fourni par Lumo,
 * sans logique réseau.
 */
@Composable
fun SettingsScreen(
    tokens: DesignTokens = DesignTokens(),
    focusTokens: EngineFocusTokens = EngineFocusTokens(),
    appearance: ThemeAppearanceTokens,
    onAppearanceChange: (ThemeAppearanceTokens) -> Unit,
    palette: ColorPaletteTokens = ColorPalettes.dark,
    onPaletteChange: (ColorPaletteTokens) -> Unit = {},
    typography: TypographyCustomizationTokens,
    onTypographyChange: (TypographyCustomizationTokens) -> Unit,
    tabs: TabPresentationTokens,
    onTabsChange: (TabPresentationTokens) -> Unit,
    menu: MenuPresentationTokens,
    onMenuChange: (MenuPresentationTokens) -> Unit,
    updateState: UpdateUiState = UpdateUiState.Idle,
    onCheckUpdate: () -> Unit = {},
    onInstallUpdate: () -> Unit = {},
    rememberedEntryId: String? = null,
    onEntrySelected: (SettingsEntry) -> Unit = {},
    onBack: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown &&
                    (event.key == Key.Back || event.key == Key.Escape)
                ) {
                    onBack()
                    true
                } else {
                    false
                }
            },
    ) {
        val margin = if (maxWidth < 960.dp) 32.dp else 48.dp
        val twoColumns = settingsColumnsForWidthDp(maxWidth.value.toInt()) >= 2
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = margin, vertical = 24.dp),
        ) {
            EngineText(text = "Réglages", style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(16.dp))
            SettingsEntries(
                focusTokens = focusTokens,
                rememberedEntryId = rememberedEntryId,
                onEntrySelected = onEntrySelected,
            )
            Spacer(Modifier.height(20.dp))
            if (twoColumns) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(modifier = Modifier.weight(1.4f)) {
                        EngineCustomizationPanel(
                            appearance = appearance,
                            onAppearanceChange = onAppearanceChange,
                            palette = palette,
                            onPaletteChange = onPaletteChange,
                            typography = typography,
                            onTypographyChange = onTypographyChange,
                            tabs = tabs,
                            onTabsChange = onTabsChange,
                            menu = menu,
                            onMenuChange = onMenuChange,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(20.dp))
                        EngineThemePreview(
                            appearance = appearance,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    UpdateSection(
                        tokens = tokens,
                        focusTokens = focusTokens,
                        state = updateState,
                        onCheckUpdate = onCheckUpdate,
                        onInstallUpdate = onInstallUpdate,
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                EngineCustomizationPanel(
                    appearance = appearance,
                    onAppearanceChange = onAppearanceChange,
                    palette = palette,
                    onPaletteChange = onPaletteChange,
                    typography = typography,
                    onTypographyChange = onTypographyChange,
                    tabs = tabs,
                    onTabsChange = onTabsChange,
                    menu = menu,
                    onMenuChange = onMenuChange,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(20.dp))
                EngineThemePreview(
                    appearance = appearance,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(20.dp))
                UpdateSection(
                    tokens = tokens,
                    focusTokens = focusTokens,
                    state = updateState,
                    onCheckUpdate = onCheckUpdate,
                    onInstallUpdate = onInstallUpdate,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SettingsEntries(
    focusTokens: EngineFocusTokens,
    rememberedEntryId: String?,
    onEntrySelected: (SettingsEntry) -> Unit,
) {
    val entries = SettingsEntry.entries
    val initialIndex = remember(rememberedEntryId) {
        restoreSettingsFocusIndex(entries, rememberedEntryId) ?: 0
    }
    // Désarme la demande de focus initial du moteur dès le premier focus
    // reçu : la colonne défilante peut recomposer les entrées et volerait
    // sinon le focus aux contrôles de personnalisation.
    var initialFocusDone by remember(initialIndex) { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        entries.forEachIndexed { index, entry ->
            EngineButton(
                label = entry.label,
                onClick = { onEntrySelected(entry) },
                focusTokens = focusTokens.copy(
                    requestInitialFocus = index == initialIndex && !initialFocusDone,
                ),
                modifier = Modifier.onFocusChanged { focusState ->
                    if (index == initialIndex && focusState.isFocused) {
                        initialFocusDone = true
                    }
                },
            )
        }
    }
}

/** Intégration visuelle de l'écran de mise à jour (état fourni par Lumo). */
@Composable
fun UpdateSection(
    tokens: DesignTokens,
    state: UpdateUiState,
    onCheckUpdate: () -> Unit,
    onInstallUpdate: () -> Unit,
    modifier: Modifier = Modifier,
    focusTokens: EngineFocusTokens = EngineFocusTokens(),
) {
    EnginePanel(tokens = tokens, modifier = modifier) {
        EngineText(text = "Mise à jour", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(10.dp))
        when (state) {
            UpdateUiState.Idle -> {
                EngineText(
                    "Vérifier si une nouvelle version est disponible.",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Spacer(Modifier.height(12.dp))
                EngineButton(
                    label = "Vérifier",
                    onClick = onCheckUpdate,
                    focusTokens = focusTokens,
                )
            }
            UpdateUiState.Checking -> EngineLoadingState(title = "Vérification en cours…")
            UpdateUiState.UpToDate -> EngineText(
                "Nuvia est à jour.",
                style = MaterialTheme.typography.bodyLarge,
            )
            is UpdateUiState.Available -> {
                EngineBadge(text = "Version ${state.versionLabel}")
                Spacer(Modifier.height(10.dp))
                EngineText(
                    "Une nouvelle version est disponible.",
                    style = MaterialTheme.typography.bodyLarge,
                )
                state.notes?.takeIf { it.isNotBlank() }?.let { notes ->
                    Spacer(Modifier.height(8.dp))
                    EngineText(notes, style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(12.dp))
                EngineButton(
                    label = "Télécharger",
                    onClick = onCheckUpdate,
                    focusTokens = focusTokens,
                )
            }
            is UpdateUiState.Downloading -> {
                EngineText("Téléchargement en cours…", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(10.dp))
                val progress = state.progressFraction
                if (progress == null) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            is UpdateUiState.ReadyToInstall -> {
                EngineBadge(text = "Version ${state.versionLabel}")
                Spacer(Modifier.height(10.dp))
                EngineText(
                    "Version ${state.versionLabel} prête à installer.",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Spacer(Modifier.height(12.dp))
                EngineButton(
                    label = "Installer",
                    onClick = onInstallUpdate,
                    focusTokens = focusTokens,
                )
            }
            is UpdateUiState.Error -> EngineErrorState(
                title = "Mise à jour impossible pour le moment.",
                message = state.message,
                onRetry = onCheckUpdate,
            )
            is UpdateUiState.Unavailable -> EngineUnavailableState(
                title = "Mise à jour indisponible.",
                message = state.reason,
            )
        }
    }
}
