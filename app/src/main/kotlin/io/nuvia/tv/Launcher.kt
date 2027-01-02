package io.nuvia.tv

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.nuvia.design.core.*
import io.nuvia.design.ui.EngineButton
import io.nuvia.design.ui.EngineTheme
import io.nuvia.design.ui.EngineText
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal enum class Page { HOME, APPS, SETTINGS, LIVE }
// Live requires fresh source discovery and an explicit action to start playback.
internal fun restoredLauncherPage(saved: String?): Page = when (saved) {
    Page.APPS.name -> Page.APPS
    Page.SETTINGS.name -> Page.SETTINGS
    else -> Page.HOME
}

internal data class CatalogUi(
    val home: HomeUiState = HomeUiState.Loading,
    val apps: AppsUiState = AppsUiState.Loading,
    val stale: Boolean = false,
    val lastLaunched: AppId? = null,
)

internal fun catalogUi(entries: List<LauncherCatalogEntry>, lastLaunched: AppId? = null): CatalogUi {
    val snapshot = CatalogSnapshot.Ready(entries.map { it.app })
    val favorites = entries.filter { it.isFavourite }.map { it.app.stableKey() }.toSet()
    val tv = entries.filter { it.isTvApp }.map { it.app.stableKey() }.toSet()
    return CatalogUi(resolveHomeState(snapshot, favorites, tv), resolveAppsState(snapshot, favorites, tvAppKeys = tv), lastLaunched = lastLaunched)
}

/** One bounded cache per launcher; revisions replace stale package artwork. */
private class LauncherIconCache(private val context: android.content.Context) {
    private data class Key(val id: AppId, val size: Int, val revision: Int)
    private val cache = object : android.util.LruCache<Key, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: Key, value: Bitmap): Int = value.allocationByteCount
    }
    fun load(app: LauncherApp, size: Int, revision: Int): Bitmap? {
        val key = Key(app.id, size, revision)
        cache.get(key)?.let { return it }
        return try {
            val drawable = context.packageManager.getActivityIcon(ComponentName(app.id.packageName, app.id.activityName))
            Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also {
                drawable.setBounds(0, 0, size, size)
                drawable.draw(Canvas(it))
                cache.put(key, it)
            }
        } catch (_: android.content.pm.PackageManager.NameNotFoundException) { null }
          catch (_: RuntimeException) { null }
    }
}

@Composable
private fun AppIcon(app: LauncherApp, modifier: Modifier, revision: Int, cache: LauncherIconCache) {
    val context = LocalContext.current
    val size = (72 * context.resources.displayMetrics.density).toInt().coerceIn(48, 256)
    val icon by produceState<ImageBitmap?>(null, app.id, revision, size) {
        value = null
        value = withContext(Dispatchers.IO) { cache.load(app, size, revision)?.asImageBitmap() }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val image = icon
        if (image != null) Image(image, null, Modifier.fillMaxHeight(.78f).aspectRatio(1f))
        else EngineText(app.label.take(1))
    }
}

