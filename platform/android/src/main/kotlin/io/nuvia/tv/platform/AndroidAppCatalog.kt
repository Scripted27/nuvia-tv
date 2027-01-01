package io.nuvia.tv.platform

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.drawable.Drawable
import android.os.Build
import io.nuvia.tv.model.AppCatalog
import io.nuvia.tv.model.AppId
import io.nuvia.tv.model.CatalogFailure
import io.nuvia.tv.model.CatalogSnapshot
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Discovers installed launchable applications through public PackageManager
 * APIs only. Visibility is targeted by the <queries> declarations in this
 * module's manifest: MAIN/LEANBACK_LAUNCHER first, MAIN/LAUNCHER as a
 * fallback so a box without TV entry points still yields a usable catalogue.
 * No QUERY_ALL_PACKAGES, no hidden API, current user only.
 *
 * A failure is reported as [CatalogSnapshot.Unavailable], never disguised
 * as an empty catalogue. An empty [CatalogSnapshot.Ready] means the query
 * succeeded and nothing launchable was visible.
 */
class AndroidAppCatalog(
    context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : AppCatalog {

    private val appContext: Context = context.applicationContext
    private val packageManager: PackageManager get() = appContext.packageManager

    /** Rich snapshot including the TV/phone distinction. */
    suspend fun discovered(): Result<List<DiscoveredApp>> = withContext(ioDispatcher) {
        // Cancellation must propagate: runCatching would swallow it and let
        // a superseded refresh apply its stale catalogue (NUV-NOI-003).
        try {
            val tv = query(Intent.CATEGORY_LEANBACK_LAUNCHER, isTvApp = true)
            val phone = query(Intent.CATEGORY_LAUNCHER, isTvApp = false)
            Result.success(dedupeDiscovered(tv + phone))
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    override suspend fun snapshot(): CatalogSnapshot =
        discovered().fold(
            onSuccess = { apps -> CatalogSnapshot.Ready(apps.map { it.toLauncherApp() }) },
            onFailure = { error ->
                CatalogSnapshot.Unavailable(
                    if (error is SecurityException) CatalogFailure.ACCESS_DENIED
                    else CatalogFailure.PLATFORM_UNAVAILABLE,
                )
            },
        )

    /**
     * Offline-first snapshot: a successful query refreshes [cache]; a failed
     * query falls back to the last persisted catalogue so the launcher stays
     * usable, and only reports Unavailable when nothing was ever cached.
     */
    suspend fun snapshotWithCache(cache: CatalogCache): CatalogSnapshot {
        val fresh = discovered()
        return fresh.fold(
            onSuccess = { apps ->
                cache.store(apps)
                CatalogSnapshot.Ready(apps.map { it.toLauncherApp() })
            },
            onFailure = {
                val cached = cache.load()
                if (cached.isNotEmpty()) {
                    CatalogSnapshot.Ready(cached.map { it.toLauncherApp() })
                } else {
                    snapshot()
                }
            },
        )
    }

    /**
     * Rich offline-first snapshot: same contract as [snapshotWithCache] but
     * keeps [DiscoveredApp.isTvApp], so no consumer has to reconstruct it.
     * Returns null only when discovery failed and nothing was ever cached.
     */
    suspend fun discoveredWithCache(cache: CatalogCache): List<DiscoveredApp>? {
        val fresh = discovered()
        return fresh.fold(
            onSuccess = { apps -> cache.store(apps); apps },
            onFailure = { cache.load().takeIf { it.isNotEmpty() } },
        )
    }

    /** Icon for one entry point, or null when the package vanished meanwhile. */
    suspend fun loadIcon(id: AppId): Drawable? = withContext(ioDispatcher) {
        try {
            val component =
                android.content.ComponentName(id.packageName, id.activityName)
            val info = if (Build.VERSION.SDK_INT >= 33) {
                packageManager.getActivityInfo(
                    component,
                    PackageManager.ComponentInfoFlags.of(0),
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.getActivityInfo(component, 0)
            }
            info.loadIcon(packageManager)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            // Icon vanished or unreadable: no icon, never a crash
            // and never a fake catalogue failure.
            null
        }
    }

    private fun query(category: String, isTvApp: Boolean): List<DiscoveredApp> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(category)
        val resolved: List<ResolveInfo> = if (Build.VERSION.SDK_INT >= 33) {
            packageManager.queryIntentActivities(
                intent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong()),
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL)
        }
        return resolved.mapNotNull { info ->
            val activity = info.activityInfo ?: return@mapNotNull null
            val packageName = activity.packageName ?: return@mapNotNull null
            val activityName = activity.name ?: return@mapNotNull null
            // The launcher never lists itself.
            if (packageName == appContext.packageName) return@mapNotNull null
            // One broken label must not fail the whole catalogue
            // (NUV-NOI-011): fall back to the package name.
            val label = runCatching {
                info.loadLabel(packageManager).toString()
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: packageName
            DiscoveredApp(
                id = AppId(packageName = packageName, activityName = activityName),
                label = label,
                isTvApp = isTvApp,
            )
        }
    }
}
