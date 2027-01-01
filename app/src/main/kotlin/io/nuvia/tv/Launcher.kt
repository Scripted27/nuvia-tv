package io.nuvia.tv

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.nuvia.design.core.*
import io.nuvia.design.ui.EngineButton
import io.nuvia.design.ui.EngineTheme
import io.nuvia.design.ui.EngineBackdrop
import io.nuvia.design.ui.rememberEngineRenderCapabilities
import io.nuvia.tv.feature.apps.AppsScreen
import io.nuvia.tv.feature.apps.AppsUiState
import io.nuvia.tv.feature.apps.resolveAppsState
import io.nuvia.tv.feature.apps.stableKey
import io.nuvia.tv.feature.home.HomeScreen
import io.nuvia.tv.feature.home.HomeUiState
import io.nuvia.tv.feature.home.resolveHomeState
import io.nuvia.tv.feature.settings.*
import io.nuvia.tv.model.*
import io.nuvia.tv.platform.LauncherCatalogEntry
import io.nuvia.tv.platform.oem.*
import io.nuvia.tv.platform.tvinput.*
import kotlinx.coroutines.*

internal enum class Page { HOME, APPS, SETTINGS, LIVE }
internal data class CatalogUi(
    val home: HomeUiState = HomeUiState.Loading,
    val apps: AppsUiState = AppsUiState.Loading,
)

internal fun catalogUi(entries: List<LauncherCatalogEntry>): CatalogUi {
    val snapshot = CatalogSnapshot.Ready(entries.map { it.app })
    val favorites = entries.filter { it.isFavourite }.map { it.app.stableKey() }.toSet()
    val tv = entries.filter { it.isTvApp }.map { it.app.stableKey() }.toSet()
    return CatalogUi(resolveHomeState(snapshot, favorites, tv), resolveAppsState(snapshot, favorites, tvAppKeys = tv))
}