@Composable
internal fun Launcher(
    page: Page, navigate: (Page) -> Unit, catalog: CatalogUi, discovery: TvDiscoveryResult,
    foreground: Boolean, revision: Int, launch: (LauncherApp) -> Unit,
    toggle: (LauncherApp) -> Unit, refresh: () -> Unit,
    firstFrameMs: Long? = null, catalogueRefreshMs: Long? = null,
) {
    val context = LocalContext.current
    val iconCache = remember(context.applicationContext, revision) { LauncherIconCache(context.applicationContext) }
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
    val prefs = remember(context) { RenderPreferences(context) }
    val scope = rememberCoroutineScope()
    var choices by remember { mutableStateOf(RenderChoices()) }
    var setup by remember { mutableStateOf<SetupState?>(null) }
    var settingsError by remember { mutableStateOf(false) }
    var loadAttempt by remember { mutableIntStateOf(0) }
    var finishBusy by remember { mutableStateOf(false) }
    var launchFailure by remember { mutableStateOf<ManufacturerLaunchFailure?>(null) }
    val writes = remember(prefs) { Channel<RenderChoices>(Channel.CONFLATED) }
    val writeLock = remember(prefs) { Mutex() }
    LaunchedEffect(prefs, loadAttempt) {
        settingsError = false
        try {
            choices = prefs.choices.first()
            setup = prefs.initializeSetup()
        } catch (_: java.io.IOException) { settingsError = true }
    }
    LaunchedEffect(prefs, writes) {
        for (value in writes) {
            try { writeLock.withLock { prefs.save(value) } }
            catch (_: java.io.IOException) {
                Toast.makeText(context, "Préférences non enregistrées", Toast.LENGTH_SHORT).show()
            }
        }
    }
    fun updateChoices(value: RenderChoices) {
        if (finishBusy) return
        choices = value
        writes.trySend(value)
    }
    val appearance = choices.appearance
    val typography = choices.typography
    val tabs = choices.tabs
    val menu = choices.menu
    val palette = choices.palette
    var appKey by rememberSaveable { mutableStateOf<String?>(null) }
    var settingsKey by rememberSaveable { mutableStateOf<String?>(null) }
    var homeKey by rememberSaveable { mutableStateOf<String?>(null) }
    val back = { navigate(Page.HOME) }
    BackHandler { if (setup?.inProgress != true) back() }
    val tokens = remember { DesignTokens() }
    val capabilitiesRender = rememberEngineRenderCapabilities()
    val reduceMotion = foreground && android.os.Build.VERSION.SDK_INT >= 26 &&
        !android.animation.ValueAnimator.areAnimatorsEnabled()
    val transitions = EngineTransitionTokens(kind = choices.transition)
    val rawProfile = EngineRenderProfileTokens(
        profile = choices.tier, reduceMotion = reduceMotion || choices.reduced,
        material = EngineMaterialTokens.fromAppearance(appearance).let { material ->
            choices.material?.let { material.copy(kind = it) } ?: material
        },
        backdrop = EngineBackdropTokens(kind = EngineBackdropKind.HOST_CONTENT, scrimAlpha = .25f),
    )
    val profile = rawProfile.resolve(capabilitiesRender)
    val focus = profile.focus.toEngineFocusTokens()
    EngineTheme(tokens = tokens, renderProfile = profile, appearance = appearance, typographyCustomization = typography,
        visualTokens = VisualTokens(darkColors = palette, lightColors = palette)) {
        if (setup == null) {
            Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center) {
                EngineText(if (settingsError) "Préférences indisponibles" else "Chargement des préférences…")
                if (settingsError) EngineButton(label = "Réessayer", onClick = { loadAttempt++ })
            }
        } else if (setup?.inProgress == true) {
            OnboardingScreen(
                initialState = onboardingStateFromName(capabilities.showLive, setup?.step),
                focusTokens = focus,
                onStepChanged = { step ->
                    scope.launch {
                        try { prefs.saveSetupStep(step) }
                        catch (_: java.io.IOException) { Toast.makeText(context, "Étape non enregistrée", Toast.LENGTH_SHORT).show() }
                    }
                },
                onOutcome = { outcome ->
                    if (!finishBusy) {
                        finishBusy = true
                        scope.launch {
                            try {
                                while (writes.tryReceive().isSuccess) { /* discard superseded snapshots */ }
                                writeLock.withLock {
                                    prefs.save(choices)
                                    prefs.finishSetup(outcome)
                                }
                                setup = SetupState(if (outcome == OnboardingOutcome.Completed) "completed" else "skipped", null)
                                navigate(Page.HOME)
                            } catch (_: java.io.IOException) {
                                Toast.makeText(context, "Configuration non enregistrée. Réessayez.", Toast.LENGTH_SHORT).show()
                            } finally { finishBusy = false }
                        }
                    }
                },
                stepContent = { step ->
                    when (step) {
                        OnboardingStep.FAVORIS -> {
                            val ready = catalog.apps as? AppsUiState.Ready
                            if (ready == null) EngineText("Catalogue momentanément indisponible")
                            else LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(ready.apps, key = { it.stableKey() }) { entry ->
                                    EngineButton(label = entry.label, selected = entry.stableKey() in ready.favoriteKeys,
                                        focusTokens = focus, onClick = { toggle(entry) })
                                }
                            }
                        }
                        OnboardingStep.APPARENCE -> LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(ThemePreset.entries.toList(), key = { it.themeId }) { preset ->
                                EngineButton(label = preset.label, selected = activeThemePreset(palette, appearance) == preset,
                                    focusTokens = focus, onClick = {
                                        val selection = themePresetSelection(preset)
                                        updateChoices(choices.copy(palette = selection.palette, appearance = selection.appearance,
                                            material = selection.materialKind))
                                    })
                            }
                        }
                        else -> Unit
                    }
                },
            )
        } else when (page) {
            Page.HOME -> {
                val favorite = (catalog.home as? HomeUiState.Ready)?.favorites?.firstOrNull()
                val suggestion = LocalRecommendations.suggest(choices.recommendationsEnabled,
                    (catalog.apps as? AppsUiState.Ready)?.apps.orEmpty(), catalog.lastLaunched, catalog.stale)
                val featured = suggestion?.app ?: favorite
                val hero = remember(featured, suggestion, catalog.stale) {
                    HeroContentState.Ready(listOf(HeroItem(
                        id = "local", artwork = HeroArtwork("local", "nuvia://home"),
                        title = featured?.label ?: "Bienvenue sur Nuvia",
                        metadata = HeroMetadata(description = if (catalog.stale) "Catalogue mémorisé : actualisation indisponible." else if (suggestion != null) "Suggestion locale : dernière application ouverte." else if (favorite == null)
                            "Dans Applications, utilisez la touche Menu pour ajouter vos favoris."
                            else "Votre premier favori"),
                        actions = listOf(HeroAction("open", if (featured == null) "Explorer les applications" else "Ouvrir"))
                    )))
                }
                HomeScreen(focusTokens = focus, state = catalog.home, heroState = hero, tokens = tokens,
                    rememberedFavoriteKey = homeKey, onFavoriteFocused = { homeKey = it },
                    renderProfile = rawProfile, renderCapabilities = capabilitiesRender,
                    transitionTokens = transitions,
                    backdropHostContent = {
                        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
                            MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.background
                        ))))
                    },
                    onAppClick = { homeKey = it.stableKey(); launch(it) },
                    onOpenApps = { navigate(Page.APPS) }, onOpenSettings = { navigate(Page.SETTINGS) },
                    onHeroAction = { _, _ -> if (featured == null) navigate(Page.APPS) else launch(featured) },
                    onRetry = refresh, capabilities = capabilities,
                    liveSection = { EngineButton(label = "Sources TV", onClick = { navigate(Page.LIVE) }) },
                    artworkContent = { _, modifier ->
                        EngineBackdrop(modifier = modifier, tokens = profile.backdrop, hostContent = {
                            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(
                                Color(0xff111c39), Color(0xff343867), Color(0xff146969)
                            ))))
                        }) {
                          Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
                            featured?.let { AppIcon(it, Modifier.fillMaxHeight().fillMaxWidth(.32f), revision, iconCache) }
                          }
                        }
                    },
                    appArtwork = { app, modifier -> AppIcon(app, modifier, revision, iconCache) })
            }
            Page.APPS -> AppsScreen(focusTokens = focus, state = catalog.apps, tokens = tokens, rememberedKey = appKey,
                onAppFocused = { appKey = it },
                renderProfile = rawProfile, renderCapabilities = capabilitiesRender,
                onAppClick = { appKey = it.stableKey(); launch(it) },
                onToggleFavorite = { appKey = it.stableKey(); toggle(it) },
                onRetry = refresh, onBack = back,
                appArtwork = { app, modifier -> AppIcon(app, modifier, revision, iconCache) })
            Page.SETTINGS -> LocalReportControls(choices.tier) { controls, export ->
                SettingsScreen(focusTokens = focus, tokens = tokens, appearance = appearance,
                recommendationsEnabled = choices.recommendationsEnabled,
                onRecommendationsEnabledChange = { updateChoices(choices.copy(recommendationsEnabled = it)) },
                localTimingLabel = listOfNotNull(
                    firstFrameMs?.let { "Premier signal de frame : $it ms" },
                    catalogueRefreshMs?.let { "Dernière actualisation réussie : $it ms" },
                ).joinToString(" · ").ifBlank { null },
                rememberedEntryId = settingsKey, onEntryFocused = { settingsKey = it },
                diagnosticsState = controls.state,
                diagnosticsConsentScopes = listOfNotNull(controls.report?.scope),
                onPrepareDiagnostics = { controls.clear(); controls.asking = true },
                onConfirmDiagnosticsPreview = {
                    controls.report = controls.report?.confirm(System.currentTimeMillis())
                },
                onDiagnosticsConsentScopeChange = { _, _ -> controls.clear() },
                onExportDiagnosticsRequest = export,
                canShareDiagnosticFile = false,
                onAppearanceChange = { updateChoices(choices.copy(appearance = it)) },
                renderProfile = rawProfile, renderCapabilities = capabilitiesRender,
                transitionTokens = transitions,
                onRenderProfileChange = { next ->
                    updateChoices(choices.copy(tier = next.profile,
                        material = if (next.material.kind != rawProfile.material.kind ||
                            next.profile == EngineRenderProfile.CUSTOM) next.material.kind else choices.material,
                        reduced = if (reduceMotion) choices.reduced else next.reduceMotion))
                },
                onTransitionTokensChange = { updateChoices(choices.copy(transition = it.kind)) }, palette = palette, onPaletteChange = { updateChoices(choices.copy(palette = it)) },
                typography = typography, onTypographyChange = { updateChoices(choices.copy(typography = it)) },
                tabs = tabs, onTabsChange = { updateChoices(choices.copy(tabs = it)) }, menu = menu, onMenuChange = { updateChoices(choices.copy(menu = it)) },
                capabilities = capabilities, onOpenLiveSettings = { navigate(Page.LIVE) },
                manufacturerLaunchFailure = launchFailure,
                onOpenManufacturerSettings = { kind ->
                    launchFailure = when (options[kind]?.let { oem.launch(it.candidate.id) }) {
                        is OemLaunchResult.Started -> null
                        is OemLaunchResult.Denied -> ManufacturerLaunchFailure.DENIED
                        is OemLaunchResult.Vanished -> ManufacturerLaunchFailure.VANISHED
                        else -> ManufacturerLaunchFailure.NOT_OFFERABLE
                    }
                },
                updateState = UpdateUiState.Unavailable("Vérification indisponible sur cette version de test"),
                onEntrySelected = { entry ->
                    when (entry) {
                        SettingsEntry.FAVORITES -> navigate(Page.APPS)
                        SettingsEntry.ABOUT -> Toast.makeText(context, "Nuvia TV · Alpha", Toast.LENGTH_SHORT).show()
                        else -> Unit
                    }
                }, onBack = back)
            }
            Page.LIVE -> {
                if (capabilities.showLive && discovery is TvDiscoveryResult.Ready) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(24.dp)) {
                        LiveHost(discovery.inputs, capabilities, foreground, rawProfile, capabilitiesRender)
                    }
                } else LaunchedEffect(Unit) { back() }
            }
        }
    }
}
