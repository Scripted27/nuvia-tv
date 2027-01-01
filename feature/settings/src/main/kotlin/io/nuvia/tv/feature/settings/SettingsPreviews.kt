package io.nuvia.tv.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.tooling.preview.Preview
import io.nuvia.design.core.DesignTokens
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
    EngineTheme(tokens = DesignTokens()) {
        SettingsScreen(
            appearance = appearance,
            onAppearanceChange = { appearance = it },
            typography = typography,
            onTypographyChange = { typography = it },
            tabs = tabs,
            onTabsChange = { tabs = it },
            menu = menu,
            onMenuChange = { menu = it },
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
            diagnosticsState = DiagnosticsUiState.ReadyToShare(
                previewLines = listOf("Événement simulé, preview uniquement."),
                eventCount = 1,
            ),
            adbState = AdbIntegrationUiState.OfferedOptional,
            updateState = UpdateUiState.Available(
                versionLabel = "aperçu",
                notes = "Notes simulées, preview uniquement.",
            ),
        )
    }
}
