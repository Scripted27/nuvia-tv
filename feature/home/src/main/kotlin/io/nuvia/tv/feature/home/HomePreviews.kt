package io.nuvia.tv.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import io.nuvia.design.core.DesignTokens
import io.nuvia.design.core.EngineRenderProfile
import io.nuvia.design.core.EngineRenderProfileTokens
import io.nuvia.design.core.HeroArtwork
import io.nuvia.design.core.HeroContentState
import io.nuvia.design.core.HeroItem
import io.nuvia.design.core.HeroMetadata
import io.nuvia.design.ui.EngineTheme
import io.nuvia.tv.model.AppId
import io.nuvia.tv.model.LauncherApp

// Données simulées, previews uniquement — aucun contenu TV réel.
private val previewApps = listOf(
    LauncherApp(AppId("preview.video", ".Main"), "Vidéo (aperçu)"),
    LauncherApp(AppId("preview.music", ".Main"), "Musique (aperçu)"),
    LauncherApp(AppId("preview.photos", ".Main"), "Photos (aperçu)"),
)

private val previewHero = HeroContentState.Ready(
    listOf(
        HeroItem(
            id = "preview-hero",
            artwork = HeroArtwork("preview-art", "preview://art", "Artwork abstrait d'aperçu"),
            title = "Aperçu — données simulées",
            metadata = HeroMetadata(subtitle = "PREVIEW", description = "Aucun contenu réel."),
        ),
    ),
)

@Composable
private fun PreviewArtwork(artwork: HeroArtwork, modifier: Modifier) {
    Box(
        modifier = modifier.background(
            Brush.horizontalGradient(listOf(Color(0xFF142238), Color(0xFF2457A7))),
        ),
    )
}

@Preview(name = "Accueil 720p — données simulées", widthDp = 1280, heightDp = 720)
@Composable
private fun HomePreview720() {
    EngineTheme(tokens = DesignTokens()) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            HomeScreen(
                state = HomeUiState.Ready(
                    favorites = previewApps,
                    appCount = previewApps.size,
                    tvAppKeys = setOf(previewApps[0].stableKey(), previewApps[1].stableKey()),
                ),
                heroState = previewHero,
                onAppClick = {},
                onOpenApps = {},
                onOpenSettings = {},
                artworkContent = { artwork, modifier -> PreviewArtwork(artwork, modifier) },
                appArtwork = { _, modifier ->
                    Box(
                        modifier.background(
                            Brush.horizontalGradient(
                                listOf(Color(0xFF243B53), Color(0xFF486581)),
                            ),
                        ),
                    )
                },
            )
        }
    }
}

@Preview(name = "Accueil 1080p — données simulées", widthDp = 1920, heightDp = 1080)
@Composable
private fun HomePreview1080() {
    EngineTheme(tokens = DesignTokens()) {
        HomeScreen(
            state = HomeUiState.Ready(
                    favorites = previewApps,
                    appCount = previewApps.size,
                    tvAppKeys = setOf(previewApps[0].stableKey(), previewApps[1].stableKey()),
                ),
            heroState = previewHero,
            onAppClick = {},
            onOpenApps = {},
            onOpenSettings = {},
            artworkContent = { artwork, modifier -> PreviewArtwork(artwork, modifier) },
        )
    }
}

@Preview(name = "Accueil vide — données simulées", widthDp = 1280, heightDp = 720)
@Composable
private fun HomePreviewEmpty() {
    EngineTheme(tokens = DesignTokens()) {
        HomeScreen(
            state = HomeUiState.Empty,
            heroState = HeroContentState.Empty,
            onAppClick = {},
            onOpenApps = {},
            onOpenSettings = {},
            artworkContent = { artwork, modifier -> PreviewArtwork(artwork, modifier) },
        )
    }
}

@Preview(name = "Accueil backdrop hôte — simulé", widthDp = 1920, heightDp = 1080)
@Composable
private fun HomePreviewHostBackdrop() {
    // Backdrop hôte simulé (dégradé local, aucun média réel) et profil
    // ENRICHED simulé : le slot appartient à l'hôte, pas à la feature.
    EngineTheme(
        tokens = DesignTokens(),
        renderProfile = EngineRenderProfileTokens(
            profile = EngineRenderProfile.ENRICHED,
        ),
    ) {
        HomeScreen(
            state = HomeUiState.Ready(
                favorites = previewApps,
                appCount = previewApps.size,
            ),
            heroState = previewHero,
            onAppClick = {},
            onOpenApps = {},
            onOpenSettings = {},
            artworkContent = { artwork, modifier -> PreviewArtwork(artwork, modifier) },
            backdropHostContent = {
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF1B1035), Color(0xFF3B1D5E)),
                        ),
                    ),
                )
            },
        )
    }
}
