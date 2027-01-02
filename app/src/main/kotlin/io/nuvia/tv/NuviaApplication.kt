package io.nuvia.tv

import android.app.Application
import io.nuvia.tv.platform.diagnostics.AndroidLogcatProvider
import io.nuvia.tv.platform.provisioning.DataStoreConsentStore
import io.nuvia.tv.platform.AndroidAppCatalog
import io.nuvia.tv.platform.CatalogCache
import io.nuvia.tv.platform.LauncherPreferencesRepository

/**
 * Manual dependency wiring, no framework. The design engine is not wired
 * here: it will enter through design:bridge under the integrator, and this
 * host must keep starting without it.
 */
class NuviaApplication : Application() {

    lateinit var catalog: AndroidAppCatalog
        private set
    lateinit var catalogCache: CatalogCache
        private set
    lateinit var preferences: LauncherPreferencesRepository
        private set

    lateinit var diagnosticLogcat: AndroidLogcatProvider
        private set
    lateinit var consentStore: DataStoreConsentStore
        private set

    override fun onCreate() {
        super.onCreate()
        catalog = AndroidAppCatalog(this)
        catalogCache = CatalogCache(this)
        preferences = LauncherPreferencesRepository(this)
        diagnosticLogcat = AndroidLogcatProvider(this)
        consentStore = DataStoreConsentStore.fromContext(this)
    }
}
