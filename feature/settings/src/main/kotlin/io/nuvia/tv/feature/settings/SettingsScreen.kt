package io.nuvia.tv.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import io.nuvia.design.core.ColorPaletteTokens
import io.nuvia.design.core.ColorPalettes
import io.nuvia.design.core.DesignTokens
import io.nuvia.design.core.EngineFocusTokens
import io.nuvia.design.core.EngineMaterialTokens
import io.nuvia.design.core.EngineRenderProfileTokens
import io.nuvia.design.core.EngineTransitionTokens
import io.nuvia.design.core.MenuPresentationTokens
import io.nuvia.design.core.RenderCapabilities
import io.nuvia.design.core.TabPresentationTokens
import io.nuvia.design.core.ThemeAppearanceTokens
import io.nuvia.design.core.TypographyCustomizationTokens
import io.nuvia.design.ui.EngineAnimatedVisibility
import io.nuvia.design.ui.EngineBadge
import io.nuvia.design.ui.EngineButton
import io.nuvia.design.ui.EngineCustomizationPanel
import io.nuvia.design.ui.EngineErrorState
import io.nuvia.design.ui.EngineLoadingState
import io.nuvia.design.ui.EngineMaterialSurface
import io.nuvia.design.ui.EnginePanel
import io.nuvia.design.ui.EnginePremium
import io.nuvia.design.ui.EngineText
import io.nuvia.design.ui.EngineThemePreview
import io.nuvia.design.ui.EngineUnavailableState
import io.nuvia.design.ui.rememberEngineRenderCapabilities
import io.nuvia.tv.model.CapabilityStatus
import io.nuvia.tv.model.DeviceCapabilities
import io.nuvia.tv.model.SettingsKind
import kotlinx.coroutines.launch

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
 * mise à jour est l'intégration visuelle de l'état fourni par Diagnostics,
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
    /**
     * Actions mise à jour réelles fournies par l'hôte ; `null` =
     * aucun bouton composé, indisponibilité explicite affichée
     * (NUV-AMA-008 : jamais de bouton sans action).
     */
    onCheckUpdate: (() -> Unit)? = null,
    onInstallUpdate: (() -> Unit)? = null,
    rememberedEntryId: String? = null,
    /**
     * Remontée de l'entrée focalisée/sélectionnée pour que l'hôte
     * mémorise [rememberedEntryId] entre visites (NUV-AMA-008,
     * constat M5 AMA-007). Sans câblage hôte, l'écran conserve
     * lui-même la dernière entrée (rememberSaveable).
     */
    onEntryFocused: (String) -> Unit = {},
    onEntrySelected: (SettingsEntry) -> Unit = {},
    capabilities: DeviceCapabilities = DeviceCapabilities(),
    onOpenLiveSettings: () -> Unit = {},
    onOpenManufacturerSettings: (SettingsKind) -> Unit = {},
    manufacturerEntries: List<ManufacturerSettingsUi> = emptyList(),
    onOpenManufacturerSettingsEntry: (String) -> Unit = {},
    diagnosticsState: DiagnosticsUiState = DiagnosticsUiState.Unavailable,
    onPrepareDiagnostics: (() -> Unit)? = null,
    onConfirmDiagnosticsPreview: (() -> Unit)? = null,
    /**
     * Révocation : point unique hôte `revokeAndClear(signal)`
     * (Android PR21) — `onRevokeAdb` et
     * `onDiagnosticsConsentScopeChange` signalent avant effacement,
     * l'interface n'efface rien elle-même.
     * Périmètres de consentement projetés par l'hôte (politique
     * métier Diagnostics non intégrée au socle) et requête d'export liée
     * à l'aperçu validé (NUV-AMA-006, arbitrage LUM-007).
     * Vides/null = consentement absent ou exporteur lié absent :
     * export refusé, aucun repli permissif, aucun périmètre
     * inventé par l'interface.
     */
    diagnosticsConsentScopes: List<DiagnosticsConsentScopeUi> = emptyList(),
    onDiagnosticsConsentScopeChange: ((String, Boolean) -> Unit)? = null,
    onExportDiagnosticsRequest: ((DiagnosticsExportRequest) -> Unit)? = null,
    canShareDiagnosticFile: Boolean = true,
    adbState: AdbIntegrationUiState = AdbIntegrationUiState.NotOffered,
    onRequestAdbConsent: () -> Unit = {},
    onRevokeAdb: () -> Unit = {},
    onReturnAdbToClassic: () -> Unit = {},
    installConfirmationDialog: (@Composable (
        versionLabel: String,
        onConfirm: () -> Unit,
        onDismiss: () -> Unit,
    ) -> Unit)? = null,
    /**
     * Actions réelles des entrées Diagnostics / Intégration avancée
     * (NUV-AMA-004). `null` = l'écran défile jusqu'à la section
     * correspondante ; jamais une entrée morte.
     */
    onOpenDiagnostics: (() -> Unit)? = null,
    onOpenAdb: (() -> Unit)? = null,
    /** Échec fermé du dernier lancement constructeur, projeté par l'hôte. */
    manufacturerLaunchFailure: ManufacturerLaunchFailure? = null,
    /** Instant d'évaluation de l'expiration ADB ; null = maintenant. */
    nowMillis: Long? = null,
    /** Arbitrage hôte : un seul demandeur de focus initial. */
    requestInitialFocus: Boolean = true,
    /**
     * Profil de rendu premium (NUV-AMA-004 lot C), état hôte sans
     * persistance feature. `null` = profil fourni par `EngineTheme`,
     * toujours résolu contre les capacités avant usage.
     */
    renderProfile: EngineRenderProfileTokens? = null,
    onRenderProfileChange: (EngineRenderProfileTokens) -> Unit = {},
    transitionTokens: EngineTransitionTokens = EngineTransitionTokens(),
    onTransitionTokensChange: (EngineTransitionTokens) -> Unit = {},
    /** Capacités de rendu déclarées par l'hôte ; null = mesurées (API). */
    renderCapabilities: RenderCapabilities? = null,
    onBack: () -> Unit = {},
    modifier: Modifier = Modifier,
    recommendationsEnabled: Boolean? = null,
    onRecommendationsEnabledChange: (Boolean) -> Unit = {},
    localTimingLabel: String? = null,
) {
    val backGuard = remember { BackKeyGuard() }
    // Profil brut (hôte ou thème) résolu avant tout usage : un
    // REDUCED non résolu garderait verre et flou.
    val measuredCaps = rememberEngineRenderCapabilities()
    val renderCaps = renderCapabilities ?: measuredCaps
    val rawProfile = renderProfile ?: EnginePremium.renderProfile()
    val resolvedProfile = resolvePremiumProfile(rawProfile, renderCaps)
    val effectiveMaterial = premiumEffectiveMaterial(resolvedProfile, appearance)
    val resolvedTransition = resolvedPremiumTransition(
        transitionTokens,
        resolvedProfile.reduceMotion,
    )
    // Panneau focalisé + demandeurs voisins : quand un panneau
    // disparaît en transition, le focus part chez le voisin visible,
    // jamais dans le vide.
    var focusedPanel by remember { mutableStateOf<SettingsPanelId?>(null) }
    val personalizationFocusRequester = remember { FocusRequester() }
    val updateFocusRequester = remember { FocusRequester() }
    val entriesFocusRequester = remember { FocusRequester() }
    // Restauration d'entrée (M5) : valeur hôte prioritaire, sinon
    // dernière entrée focalisée conservée par l'écran lui-même.
    var internalRememberedEntryId by rememberSaveable {
        mutableStateOf<String?>(null)
    }
    val effectiveRememberedEntryId =
        rememberedEntryId ?: internalRememberedEntryId
    // Navigation interne Apparence / Mise à jour (M1) : défilement
    // jusqu'à la section puis focus sur son premier contrôle.
    val appearanceBringIntoView = remember { BringIntoViewRequester() }
    val updateBringIntoView = remember { BringIntoViewRequester() }
    val settingsScope = rememberCoroutineScope()
    val diagnosticsVisible = diagnosticsState !is DiagnosticsUiState.Unavailable ||
        capabilities.extendedDiagnostics == CapabilityStatus.AVAILABLE
    val adbVisible = adbState !is AdbIntegrationUiState.NotOffered
    val visiblePanels = buildList {
        add(SettingsPanelId.PERSONALIZATION)
        add(SettingsPanelId.UPDATE)
        if (diagnosticsVisible) add(SettingsPanelId.DIAGNOSTICS)
        if (adbVisible) add(SettingsPanelId.ADB)
    }
    var previousVisiblePanels by remember { mutableStateOf(visiblePanels) }
    LaunchedEffect(visiblePanels, focusedPanel) {
        val hidden = previousVisiblePanels.filter { it !in visiblePanels }
        hidden.forEach { panel ->
            val neighbor = settingsPanelFocusNeighbor(
                previousVisiblePanels,
                panel,
                focusedPanel,
            )
            if (neighbor != null) {
                val requester = when (neighbor) {
                    SettingsPanelId.PERSONALIZATION ->
                        personalizationFocusRequester
                    SettingsPanelId.UPDATE -> updateFocusRequester
                    // Diagnostics/ADB n'ont pas toujours de bouton :
                    // repli sur la rangée d'entrées, toujours présente.
                    else -> entriesFocusRequester
                }
                if (!runCatching { requester.requestFocus() }
                        .getOrDefault(false)
                ) {
                    runCatching { entriesFocusRequester.requestFocus() }
                }
                focusedPanel = neighbor
            }
        }
        previousVisiblePanels = visiblePanels
    }
    val scrollState = rememberScrollState()
    var diagnosticsSectionY by remember { mutableStateOf<Int?>(null) }
    var adbSectionY by remember { mutableStateOf<Int?>(null) }
    var diagnosticsScrollRequest by remember { mutableIntStateOf(0) }
    var adbScrollRequest by remember { mutableIntStateOf(0) }
    LaunchedEffect(diagnosticsScrollRequest) {
        if (diagnosticsScrollRequest > 0) {
            diagnosticsSectionY?.let { scrollState.animateScrollTo(it) }
        }
    }
    LaunchedEffect(adbScrollRequest) {
        if (adbScrollRequest > 0) {
            adbSectionY?.let { scrollState.animateScrollTo(it) }
        }
    }
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            // Réarmement après perte du focus : un KeyUp perdu
            // (lancement d'app, changement de fenêtre) ne doit
            // pas laisser Retour mort (qualification MUSE-DEV-001).
            .onFocusChanged { if (!it.hasFocus) backGuard.reset() }
            .onPreviewKeyEvent { event ->
                if (event.key == Key.Back || event.key == Key.Escape) {
                    when (event.type) {
                        KeyEventType.KeyDown -> {
                            if (backGuard.onKeyDown(event.key.toString())) {
                                onBack()
                            }
                            true
                        }
                        KeyEventType.KeyUp -> {
                            backGuard.onKeyUp(event.key.toString())
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            },
    ) {
        val margin = when {
            maxWidth < 960.dp -> 32.dp
            maxWidth < 1600.dp -> 48.dp
            else -> 64.dp
        }
        val twoColumns = settingsColumnsForWidthDp(maxWidth.value.toInt()) >= 2
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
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
                requestInitialFocus = requestInitialFocus,
                rememberedEntryId = effectiveRememberedEntryId,
                firstEntryFocusRequester = entriesFocusRequester,
                onEntryFocused = { entryId ->
                    internalRememberedEntryId = entryId
                    onEntryFocused(entryId)
                },
                onEntrySelected = { entry ->
                    internalRememberedEntryId = entry.id
                    onEntryFocused(entry.id)
                    when (entry) {
                        is AdaptiveSettingsEntry.Base -> when (
                            settingsEntryTarget(entry.entry)
                        ) {
                            SettingsEntryTarget.APPEARANCE ->
                                settingsScope.launch {
                                    appearanceBringIntoView.bringIntoView()
                                    runCatching {
                                        personalizationFocusRequester
                                            .requestFocus()
                                    }
                                }
                            SettingsEntryTarget.UPDATE ->
                                settingsScope.launch {
                                    updateBringIntoView.bringIntoView()
                                    runCatching {
                                        updateFocusRequester.requestFocus()
                                    }
                                }
                            SettingsEntryTarget.HOST ->
                                onEntrySelected(entry.entry)
                        }
                        AdaptiveSettingsEntry.Live -> onOpenLiveSettings()
                        is AdaptiveSettingsEntry.Manufacturer ->
                            entry.entryId?.let { entryId ->
                                onOpenManufacturerSettingsEntry(entryId)
                            } ?: run {
                                onOpenManufacturerSettings(entry.kind)
                            }
                        AdaptiveSettingsEntry.Diagnostics -> {
                            val open = onOpenDiagnostics
                            if (open != null) open()
                            else diagnosticsScrollRequest++
                        }
                        AdaptiveSettingsEntry.AdbIntegration -> {
                            val open = onOpenAdb
                            if (open != null) open() else adbScrollRequest++
                        }
                    }
                },
            )
            if (manufacturerLaunchFailure != null) {
                Spacer(Modifier.height(10.dp))
                EngineUnavailableState(
                    title = "Réglage constructeur indisponible.",
                    message = manufacturerLaunchFailureLabel(
                        manufacturerLaunchFailure,
                    ),
                )
            }
            Spacer(Modifier.height(20.dp))
            PremiumPersonalizationSection(
                rawProfile = rawProfile,
                resolvedProfile = resolvedProfile,
                effectiveMaterial = effectiveMaterial,
                capabilities = renderCaps,
                appearance = appearance,
                transitionTokens = transitionTokens,
                onProfileChange = onRenderProfileChange,
                onAppearanceChange = onAppearanceChange,
                onTransitionChange = onTransitionTokensChange,
                palette = palette,
                onPaletteChange = onPaletteChange,
                focusTokens = focusTokens,
                firstTileFocusRequester = personalizationFocusRequester,
                modifier = Modifier
                    .fillMaxWidth()
                    .bringIntoViewRequester(appearanceBringIntoView)
                    .onFocusChanged { focusState ->
                        if (focusState.hasFocus) {
                            focusedPanel = SettingsPanelId.PERSONALIZATION
                        }
                    },
            )
            recommendationsEnabled?.let { enabled ->
                Spacer(Modifier.height(12.dp))
                EngineText("Suggestions locales : dernière application ouverte uniquement, sans envoi externe.")
                EngineButton(label = if (enabled) "Désactiver les suggestions" else "Activer les suggestions",
                    onClick = { onRecommendationsEnabledChange(!enabled) }, focusTokens = focusTokens)
            }
            localTimingLabel?.let { timing ->
                Spacer(Modifier.height(12.dp))
                EngineText("Mesures de cette session (pas un benchmark) : $timing")
            }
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
                        material = effectiveMaterial,
                        renderCapabilities = renderCaps,
                        primaryFocusRequester = updateFocusRequester,
                        modifier = Modifier
                            .weight(1f)
                            .bringIntoViewRequester(updateBringIntoView)
                            .onFocusChanged { focusState ->
                                if (focusState.hasFocus) {
                                    focusedPanel = SettingsPanelId.UPDATE
                                }
                            },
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
                    material = effectiveMaterial,
                    renderCapabilities = renderCaps,
                    primaryFocusRequester = updateFocusRequester,
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewRequester(updateBringIntoView)
                        .onFocusChanged { focusState ->
                            if (focusState.hasFocus) {
                                focusedPanel = SettingsPanelId.UPDATE
                            }
                        },
                )
            }
            // Transition de panneau : jamais masquer la section
            // focalisée sans voisin (garde canHideSettingsPanel) ;
            // la restauration chez le voisin est armée plus haut.
            EngineAnimatedVisibility(
                visible = diagnosticsVisible || !canHideSettingsPanel(
                    visiblePanels,
                    SettingsPanelId.DIAGNOSTICS,
                    focusedPanel,
                ),
                tokens = resolvedTransition,
            ) {
                Column {
                    Spacer(Modifier.height(20.dp))
                    DiagnosticsSection(
                    tokens = tokens,
                    focusTokens = focusTokens,
                    state = diagnosticsState,
                    onPrepare = onPrepareDiagnostics,
                    onConfirmPreview = onConfirmDiagnosticsPreview,
                    consentScopes = diagnosticsConsentScopes,
                    onConsentScopeChange = onDiagnosticsConsentScopeChange,
                    onExportRequest = onExportDiagnosticsRequest,
                    canShareDiagnosticFile = canShareDiagnosticFile,
                        material = effectiveMaterial,
                        renderCapabilities = renderCaps,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { focusState ->
                                if (focusState.hasFocus) {
                                    focusedPanel = SettingsPanelId.DIAGNOSTICS
                                }
                            }
                            .onGloballyPositioned { coordinates ->
                                diagnosticsSectionY =
                                    coordinates.positionInParent().y.toInt()
                            },
                    )
                }
            }
            EngineAnimatedVisibility(
                visible = adbVisible || !canHideSettingsPanel(
                    visiblePanels,
                    SettingsPanelId.ADB,
                    focusedPanel,
                ),
                tokens = resolvedTransition,
            ) {
                Column {
                    Spacer(Modifier.height(20.dp))
                    AdbIntegrationSection(
                    tokens = tokens,
                    focusTokens = focusTokens,
                    state = adbState,
                    onRequestConsent = onRequestAdbConsent,
                    onRevoke = onRevokeAdb,
                    onReturnToClassic = onReturnAdbToClassic,
                    nowMillis = nowMillis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { focusState ->
                                if (focusState.hasFocus) {
                                    focusedPanel = SettingsPanelId.ADB
                                }
                            }
                            .onGloballyPositioned { coordinates ->
                                adbSectionY =
                                    coordinates.positionInParent().y.toInt()
                            },
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SettingsEntries(
    entries: List<AdaptiveSettingsEntry>,
    focusTokens: EngineFocusTokens,
    requestInitialFocus: Boolean,
    rememberedEntryId: String?,
    onEntrySelected: (AdaptiveSettingsEntry) -> Unit,
    firstEntryFocusRequester: FocusRequester? = null,
    onEntryFocused: (String) -> Unit = {},
) {
    // Patron Live (NUV-AMA-004) : index initial calculé une seule
    // fois, désarmement au premier focus reçu sur n'importe quelle
    // entrée ; l'apparition d'une rubrique (Live, diagnostics) ne
    // réarme pas le focus pendant la navigation.
    var initialIndex by remember { mutableStateOf<Int?>(null) }
    var initialFocusDone by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        initialIndex =
            restoreAdaptiveSettingsFocusIndex(entries, rememberedEntryId) ?: 0
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .horizontalScroll(rememberScrollState())
            // Marge interne : contour de focus non rogné par la rangée,
            // marge de fin élargie pour le dernier onglet.
            .padding(start = 8.dp, end = 24.dp, top = 8.dp, bottom = 8.dp),
    ) {
        entries.forEachIndexed { index, entry ->
            // Dernier onglet partiellement visible : le focus le
            // ramène entièrement dans le champ (bringIntoView),
            // au lieu de rester coupé au bord.
            val bringIntoView = remember(entry.id) { BringIntoViewRequester() }
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            EngineButton(
                label = entry.label,
                onClick = { onEntrySelected(entry) },
                focusTokens = focusTokens.copy(
                    requestInitialFocus = requestInitialFocus &&
                        index == initialIndex && !initialFocusDone,
                ),
                modifier = Modifier
                    .bringIntoViewRequester(bringIntoView)
                    .then(
                        if (index == 0 && firstEntryFocusRequester != null) {
                            Modifier.focusRequester(firstEntryFocusRequester)
                        } else {
                            Modifier
                        },
                    )
                    .onFocusChanged { focusState ->
                        if (focusState.isFocused) {
                            initialFocusDone = true
                            onEntryFocused(entry.id)
                            scope.launch { bringIntoView.bringIntoView() }
                        }
                    },
            )
        }
    }
}

/** Intégration visuelle de l'écran de mise à jour (état fourni par Diagnostics). */
@Composable
fun UpdateSection(
    tokens: DesignTokens,
    state: UpdateUiState,
    onCheckUpdate: (() -> Unit)? = null,
    onInstallUpdate: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    focusTokens: EngineFocusTokens = EngineFocusTokens(),
    installConfirmationDialog: (@Composable (
        versionLabel: String,
        onConfirm: () -> Unit,
        onDismiss: () -> Unit,
    ) -> Unit)? = null,
    /** Matériau premium résolu ; null = profil du thème résolu ici. */
    material: EngineMaterialTokens? = null,
    renderCapabilities: RenderCapabilities? = null,
    /** Cible de restauration focus voisin (bouton principal). */
    primaryFocusRequester: FocusRequester? = null,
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
                if (shouldInstall) onInstallUpdate?.invoke()
            },
            {
                confirmation =
                    resolveInstallConfirmation(confirmation, confirmed = false).first
            },
        )
    }
    val measuredCaps = rememberEngineRenderCapabilities()
    val caps = renderCapabilities ?: measuredCaps
    val surfaceMaterial = material
        ?: resolvePremiumProfile(EnginePremium.renderProfile(), caps).material
    // Surface matériau premium : verre/translucide/solide selon les
    // capacités réelles, contraste adaptatif du contenu. Hauteur non
    // bornée, contrairement au panneau menu moteur.
    EngineMaterialSurface(
        modifier = modifier,
        material = surfaceMaterial,
        capabilities = caps,
        contentDescription = null,
    ) {
      Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
        EngineText(text = "Mise à jour", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(10.dp))
        when (state) {
            UpdateUiState.Idle -> {
                EngineText(
                    "Vérifier si une nouvelle version est disponible.",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Spacer(Modifier.height(12.dp))
                if (onCheckUpdate == null) {
                    EngineText(
                        "Vérification indisponible sur cette version.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                } else EngineButton(
                    label = "Vérifier",
                    modifier = if (primaryFocusRequester != null) {
                        Modifier.focusRequester(primaryFocusRequester)
                    } else {
                        Modifier
                    },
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
                if (onCheckUpdate == null) {
                    EngineText(
                        "Téléchargement indisponible sur cette version.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                } else EngineButton(
                    label = "Télécharger",
                    modifier = if (primaryFocusRequester != null) {
                        Modifier.focusRequester(primaryFocusRequester)
                    } else {
                        Modifier
                    },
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
                if (onInstallUpdate == null) {
                    EngineText(
                        "Installation indisponible sur cette version.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                } else EngineButton(
                    label = "Installer",
                    modifier = if (primaryFocusRequester != null) {
                        Modifier.focusRequester(primaryFocusRequester)
                    } else {
                        Modifier
                    },
                    onClick = {
                        val requested = requestInstallConfirmation(
                            state,
                            dialogAvailable = installConfirmationDialog != null,
                        )
                        if (requested is InstallConfirmationState.Open) {
                            confirmation = requested
                        } else {
                            onInstallUpdate?.invoke()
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
}

/**
 * Préparation et partage des diagnostics (NUV-AMA-003, états Diagnostics).
 * Aperçu expurgé avant partage, partage seulement sur action
 * explicite, aucun envoi automatique, aucun secret affiché.
 */
@Composable
fun DiagnosticsSection(
    tokens: DesignTokens,
    state: DiagnosticsUiState,
    onPrepare: (() -> Unit)? = null,
    onConfirmPreview: (() -> Unit)? = null,
    consentScopes: List<DiagnosticsConsentScopeUi> = emptyList(),
    onConsentScopeChange: ((String, Boolean) -> Unit)? = null,
    onExportRequest: ((DiagnosticsExportRequest) -> Unit)? = null,
    canShareDiagnosticFile: Boolean = true,
    modifier: Modifier = Modifier,
    focusTokens: EngineFocusTokens = EngineFocusTokens(),
    /** Matériau premium résolu ; null = profil du thème résolu ici. */
    material: EngineMaterialTokens? = null,
    renderCapabilities: RenderCapabilities? = null,
) {
    val measuredCaps = rememberEngineRenderCapabilities()
    val caps = renderCapabilities ?: measuredCaps
    val surfaceMaterial = material
        ?: resolvePremiumProfile(EnginePremium.renderProfile(), caps).material
    // Focus déjà présent dans la section : condition du maintien du
    // focus sur le bouton principal (m1 AMA-007, jamais de vol).
    var sectionHasFocus by remember { mutableStateOf(false) }
    EngineMaterialSurface(
        modifier = modifier.onFocusChanged { focusState ->
            sectionHasFocus = focusState.hasFocus
        },
        material = surfaceMaterial,
        capabilities = caps,
        contentDescription = null,
    ) {
      Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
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
                if (onPrepare == null) {
                    EngineText(
                        "Préparation indisponible sur cette version.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                } else {
                    EngineButton(
                        label = "Préparer le rapport",
                        onClick = onPrepare,
                        focusTokens = focusTokens,
                    )
                }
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
                // Recreate the page cursor whenever the immutable preview changes.
                val lines = state.preview.previewLines
                var page by remember(state.preview) { mutableIntStateOf(0) }
                val lastPage = (lines.size - 1).coerceAtLeast(0) / DIAGNOSTICS_PREVIEW_MAX_LINES
                val start = page * DIAGNOSTICS_PREVIEW_MAX_LINES
                val end = start + minOf(lines.size - start, DIAGNOSTICS_PREVIEW_MAX_LINES)
                val reviewComplete = lines.isNotEmpty() && page == lastPage
                if (lastPage > 0) {
                    EngineText("Page ${page + 1} sur ${lastPage + 1}")
                    // Pagination controls stay before the preview lines:
                    // with a full page of lines they would otherwise sit
                    // below the fold on TV and be unreachable by D-pad
                    // focus order and by instrumented clicks alike.
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        EngineButton(
                            label = "Page précédente",
                            enabled = page > 0,
                            onClick = { if (page > 0) page-- },
                            focusTokens = focusTokens,
                        )
                        EngineButton(
                            label = "Page suivante",
                            enabled = page < lastPage,
                            onClick = { if (page < lastPage) page++ },
                            focusTokens = focusTokens,
                        )
                    }
                }
                lines.subList(start, end).forEach { line ->
                    Spacer(Modifier.height(4.dp))
                    EngineText(line, style = MaterialTheme.typography.bodyMedium)
                }
                // Périmètres de consentement présentés tels que
                // projetés par l'hôte (NUV-AMA-006) : l'interface
                // recueille le geste, la politique métier décide.
                consentScopes.forEach { scope ->
                    Spacer(Modifier.height(10.dp))
                    EngineText(
                        "Consentement : ${scope.label} — " +
                            diagnosticsConsentStatusLabel(scope.status),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Spacer(Modifier.height(4.dp))
                    EngineText(
                        scope.description,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (onConsentScopeChange != null) {
                        Spacer(Modifier.height(6.dp))
                        EngineButton(
                            label = if (scope.status ==
                                DiagnosticsConsentStatus.GRANTED
                            ) {
                                "Retirer : ${scope.label}"
                            } else {
                                "Consentir : ${scope.label}"
                            },
                            onClick = {
                                onConsentScopeChange(
                                    scope.id,
                                    scope.status !=
                                        DiagnosticsConsentStatus.GRANTED,
                                )
                            },
                            focusTokens = focusTokens,
                        )
                    } else {
                        Spacer(Modifier.height(6.dp))
                        EngineText(
                            "Consentement et révocation indisponibles " +
                                "pour ce périmètre.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                // Réévalué à chaque recomposition : expiration/révocation
                // entre armement et confirmation doivent refuser.
                val consentNowMillis = System.currentTimeMillis()
                val missingScopes = missingDiagnosticsConsentScopes(
                    consentScopes,
                    consentNowMillis,
                )
                if (!diagnosticsConsentComplete(
                        consentScopes,
                        consentNowMillis,
                    )
                ) {
                    Spacer(Modifier.height(10.dp))
                    EngineText(
                        if (consentScopes.none { it.required }) {
                            "Export refusé : consentement absent."
                        } else {
                            "Export refusé : consentement requis manquant (" +
                                missingScopes.joinToString(", ") {
                                    it.label
                                } + ")."
                        },
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                // Armement + confirmation distincte (NUV-AMA-006) :
                // premier geste explicite arme, second confirme ;
                // sans confirmation aucun export, et tout aperçu
                // modifié entre-temps désarme (clé génération +
                // empreinte) et exige une nouvelle validation.
                // Empreinte canonique projetée par l'hôte, jamais
                // recalculée par l'interface (LUM-007 23f2c4f).
                val previewFingerprint = state.preview.contractFingerprint
                var armedExport by remember(
                    state.preview.previewGenerationId,
                    previewFingerprint,
                    consentScopes,
                ) { mutableStateOf<ArmedDiagnosticsExport?>(null) }
                var exportRefused by remember(
                    state.preview.previewGenerationId,
                    previewFingerprint,
                ) { mutableStateOf(false) }
                if (exportRefused) {
                    Spacer(Modifier.height(10.dp))
                    EngineText(
                        "Export refusé : aperçu ou consentement modifié " +
                            "depuis la validation, relisez l'aperçu.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                // Focus D-pad stabilisé pendant les transitions de
                // boutons (confirmer -> armer -> confirmer/annuler) :
                // le bouton principal de chaque état reçoit le focus
                // dès son apparition, jamais de focus perdu au vide.
                val diagnosticsPrimaryFocus = remember { FocusRequester() }
                val diagnosticsActionKey = when {
                    !reviewComplete -> "review-pages"
                    state.canConfirmPreview() -> "confirm-preview"
                    armedExport != null -> "confirm-export"
                    state.canShare() -> "arm-export"
                    else -> "prepare-again"
                }
                var previousDiagnosticsActionKey by remember {
                    mutableStateOf<String?>(null)
                }
                LaunchedEffect(diagnosticsActionKey) {
                    if (reviewComplete && shouldRequestDiagnosticsPrimaryFocus(
                            sectionHasFocus = sectionHasFocus,
                            previousActionKey =
                                previousDiagnosticsActionKey,
                            actionKey = diagnosticsActionKey,
                        )
                    ) {
                        runCatching {
                            diagnosticsPrimaryFocus.requestFocus()
                        }
                    }
                    previousDiagnosticsActionKey = diagnosticsActionKey
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    // Confirmation liée à la génération et à
                    // l'empreinte : un aperçu régénéré ou modifié
                    // exige une nouvelle relecture, et l'export
                    // n'est proposé qu'après confirmation (canShare).
                    val armed = armedExport
                    if (!reviewComplete) {
                        EngineText(if (lines.isEmpty()) "Aperçu vide." else "Parcourez toutes les pages avant de confirmer.")
                    } else if (state.canConfirmPreview()) {
                        if (onConfirmPreview == null) {
                            EngineText(
                                "Confirmation indisponible sur " +
                                    "cette version.",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        } else {
                            EngineButton(
                                label = "J'ai relu l'aperçu",
                                modifier = Modifier.focusRequester(
                                    diagnosticsPrimaryFocus,
                                ),
                                onClick = onConfirmPreview,
                                focusTokens = focusTokens,
                            )
                        }
                    } else if (armed != null) {
                        EngineButton(
                            modifier = Modifier.focusRequester(
                                diagnosticsPrimaryFocus,
                            ),
                            label = when (armed.method) {
                                DiagnosticsExportMethod.SAF_CREATE_DOCUMENT ->
                                    "Confirmer l'enregistrement"
                                DiagnosticsExportMethod.FILE_PROVIDER_SHARE ->
                                    "Confirmer le partage"
                            },
                            onClick = {
                                val request = confirmArmedDiagnosticsExport(
                                    state,
                                    armed,
                                    consentScopes,
                                    System.currentTimeMillis(),
                                )
                                armedExport = null
                                // Aucun repli permissif (LUM-007) :
                                // sans exporteur lié à l'instantané,
                                // refus, aucun repli permissif.
                                if (request == null ||
                                    onExportRequest == null
                                ) {
                                    exportRefused = true
                                } else {
                                    onExportRequest(request)
                                }
                            },
                            focusTokens = focusTokens,
                        )
                        EngineButton(
                            label = "Annuler l'export",
                            onClick = { armedExport = null },
                            focusTokens = focusTokens,
                        )
                    } else if (state.canShare()) {
                        val exportEnabled = diagnosticsConsentComplete(
                            consentScopes,
                            consentNowMillis,
                        ) && onExportRequest != null
                        if (onExportRequest != null) {
                            EngineButton(
                                modifier = Modifier.focusRequester(
                                    diagnosticsPrimaryFocus,
                                ),
                                label = "Enregistrer le rapport",
                                onClick = {
                                    armedExport = armDiagnosticsExport(
                                        state,
                                        DiagnosticsExportMethod
                                            .SAF_CREATE_DOCUMENT,
                                        consentScopes,
                                        System.currentTimeMillis(),
                                    )
                                    exportRefused = armedExport == null
                                },
                                enabled = exportEnabled,
                                focusTokens = focusTokens,
                            )
                            if (canShareDiagnosticFile) EngineButton(
                                label = "Partager le rapport",
                                onClick = {
                                    armedExport = armDiagnosticsExport(
                                        state,
                                        DiagnosticsExportMethod
                                            .FILE_PROVIDER_SHARE,
                                        consentScopes,
                                        System.currentTimeMillis(),
                                    )
                                    exportRefused = armedExport == null
                                },
                                enabled = exportEnabled,
                                focusTokens = focusTokens,
                            )
                        } else {
                            EngineText(
                                "Export indisponible : aucun exporteur " +
                                    "lié à l'aperçu confirmé.",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                    EngineButton(
                        label = "Préparer à nouveau",
                        onClick = { onPrepare?.invoke() },
                        enabled = onPrepare != null,
                        focusTokens = focusTokens,
                    )
                }
            }
            DiagnosticsUiState.Sharing ->
                EngineLoadingState(title = "Partage en cours…")
            is DiagnosticsUiState.Error -> EngineErrorState(
                title = "Préparation impossible pour le moment.",
                message = state.collectionError
                    ?.let { diagnosticsCollectionErrorLabel(it) }
                    ?: state.rejection
                        ?.let { diagnosticsExportRejectionLabel(it) }
                    ?: diagnosticsErrorLabel(state.reason),
                onRetry = onPrepare,
            )
        }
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
    /** Instant d'évaluation de l'expiration ; null = maintenant. */
    nowMillis: Long? = null,
) {
    val rememberedNow = remember { System.currentTimeMillis() }
    val evaluatedAt = nowMillis ?: rememberedNow
    val effectiveState = state.effectiveAt(evaluatedAt)
    // Hauteur non bornée : le défaut moteur (menu) rognerait le
    // contenu (aperçu diagnostics, droits ADB) sur écran bas.
    EnginePanel(tokens = tokens, maxHeight = Dp.Infinity, modifier = modifier) {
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
        when (effectiveState) {
            AdbIntegrationUiState.NotOffered -> Unit
            AdbIntegrationUiState.OfferedOptional,
            AdbIntegrationUiState.ReturnedToClassic,
            AdbIntegrationUiState.ConsentExpired -> {
                if (effectiveState is AdbIntegrationUiState.ConsentExpired) {
                    EngineText(
                        "Consentement expiré : le mode classique est " +
                            "de nouveau effectif. Un renouvellement " +
                            "exige une nouvelle demande explicite.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Spacer(Modifier.height(12.dp))
                }
                EngineButton(
                    label = "Demander l'activation",
                    onClick = onRequestConsent,
                    focusTokens = focusTokens,
                )
            }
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
                // État par droit : un droit non mesuré est dit non
                // vérifié, jamais couvert par le badge global.
                effectiveState.permissionRows().forEach { permission ->
                    Spacer(Modifier.height(4.dp))
                    EngineText(
                        "Droit consenti : ${permission.name} — " +
                            adbPermissionAccessibilityLabel(
                                permission.accessibility,
                            ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                adbConsentExpiryLabel(effectiveState.expiresAtMillis)
                    ?.let { expiry ->
                        Spacer(Modifier.height(4.dp))
                        EngineText(
                            "Consentement valable jusqu'au $expiry.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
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
                    "Accès révoqué. Le mode classique reste complet. " +
                        "Repassez par le mode classique avant toute " +
                        "nouvelle demande d'activation.",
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
                message = adbUnavailableLabel(effectiveState.reason),
            )
        }
    }
}
