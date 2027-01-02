package io.nuvia.tv.feature.apps

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import io.nuvia.design.core.DesignTokens
import io.nuvia.design.ui.EngineTheme
import io.nuvia.tv.model.AppId
import io.nuvia.tv.model.CatalogFailure
import io.nuvia.tv.model.LauncherApp

// Données simulées, previews uniquement.
private val previewApps = (1..12).map {
    LauncherApp(AppId("preview.app$it", ".Main"), "Application $it (aperçu)")
}

@Preview(name = "Applications 1080p — données simulées", widthDp = 1920, heightDp = 1080)
@Composable
private fun AppsPreview() {
    EngineTheme(tokens = DesignTokens()) {
        AppsScreen(
            state = AppsUiState.Ready(
                apps = previewApps,
                favoriteKeys = setOf(previewApps.first().stableKey()),
                tvAppKeys = previewApps.take(8).map { it.stableKey() }.toSet(),
            ),
            onAppClick = {},
        )
    }
}

@Preview(name = "Applications chargement", widthDp = 1280, heightDp = 720)
@Composable
private fun AppsLoadingPreview() {
    EngineTheme(tokens = DesignTokens()) {
        AppsScreen(state = AppsUiState.Loading, onAppClick = {})
    }
}

@Preview(name = "Applications indisponible — données simulées", widthDp = 1280, heightDp = 720)
@Composable
private fun AppsUnavailablePreview() {
    EngineTheme(tokens = DesignTokens()) {
        AppsScreen(
            state = AppsUiState.Unavailable(CatalogFailure.PLATFORM_UNAVAILABLE),
            onAppClick = {},
        )
    }
}
