package io.nuvia.tv.feature.live

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import io.nuvia.design.core.DesignTokens
import io.nuvia.design.ui.EngineText
import io.nuvia.design.ui.EngineTheme
import io.nuvia.tv.model.CapabilityStatus
import io.nuvia.tv.model.ConnectionStatus
import io.nuvia.tv.model.DeviceCapabilities
import io.nuvia.tv.model.InputDiscovery
import io.nuvia.tv.model.InputKind
import io.nuvia.tv.model.LiveInput

// Données simulées, previews uniquement : aucune source réelle affirmée.
private fun simulatedCapabilities(): DeviceCapabilities = DeviceCapabilities(
    discovery = InputDiscovery.Ready(
        listOf(
            LiveInput(
                id = "sim-hdmi",
                kind = InputKind.HDMI,
                connection = ConnectionStatus.CONNECTED,
                preview = CapabilityStatus.AVAILABLE,
                manufacturerFallback = CapabilityStatus.UNKNOWN,
            ),
            LiveInput(
                id = "sim-tuner",
                kind = InputKind.TUNER,
                connection = ConnectionStatus.UNKNOWN,
                preview = CapabilityStatus.UNSUPPORTED,
                manufacturerFallback = CapabilityStatus.AVAILABLE,
            ),
        ),
    ),
)

@Preview(name = "Live masqué MiBox — données simulées", widthDp = 1920, heightDp = 400)
@Composable
private fun LiveHiddenPreview() {
    EngineTheme(tokens = DesignTokens()) {
        // Aucune source : la section ne compose rien.
        LiveSection(state = resolveLiveUiState(DeviceCapabilities()))
        EngineText(
            text = "Aperçu simulé : aucune rubrique Live.",
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

@Preview(name = "Live sélecteur 1080p — données simulées", widthDp = 1920, heightDp = 700)
@Composable
private fun LiveSelectorPreview() {
    EngineTheme(tokens = DesignTokens()) {
        LiveSection(
            state = resolveLiveUiState(
                simulatedCapabilities(),
                sourceLabels = mapOf(
                    "sim-hdmi" to LiveSourceUi(
                        simulatedCapabilities().let {
                            (it.discovery as InputDiscovery.Ready).inputs.first()
                        },
                        label = "HDMI 1 simulé",
                    ),
                ),
            ),
        )
    }
}

@Preview(name = "Live lecture 720p — données simulées", widthDp = 1280, heightDp = 720)
@Composable
private fun LivePlayingPreview() {
    EngineTheme(tokens = DesignTokens()) {
        LiveSection(
            state = resolveLiveUiState(
                simulatedCapabilities(),
                session = LiveSessionState.Playing("sim-hdmi"),
            ),
            videoSlot = { _, modifier ->
                Box(modifier = modifier.fillMaxSize()) {
                    EngineText(
                        text = "Slot vidéo hôte — aperçu simulé",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            },
        )
    }
}

@Preview(name = "Live déconnecté — données simulées", widthDp = 1920, heightDp = 700)
@Composable
private fun LiveDisconnectedPreview() {
    EngineTheme(tokens = DesignTokens()) {
        LiveSection(
            state = resolveLiveUiState(
                simulatedCapabilities(),
                session = LiveSessionState.Disconnected("sim-hdmi"),
            ),
            onRetry = {},
        )
    }
}

@Preview(name = "Live contenu bloqué — données simulées", widthDp = 1920, heightDp = 700)
@Composable
private fun LiveBlockedPreview() {
    EngineTheme(tokens = DesignTokens()) {
        LiveSection(
            state = resolveLiveUiState(
                simulatedCapabilities(),
                session = LiveSessionState.Blocked("sim-hdmi"),
            ),
        )
    }
}

@Preview(name = "Live tampon 1080p — données simulées", widthDp = 1920, heightDp = 900)
@Composable
private fun LiveBufferingPreview() {
    EngineTheme(tokens = DesignTokens()) {
        // Cadre moteur BUFFERING : spinner + message, slot simulé.
        LiveSection(
            state = resolveLiveUiState(
                simulatedCapabilities(),
                session = LiveSessionState.Loading(
                    "sim-hdmi", LiveLoadingPhase.BUFFERING,
                ),
            ),
            videoSlot = { _, modifier ->
                Box(modifier = modifier.fillMaxSize()) {
                    EngineText(
                        text = "Slot vidéo hôte — aperçu simulé",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            },
        )
    }
}

@Preview(name = "Live pause 1080p — données simulées", widthDp = 1920, heightDp = 900)
@Composable
private fun LivePausedPreview() {
    EngineTheme(tokens = DesignTokens()) {
        // Cadre moteur PAUSED : badge pause, fenêtre conservée, slot simulé.
        LiveSection(
            state = resolveLiveUiState(
                simulatedCapabilities(),
                session = LiveSessionState.Paused("sim-hdmi"),
            ),
            videoSlot = { _, modifier ->
                Box(modifier = modifier.fillMaxSize()) {
                    EngineText(
                        text = "Slot vidéo hôte — aperçu simulé",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            },
        )
    }
}