@Composable
private fun AppIcon(app: LauncherApp, modifier: Modifier, revision: Int) {
    val context = LocalContext.current
    val icon by produceState<ImageBitmap?>(null, app.id, revision) {
        value = withContext(Dispatchers.IO) {
            try {
                val pm = context.packageManager
                val drawable = pm.getActivityIcon(ComponentName(app.id.packageName, app.id.activityName))
                val size = (72 * context.resources.displayMetrics.density).toInt().coerceIn(48, 256)
                Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also {
                    drawable.setBounds(0, 0, size, size)
                    drawable.draw(Canvas(it))
                }.asImageBitmap()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { null }
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        icon?.let { Image(it, null, Modifier.fillMaxHeight(.78f).aspectRatio(1f)) }
    }
}

@Composable
internal fun Launcher(
    page: Page, navigate: (Page) -> Unit, catalog: CatalogUi, discovery: TvDiscoveryResult,
    foreground: Boolean, revision: Int, launch: (LauncherApp) -> Unit,
    toggle: (LauncherApp) -> Unit, refresh: () -> Unit,
) {
    val context = LocalContext.current
    val oem = remember(context) { AndroidOemIntegration(context) }
    var options by remember { mutableStateOf<Map<SettingsKind, OemSettingsEntry>>(emptyMap()) }
    LaunchedEffect(foreground, revision) {
        if (foreground) options = withContext(Dispatchers.IO) {
            try { OemSettingsRegistry().bestOfferable(oem.discoverEntries()) }
            catch (e: CancellationException) { throw e }
            catch (_: RuntimeException) { emptyMap() }
        }
    }
    val capabilities = discovery.toDeviceCapabilities(settings = options.keys)
    var appearance by remember { mutableStateOf(ThemeAppearanceTokens()) }
    var typography by remember { mutableStateOf(TypographyCustomizationTokens()) }
    var tabs by remember { mutableStateOf(TabPresentationTokens()) }
    var menu by remember { mutableStateOf(MenuPresentationTokens()) }
    var palette by remember { mutableStateOf(ColorPalettes.dark) }
    var appKey by remember { mutableStateOf<String?>(null) }
    var homeKey by remember { mutableStateOf<String?>(null) }
    val back = { navigate(Page.HOME) }
    BackHandler { back() }
    val tokens = remember { DesignTokens() }
    val capabilitiesRender = rememberEngineRenderCapabilities()
    val reduceMotion = foreground && android.os.Build.VERSION.SDK_INT >= 26 &&
        !android.animation.ValueAnimator.areAnimatorsEnabled()
    val profile = remember(appearance, capabilitiesRender, reduceMotion) {
        EngineRenderProfileTokens(
            profile = EngineRenderProfile.BALANCED,
            reduceMotion = reduceMotion,
            material = EngineMaterialTokens.fromAppearance(appearance),
            backdrop = EngineBackdropTokens(kind = EngineBackdropKind.HOST_CONTENT, scrimAlpha = .25f),
        ).resolve(capabilitiesRender)
    }
    val focus = profile.focus.toEngineFocusTokens()
    EngineTheme(tokens = tokens, renderProfile = profile, appearance = appearance, typographyCustomization = typography,
        visualTokens = VisualTokens(darkColors = palette, lightColors = palette)) {
        when (page) {
            Page.HOME -> {
                val favorite = (catalog.home as? HomeUiState.Ready)?.favorites?.firstOrNull()
                val hero = remember(favorite) {
                    HeroContentState.Ready(listOf(HeroItem(
                        id = "local", artwork = HeroArtwork("local", "nuvia://home"),
                        title = favorite?.label ?: "Bienvenue sur Nuvia",
                        metadata = HeroMetadata(description = if (favorite == null)
                            "Dans Applications, utilisez la touche Menu pour ajouter vos favoris."
                            else "Votre premier favori"),
                        actions = listOf(HeroAction("open", if (favorite == null) "Explorer les applications" else "Ouvrir"))
                    )))
                }
                HomeScreen(focusTokens = focus, state = catalog.home, heroState = hero, tokens = tokens,
                    rememberedFavoriteKey = homeKey,
                    onAppClick = { homeKey = it.stableKey(); launch(it) },
                    onOpenApps = { navigate(Page.APPS) }, onOpenSettings = { navigate(Page.SETTINGS) },
                    onHeroAction = { _, _ -> if (favorite == null) navigate(Page.APPS) else launch(favorite) },
                    onRetry = refresh, capabilities = capabilities,
                    liveSection = { EngineButton(label = "Sources TV", onClick = { navigate(Page.LIVE) }) },
                    artworkContent = { _, modifier ->
                        EngineBackdrop(modifier = modifier, tokens = profile.backdrop, hostContent = {
                            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(
                                Color(0xff111c39), Color(0xff343867), Color(0xff146969)
                            ))))
                        }) {
                          Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
                            favorite?.let { AppIcon(it, Modifier.fillMaxHeight().fillMaxWidth(.32f), revision) }
                          }
                        }
                    },
                    appArtwork = { app, modifier -> AppIcon(app, modifier, revision) })
            }
            Page.APPS -> AppsScreen(focusTokens = focus, state = catalog.apps, tokens = tokens, rememberedKey = appKey,
                onAppClick = { appKey = it.stableKey(); launch(it) },
                onToggleFavorite = { appKey = it.stableKey(); toggle(it) },
                onRetry = refresh, onBack = back,
                appArtwork = { app, modifier -> AppIcon(app, modifier, revision) })
            Page.SETTINGS -> SettingsScreen(focusTokens = focus, tokens = tokens, appearance = appearance,
                onAppearanceChange = { appearance = it }, palette = palette, onPaletteChange = { palette = it },
                typography = typography, onTypographyChange = { typography = it },
                tabs = tabs, onTabsChange = { tabs = it }, menu = menu, onMenuChange = { menu = it },
                capabilities = capabilities, onOpenLiveSettings = { navigate(Page.LIVE) },
                onOpenManufacturerSettings = { kind -> options[kind]?.let { oem.launch(it.candidate.id) } },
                updateState = UpdateUiState.Unavailable("Vérification indisponible sur cette version de test"),
                onEntrySelected = { entry ->
                    when (entry) {
                        SettingsEntry.FAVORITES -> navigate(Page.APPS)
                        SettingsEntry.ABOUT -> Toast.makeText(context, "Nuvia TV · Alpha", Toast.LENGTH_SHORT).show()
                        else -> Unit
                    }
                }, onBack = back)
            Page.LIVE -> {
                if (capabilities.showLive && discovery is TvDiscoveryResult.Ready) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(24.dp)) {
                        LiveHost(discovery.inputs, capabilities, foreground)
                    }
                } else LaunchedEffect(Unit) { back() }
            }
        }
    }
}
