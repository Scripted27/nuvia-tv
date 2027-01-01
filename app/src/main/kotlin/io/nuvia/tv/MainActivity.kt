package io.nuvia.tv

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import io.nuvia.tv.model.CatalogSnapshot
import io.nuvia.tv.model.LaunchResult
import io.nuvia.tv.platform.AndroidAppLauncher
import io.nuvia.tv.platform.DiscoveredApp
import io.nuvia.tv.platform.packageChanges
import io.nuvia.tv.platform.platformCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Temporary functional host, deliberately free of any design-engine logic:
 * it proves the Android foundations (HOME role eligibility, catalogue,
 * explicit launch, package changes, offline cache, lifecycle) with the
 * plain platform widgets. The real interface replaces this screen through
 * feature:home on Nuvia Design components; nothing here is to be reused as
 * a second graphics engine.
 *
 * Lifecycle: catalogue loads on create and on every resume, package
 * broadcasts are collected only while started, HOME re-delivery arrives
 * through onNewIntent, and all state survives process death through the
 * DataStore cache and preferences.
 */
class MainActivity : Activity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var packageJob: Job? = null
    private lateinit var listView: ListView
    private lateinit var statusView: TextView
    private var apps: List<DiscoveredApp> = emptyList()

    private val app: NuviaApplication get() = application as NuviaApplication

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        statusView = TextView(this).apply {
            gravity = Gravity.CENTER
            text = getString(R.string.catalog_loading)
        }
        listView = ListView(this).apply {
            setOnItemClickListener { _, _, position, _ -> launchAt(position) }
            setOnItemLongClickListener { _, _, position, _ -> toggleFavourite(position); true }
        }
        setContentView(listView)
        refresh()
    }

    override fun onStart() {
        super.onStart()
        packageJob = scope.launch {
            packageChanges().collectLatest { refresh() }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onStop() {
        packageJob?.cancel()
        packageJob = null
        super.onStop()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // HOME pressed while already foreground: back to the top, refresh.
        if (intent.hasCategory(Intent.CATEGORY_HOME)) {
            listView.setSelection(0)
            refresh()
        }
    }

    @Deprecated("Launcher back stays on the launcher")
    override fun onBackPressed() {
        // A launcher does not exit on back; the system keeps it as HOME.
        listView.setSelection(0)
    }

    private fun refresh() {
        scope.launch {
            // Offline first: show the persisted catalogue immediately.
            val cached = withContext(Dispatchers.IO) { app.catalogCache.load() }
            if (cached.isNotEmpty() && apps.isEmpty()) show(cached)
            when (val snapshot = app.catalog.snapshotWithCache(app.catalogCache)) {
                is CatalogSnapshot.Ready -> {
                    val discovered = app.catalog.discovered().getOrDefault(emptyList())
                    show(discovered.ifEmpty {
                        snapshot.apps.map { DiscoveredApp(it.id, it.label, isTvApp = false) }
                    })
                }
                is CatalogSnapshot.Unavailable -> {
                    if (apps.isEmpty()) showStatus(getString(R.string.catalog_unavailable))
                }
                CatalogSnapshot.Loading -> Unit
            }
            val capabilities = platformCapabilities()
            if (!capabilities.homeRoleHeld && capabilities.homeRoleAvailable) {
                // Informational only here; the settings flow asks the system.
            }
        }
    }

    private fun show(discovered: List<DiscoveredApp>) {
        apps = discovered
        if (discovered.isEmpty()) {
            showStatus(getString(R.string.catalog_empty))
            return
        }
        if (listView.parent == null) setContentView(listView)
        listView.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_list_item_1,
            discovered.map { if (it.isTvApp) it.label else "${it.label}  (mobile)" },
        )
        listView.requestFocus()
    }

    private fun showStatus(message: String) {
        statusView.text = message
        if (statusView.parent == null) setContentView(statusView)
    }

    private fun launchAt(position: Int) {
        val target = apps.getOrNull(position) ?: return
        scope.launch {
            when (AndroidAppLauncher(this@MainActivity).launch(target.id)) {
                LaunchResult.Started -> app.preferences.recordLaunch(target.id)
                LaunchResult.NotFound -> {
                    Toast.makeText(this@MainActivity, R.string.launch_failed, Toast.LENGTH_SHORT).show()
                    refresh()
                }
                LaunchResult.Denied, LaunchResult.Unavailable ->
                    Toast.makeText(this@MainActivity, R.string.launch_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun toggleFavourite(position: Int) {
        val target = apps.getOrNull(position) ?: return
        scope.launch {
            val prefs = app.preferences.preferences.first()
            app.preferences.setFavourite(target.id, target.id !in prefs.favourites)
        }
    }
}
