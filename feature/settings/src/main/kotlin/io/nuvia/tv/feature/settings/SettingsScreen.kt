package io.nuvia.tv.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.nuvia.design.core.ColorPaletteTokens
import io.nuvia.design.core.ColorPalettes
import io.nuvia.design.core.DesignTokens
import io.nuvia.design.core.MenuPresentationTokens
import io.nuvia.design.core.TabPresentationTokens
import io.nuvia.design.core.ThemeAppearanceTokens
import io.nuvia.design.core.TypographyCustomizationTokens
import io.nuvia.design.ui.EngineCustomizationPanel
import io.nuvia.design.ui.EnginePanel
import io.nuvia.design.ui.EngineText

/**
 * Écran de paramètres préparé (NUV-AMA-001).
 * La personnalisation utilise le panneau réel du moteur ; la section mise à
 * jour est l'intégration visuelle de l'état fourni par Lumo, sans logique réseau.
 */
@Composable
fun SettingsScreen(
    tokens: DesignTokens = DesignTokens(),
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
                        modifier = Modifier.weight(1.4f),
                    )
                    UpdateSection(
                        tokens = tokens,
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
                UpdateSection(
                    tokens = tokens,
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
    rememberedEntryId: String?,
    onEntrySelected: (SettingsEntry) -> Unit,
) {
    val entries = SettingsEntry.entries
    val initialIndex = remember(rememberedEntryId) {
        restoreSettingsFocusIndex(entries, rememberedEntryId) ?: 0
    }
    val focusRequesters = remember { entries.associateWith { FocusRequester() } }
    LaunchedEffect(initialIndex) {
        runCatching { focusRequesters[entries[initialIndex]]?.requestFocus() }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        entries.forEach { entry ->
            SettingsEntryButton(
                entry = entry,
                focusRequester = focusRequesters.getValue(entry),
                onClick = { onEntrySelected(entry) },
            )
        }
    }
}

@Composable
private fun SettingsEntryButton(
    entry: SettingsEntry,
    focusRequester: FocusRequester,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(
                if (focused) MaterialTheme.colorScheme.secondaryContainer
                else MaterialTheme.colorScheme.surfaceVariant,
            )
            .border(
                if (focused) 3.dp else 1.dp,
                if (focused) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline,
                shape,
            )
            .focusRequester(focusRequester)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick)
            .semantics { contentDescription = entry.label }
            .padding(horizontal = 20.dp, vertical = 10.dp),
    ) {
        EngineText(text = entry.label, style = MaterialTheme.typography.labelLarge)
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
) {
    EnginePanel(tokens = tokens, modifier = modifier) {
        EngineText(text = "Mise à jour", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(10.dp))
        when (state) {
            UpdateUiState.Idle -> {
                EngineText("Vérifier si une nouvelle version est disponible.", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(12.dp))
                UpdateButton("Vérifier", onCheckUpdate)
            }
            UpdateUiState.Checking -> EngineText("Vérification en cours…", style = MaterialTheme.typography.bodyLarge)
            UpdateUiState.UpToDate -> EngineText("Nuvia est à jour.", style = MaterialTheme.typography.bodyLarge)
            is UpdateUiState.Available -> {
                EngineText("Version ${state.versionLabel} disponible.", style = MaterialTheme.typography.bodyLarge)
                state.notes?.takeIf { it.isNotBlank() }?.let { notes ->
                    Spacer(Modifier.height(8.dp))
                    EngineText(notes, style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(12.dp))
                UpdateButton("Télécharger", onCheckUpdate)
            }
            is UpdateUiState.Downloading -> {
                EngineText("Téléchargement en cours…", style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(10.dp))
                val progress = state.progressFraction
                if (progress == null) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                }
            }
            is UpdateUiState.ReadyToInstall -> {
                EngineText(
                    "Version ${state.versionLabel} prête à installer.",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Spacer(Modifier.height(12.dp))
                UpdateButton("Installer", onInstallUpdate)
            }
            is UpdateUiState.Error -> {
                EngineText(state.message, style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(12.dp))
                UpdateButton("Réessayer", onCheckUpdate)
            }
            is UpdateUiState.Unavailable -> EngineText(state.reason, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun UpdateButton(label: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier = Modifier
            .width(220.dp)
            .clip(shape)
            .background(
                if (focused) MaterialTheme.colorScheme.secondaryContainer
                else MaterialTheme.colorScheme.surfaceVariant,
            )
            .border(
                if (focused) 3.dp else 1.dp,
                if (focused) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline,
                shape,
            )
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick)
            .semantics { contentDescription = label }
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        EngineText(text = label, style = MaterialTheme.typography.labelLarge)
    }
}
