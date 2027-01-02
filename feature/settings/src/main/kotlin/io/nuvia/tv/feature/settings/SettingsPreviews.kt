package io.nuvia.tv.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.tooling.preview.Preview
import io.nuvia.design.core.DesignTokens
import io.nuvia.design.core.EngineRenderProfile
import io.nuvia.design.core.EngineRenderProfileTokens
import io.nuvia.design.core.EngineTransitionTokens
import io.nuvia.design.core.MenuPresentationTokens
import io.nuvia.design.core.TabPresentationTokens
import io.nuvia.design.core.ThemeAppearanceTokens
import io.nuvia.design.core.TypographyCustomizationTokens
import io.nuvia.design.ui.EngineTheme
import io.nuvia.tv.model.CapabilityStatus
import io.nuvia.tv.model.ConnectionStatus
import io.nuvia.tv.model.DeviceCapabilities
import io.nuvia.tv.model.InputDiscovery
import io.nuvia.tv.model.InputKind
import io.nuvia.tv.model.LiveInput
import io.nuvia.tv.model.SettingsKind

@Preview(name = "Réglages 1080p — données simulées", widthDp = 1920, heightDp = 1080)
@Composable
private fun SettingsPreview() {
    var appearance by remember { mutableStateOf(ThemeAppearanceTokens()) }
    var typography by remember { mutableStateOf(TypographyCustomizationTokens()) }
    var tabs by remember { mutableStateOf(TabPresentationTokens()) }
    var menu by remember { mutableStateOf(MenuPresentationTokens()) }
    // Profil premium simulé, preview uniquement : état local, aucune
    // persistance, capacités mesurées par le moteur à l'exécution.
    var renderProfile by remember {
        mutableStateOf(
            EngineRenderProfileTokens(profile = EngineRenderProfile.ENRICHED),
        )
    }
    var transitionTokens by remember { mutableStateOf(EngineTransitionTokens()) }
    EngineTheme(tokens = DesignTokens(), renderProfile = renderProfile) {
        SettingsScreen(
            appearance = appearance,
            onAppearanceChange = { appearance = it },
            typography = typography,
            onTypographyChange = { typography = it },
            tabs = tabs,
            onTabsChange = { tabs = it },
            menu = menu,
            onMenuChange = { menu = it },
            renderProfile = renderProfile,
            onRenderProfileChange = { renderProfile = it },
            transitionTokens = transitionTokens,
            onTransitionTokensChange = { transitionTokens = it },
            // Capacités simulées, preview uniquement.
            capabilities = DeviceCapabilities(
                discovery = InputDiscovery.Ready(
                    listOf(
                        LiveInput(
                            id = "sim-hdmi",
                            kind = InputKind.HDMI,
                            connection = ConnectionStatus.CONNECTED,
                            preview = CapabilityStatus.AVAILABLE,
                            manufacturerFallback = CapabilityStatus.UNKNOWN,
                        ),
                    ),
                ),
                settings = setOf(SettingsKind.OEM_IMAGE, SettingsKind.SOURCES),
                extendedDiagnostics = CapabilityStatus.AVAILABLE,
            ),
            manufacturerEntries = listOf(
                ManufacturerSettingsUi(
                    id = "sim-sources",
                    kind = SettingsKind.SOURCES,
                    quality = ManufacturerSettingsQuality.SPECIFIC,
                    offerable = true,
                ),
                ManufacturerSettingsUi(
                    id = "sim-image",
                    kind = SettingsKind.OEM_IMAGE,
                    quality = ManufacturerSettingsQuality.GENERIC_FALLBACK,
                    offerable = true,
                ),
            ),
            diagnosticsState = DiagnosticsUiState.ReadyToShare(
                preview = DiagnosticsPreviewUi(
                    eventCount = 1,
                    errorCount = 0,
                    includedSections = listOf("appareil anonymisé"),
                    previewLines = listOf("Événement simulé, preview uniquement."),
                    contractFingerprint = "a".repeat(64),
                ),
            ),
            adbState = AdbIntegrationUiState.OfferedOptional,
            updateState = UpdateUiState.Available(
                versionLabel = "aperçu",
                notes = "Notes simulées, preview uniquement.",
            ),
        )
    }
}

@Preview(name = "Réglages profil réduit — simulé", widthDp = 1280, heightDp = 720)
@Composable
private fun SettingsPreviewReducedProfile() {
    var appearance by remember { mutableStateOf(ThemeAppearanceTokens()) }
    var typography by remember { mutableStateOf(TypographyCustomizationTokens()) }
    var tabs by remember { mutableStateOf(TabPresentationTokens()) }
    var menu by remember { mutableStateOf(MenuPresentationTokens()) }
    // REDUCED simulé : la résolution doit retirer flou et profondeur
    // même si le profil brut les demande.
    var renderProfile by remember {
        mutableStateOf(
            EngineRenderProfileTokens(profile = EngineRenderProfile.REDUCED),
        )
    }
    EngineTheme(tokens = DesignTokens(), renderProfile = renderProfile) {
        SettingsScreen(
            appearance = appearance,
            onAppearanceChange = { appearance = it },
            typography = typography,
            onTypographyChange = { typography = it },
            tabs = tabs,
            onTabsChange = { tabs = it },
            menu = menu,
            onMenuChange = { menu = it },
            renderProfile = renderProfile,
            onRenderProfileChange = { renderProfile = it },
        )
    }
}
