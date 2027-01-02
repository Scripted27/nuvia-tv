package io.nuvia.tv

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.lifecycle.lifecycleScope
import io.nuvia.tv.feature.apps.AppsUiState
import io.nuvia.tv.feature.home.HomeUiState
import io.nuvia.tv.model.*
import io.nuvia.tv.platform.*
import io.nuvia.tv.platform.tvinput.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.IOException

class MainActivity : ComponentActivity() {
    private val app get() = application as NuviaApplication
    private var screen by mutableStateOf(Page.HOME)
    private var catalog by mutableStateOf(CatalogUi())
    private var inputs by mutableStateOf<TvDiscoveryResult>(TvDiscoveryResult.Unsupported)
    private var foreground by mutableStateOf(false)
    private var revision by mutableIntStateOf(0)
    private var firstFrameMs by mutableStateOf<Long?>(null)
    private var catalogueRefreshMs by mutableStateOf<Long?>(null)
    private var observers: Job? = null
    private val refreshGate = RefreshGate()
    private var refreshJob: Job? = null
    private val scope get() = lifecycleScope

    override fun onCreate(savedInstanceState: Bundle?) {
        val activityStart = SystemClock.elapsedRealtime()
        super.onCreate(savedInstanceState)
        screen = restoredLauncherPage(savedInstanceState?.getString("nuvia.page"))
        setContent {
            LaunchedEffect(Unit) {
                withFrameNanos { firstFrameMs = (SystemClock.elapsedRealtime() - activityStart).coerceAtLeast(0) }
            }
            Launcher(screen, { screen = it }, catalog, inputs, foreground, revision,
                ::launchApp, ::toggleFavourite, ::refresh, firstFrameMs, catalogueRefreshMs)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("nuvia.page", screen.name)
        super.onSaveInstanceState(outState)
    }

    override fun onStart() {
        super.onStart()
        observers = scope.launch {
            launch {
                packageChanges().conflate().collectLatest {
                    delay(200)
                    revision++
                    refresh()
                }
            }
            launch {
                AndroidTvInputDiscovery(applicationContext).changes()
                    .catch { emit(TvDiscoveryResult.Unavailable("TIF unavailable")) }
                    .collect { inputs = it }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        foreground = true
        refresh()
    }

    override fun onPause() {
        foreground = false
        super.onPause()
    }

    override fun onStop() {
        observers?.cancel()
        refreshGate.invalidate()
        refreshJob?.cancel()
        inputs = TvDiscoveryResult.Unsupported
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) screen = Page.HOME
    }

    private fun refresh() {
        val started = SystemClock.elapsedRealtime()
        val token = refreshGate.begin()
        refreshJob?.cancel()
        refreshJob = scope.launch {
            try {
                if (catalog.home == HomeUiState.Loading) {
                    val cached = withContext(Dispatchers.IO) { app.catalogCache.load() }
                    if (cached.isNotEmpty()) present(cached, token, stale = true)
                }
                val result = app.catalog.discovered()
                val fresh = CatalogueRefreshApplier(app.catalogCache, app.preferences)
                    .apply(refreshGate, token, result)
                if (fresh != null) {
                    present(fresh, token)
                    if (refreshGate.isCurrent(token)) catalogueRefreshMs = SystemClock.elapsedRealtime() - started
                }
                else if (result.isFailure && refreshGate.isCurrent(token)) unavailable()
            } catch (e: IOException) {
                if (refreshGate.isCurrent(token)) unavailable()
            }
        }
    }

    private suspend fun present(entries: List<DiscoveredApp>, token: Long, stale: Boolean = false) {
        val prefs = app.preferences.preferences.first()
        val ui = withContext(Dispatchers.Default) { catalogUi(entries.toCatalogEntries(prefs), prefs.lastLaunched) }
        if (refreshGate.isCurrent(token)) catalog = ui.copy(stale = stale)
    }

    private fun unavailable() {
        if (catalog.apps !is AppsUiState.Ready) {
            catalog = CatalogUi(HomeUiState.Unavailable(CatalogFailure.PLATFORM_UNAVAILABLE),
                AppsUiState.Unavailable(CatalogFailure.PLATFORM_UNAVAILABLE))
        } else {
            catalog = catalog.copy(stale = true)
            Toast.makeText(this, R.string.catalog_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    private fun launchApp(target: LauncherApp) {
        scope.launch {
            when (AndroidAppLauncher(this@MainActivity).launch(target.id)) {
                LaunchResult.Started -> try { app.preferences.recordLaunch(target.id) } catch (_: IOException) { /* launch succeeded */ }
                LaunchResult.NotFound -> {
                    Toast.makeText(this@MainActivity, R.string.launch_failed, Toast.LENGTH_SHORT).show()
                    refresh()
                }
                LaunchResult.Denied, LaunchResult.Unavailable ->
                    Toast.makeText(this@MainActivity, R.string.launch_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun toggleFavourite(target: LauncherApp) {
        scope.launch {
            try {
                app.preferences.toggleFavourite(target.id)
                refresh()
            } catch (_: IOException) {
                Toast.makeText(this@MainActivity, "Favori non enregistré", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
