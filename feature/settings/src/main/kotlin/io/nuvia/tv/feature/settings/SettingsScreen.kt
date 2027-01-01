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
import androidx.compose.foundation.horizontalScroll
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
import io.nuvia.tv.model.CapabilityStatus
import io.nuvia.tv.model.DeviceCapabilities
import io.nuvia.tv.model.SettingsKind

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
 *
 * NUV-AMA-003 : rubriques Live et constructeur seulement si les
 * capacités réelles les déclarent (absence totale sinon, cas MiBox),
 * interface diagnostics à partage explicite, intégration ADB
 * facultative non coercitive, confirmation d'installation par slot
 * dialogue hôte en attendant EngineDialog (PIS-003, hors référence
 * moteur épinglée PR #6).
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
    capabilities: DeviceCapabilities = DeviceCapabilities(),
    onOpenLiveSettings: () -> Unit = {},
    onOpenManufacturerSettings: (SettingsKind) -> Unit = {},
    manufacturerEntries: List<ManufacturerSettingsUi> = emptyList(),
    onOpenManufacturerSettingsEntry: (String) -> Unit = {},
    diagnosticsState: DiagnosticsUiState = DiagnosticsUiState.Unavailable,
    onPrepareDiagnostics: () -> Unit = {},
    onShareDiagnostics: () -> Unit = {},
    onConfirmDiagnosticsPreview: () -> Unit = {},
    onExportDiagnostics: ((DiagnosticsExportMethod) -> Unit)? = null,
    adbState: AdbIntegrationUiState = AdbIntegrationUiState.NotOffered,
    onRequestAdbConsent: () -> Unit = {},
    onRevokeAdb: () -> Unit = {},
    onReturnAdbToClassic: () -> Unit = {},
    installConfirmationDialog: (@Composable (
        versionLabel: String,
        onConfirm: () -> Unit,
        onDismiss: () -> Unit,
    ) -> Unit)? = null,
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
                entries = adaptiveSettingsEntries(
                    capabilities = capabilities,
                    diagnostics = diagnosticsState,
                    adb = adbState,
                    manufacturerEntries = manufacturerEntries,
                ),
                focusTokens = focusTokens,
                rememberedEntryId = rememberedEntryId,
                onEntrySelected = { entry ->
                    when (entry) {
                        is AdaptiveSettingsEntry.Base -> onEntrySelected(entry.entry)
                        AdaptiveSettingsEntry.Live -> onOpenLiveSettings()
                        is AdaptiveSettingsEntry.Manufacturer ->
                            entry.entryId?.let { entryId ->
                                onOpenManufacturerSettingsEntry(entryId)
                            } ?: run {
                                onOpenManufacturerSettings(entry.kind)
                            }
                        AdaptiveSettingsEntry.Diagnostics -> Unit
                        AdaptiveSettingsEntry.AdbIntegration -> Unit
                    }
                },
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
                        installConfirmationDialog = installConfirmationDialog,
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
                    installConfirmationDialog = installConfirmationDialog,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (diagnosticsState !is DiagnosticsUiState.Unavailable ||
                capabilities.extendedDiagnostics ==
                CapabilityStatus.AVAILABLE
            ) {
                Spacer(Modifier.height(20.dp))
                DiagnosticsSection(
                    tokens = tokens,
                    focusTokens = focusTokens,
                    state = diagnosticsState,
                    onPrepare = onPrepareDiagnostics,
                    onShare = onShareDiagnostics,
                    onConfirmPreview = onConfirmDiagnosticsPreview,
                    onExport = onExportDiagnostics,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (adbState !is AdbIntegrationUiState.NotOffered) {
                Spacer(Modifier.height(20.dp))
                AdbIntegrationSection(
                    tokens = tokens,
                    focusTokens = focusTokens,
                    state = adbState,
                    onRequestConsent = onRequestAdbConsent,
                    onRevoke = onRevokeAdb,
                    onReturnToClassic = onReturnAdbToClassic,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SettingsEntries(
    entries: List<AdaptiveSettingsEntry>,
    focusTokens: EngineFocusTokens,
    rememberedEntryId: String?,
    onEntrySelected: (AdaptiveSettingsEntry) -> Unit,
) {
    val initialIndex = remember(entries, rememberedEntryId) {
        restoreAdaptiveSettingsFocusIndex(entries, rememberedEntryId) ?: 0
    }
    // Désarme la demande de focus initial du moteur dès le premier focus
    // reçu : la colonne défilante peut recomposer les entrées et volerait
    // sinon le focus aux contrôles de personnalisation.
    var initialFocusDone by remember(initialIndex) { mutableStateOf(false) }
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.horizontalScroll(rememberScrollState()),
    ) {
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
    installConfirmationDialog: (@Composable (
        versionLabel: String,
        onConfirm: () -> Unit,
        onDismiss: () -> Unit,
    ) -> Unit)? = null,
) {
    var confirmation by remember(state) {
        mutableStateOf<InstallConfirmationState>(InstallConfirmationState.Closed)
    }
    val openConfirmation = confirmation as? InstallConfirmationState.Open
    if (openConfirmation != null && installConfirmationDialog != null) {
        installConfirmationDialog(
            openConfirmation.versionLabel,
            {
                val (next, shouldInstall) =
                    resolveInstallConfirmation(confirmation, confirmed = true)
                confirmation = next
                if (shouldInstall) onInstallUpdate()
            },
            {
                confirmation =
                    resolveInstallConfirmation(confirmation, confirmed = false).first
            },
        )
    }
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
                    onClick = {
                        val requested = requestInstallConfirmation(
                            state,
                            dialogAvailable = installConfirmationDialog != null,
                        )
                        if (requested is InstallConfirmationState.Open) {
                            confirmation = requested
                        } else {
                            onInstallUpdate()
                        }
                    },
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

/**
 * Préparation et partage des diagnostics (NUV-AMA-003, états Lumo).
 * Aperçu expurgé avant partage, partage seulement sur action
 * explicite, aucun envoi automatique, aucun secret affiché.
 */
@Composable
fun DiagnosticsSection(
    tokens: DesignTokens,
    state: DiagnosticsUiState,
    onPrepare: () -> Unit,
    onShare: () -> Unit,
    onConfirmPreview: () -> Unit = {},
    onExport: ((DiagnosticsExportMethod) -> Unit)? = null,
    modifier: Modifier = Modifier,
    focusTokens: EngineFocusTokens = EngineFocusTokens(),
) {
    EnginePanel(tokens = tokens, modifier = modifier) {
        EngineText(text = "Diagnostics", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(10.dp))
        when (state) {
            DiagnosticsUiState.Unavailable -> EngineUnavailableState(
                title = "Diagnostics indisponibles sur cet appareil.",
            )
            DiagnosticsUiState.Idle -> {
                EngineText(
                    "Préparer un rapport local, expurgé, à relire avant tout partage.",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Spacer(Modifier.height(12.dp))
                EngineButton(
                    label = "Préparer le rapport",
                    onClick = onPrepare,
                    focusTokens = focusTokens,
                )
            }
            DiagnosticsUiState.Preparing ->
                EngineLoadingState(title = "Préparation du rapport…")
            is DiagnosticsUiState.ReadyToShare -> {
                EngineBadge(
                    text = "${state.preview.eventCount} événement(s), " +
                        "${state.preview.errorCount} erreur(s), " +
                        "${state.preview.logcatLineCount} ligne(s) de journal",
                )
                Spacer(Modifier.height(10.dp))
                EngineText(
                    "Aperçu exact anonymisé, rien n'a été envoyé.",
                    style = MaterialTheme.typography.bodyLarge,
                )
                state.preview.includedSections.forEach { section ->
                    Spacer(Modifier.height(4.dp))
                    EngineText("Inclus : $section", style = MaterialTheme.typography.bodyMedium)
                }
                state.preview.excludedByDesign.forEach { excluded ->
                    Spacer(Modifier.height(4.dp))
                    EngineText("Jamais inclus : $excluded", style = MaterialTheme.typography.bodyMedium)
                }
                if (state.preview.logcatTruncated) {
                    Spacer(Modifier.height(4.dp))
                    EngineText("Journal tronqué aux limites annoncées.", style = MaterialTheme.typography.bodyMedium)
                }
                if (state.preview.droppedEventCount > 0) {
                    Spacer(Modifier.height(4.dp))
                    EngineText("${state.preview.droppedEventCount} événement(s) ancien(s) écarté(s).", style = MaterialTheme.typography.bodyMedium)
                }
                state.preview.previewLines.forEach { line ->
                    Spacer(Modifier.height(4.dp))
                    EngineText(line, style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (!state.previewConfirmed) {
                        EngineButton(
                            label = "J'ai relu l'aperçu",
                            onClick = onConfirmPreview,
                            focusTokens = focusTokens,
                        )
                    } else if (onExport != null) {
                        EngineButton(
                            label = "Enregistrer le rapport",
                            onClick = { onExport(DiagnosticsExportMethod.SAF_CREATE_DOCUMENT) },
                            focusTokens = focusTokens,
                        )
                        EngineButton(
                            label = "Partager le rapport",
                            onClick = { onExport(DiagnosticsExportMethod.FILE_PROVIDER_SHARE) },
                            focusTokens = focusTokens,
                        )
                    } else if (state.canShare()) {
                        EngineButton(
                            label = "Partager",
                            onClick = onShare,
                            focusTokens = focusTokens,
                        )
                    }
                    EngineButton(
                        label = "Préparer à nouveau",
                        onClick = onPrepare,
                        focusTokens = focusTokens,
                    )
                }
            }
            DiagnosticsUiState.Sharing ->
                EngineLoadingState(title = "Partage en cours…")
            is DiagnosticsUiState.Error -> EngineErrorState(
                title = "Préparation impossible pour le moment.",
                message = diagnosticsErrorLabel(state.reason),
                onRetry = onPrepare,
            )
        }
    }
}

/**
 * Intégration avancée ADB (NUV-AMA-003), facultative et non
 * coercitive : l'application reste complète sans elle, consentement
 * explicite, révocable, aucun code ni secret affiché, aucun ADB
 * direct depuis l'interface.
 */
@Composable
fun AdbIntegrationSection(
    tokens: DesignTokens,
    state: AdbIntegrationUiState,
    onRequestConsent: () -> Unit,
    onRevoke: () -> Unit,
    onReturnToClassic: () -> Unit = {},
    modifier: Modifier = Modifier,
    focusTokens: EngineFocusTokens = EngineFocusTokens(),
) {
    EnginePanel(tokens = tokens, modifier = modifier) {
        EngineText(
            text = "Intégration avancée",
            style = MaterialTheme.typography.titleLarge,
        )
        Spacer(Modifier.height(10.dp))
        EngineText(
            "Facultative : Nuvia fonctionne entièrement sans elle. " +
                "Elle ne s'active qu'avec votre consentement et reste révocable.",
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(12.dp))
        when (state) {
            AdbIntegrationUiState.NotOffered -> Unit
            AdbIntegrationUiState.OfferedOptional,
            AdbIntegrationUiState.ReturnedToClassic -> EngineButton(
                label = "Demander l'activation",
                onClick = onRequestConsent,
                focusTokens = focusTokens,
            )
            AdbIntegrationUiState.PairingPending -> {
                EngineLoadingState(
                    title = "Confirmez l'appairage affiché par le système…",
                )
                Spacer(Modifier.height(12.dp))
                EngineButton(
                    label = "Annuler et révoquer",
                    onClick = onRevoke,
                    focusTokens = focusTokens,
                )
            }
            is AdbIntegrationUiState.ConsentedVerified -> {
                EngineBadge(text = "Activée et vérifiée sur l'appareil")
                state.consentedPermissions.sorted().forEach { permission ->
                    Spacer(Modifier.height(4.dp))
                    EngineText("Droit consenti : $permission", style = MaterialTheme.typography.bodyMedium)
                }
                if (state.expiresAtMillis != null) {
                    Spacer(Modifier.height(4.dp))
                    EngineText("Consentement borné dans le temps.", style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    EngineButton(
                        label = "Révoquer",
                        onClick = onRevoke,
                        focusTokens = focusTokens,
                    )
                    EngineButton(
                        label = "Retour au mode classique",
                        onClick = onReturnToClassic,
                        focusTokens = focusTokens,
                    )
                }
            }
            AdbIntegrationUiState.Revoked -> {
                EngineText(
                    "Accès révoqué. Le mode classique reste complet.",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Spacer(Modifier.height(12.dp))
                EngineButton(
                    label = "Retour au mode classique",
                    onClick = onReturnToClassic,
                    focusTokens = focusTokens,
                )
            }
            is AdbIntegrationUiState.Unavailable -> EngineUnavailableState(
                title = "Intégration avancée indisponible.",
                message = adbUnavailableLabel(state.reason),
            )
        }
    }
}
