package io.nuvia.tv.model

/** Identity scoped to the current Android user; no Android dependency. */
data class AppId(val packageName: String, val activityName: String) {
    init {
        require(packageName.isNotBlank())
        require(activityName.isNotBlank())
    }
}

data class LauncherApp(val id: AppId, val label: String)

sealed interface CatalogSnapshot {
    data object Loading : CatalogSnapshot
    data class Ready(val apps: List<LauncherApp>) : CatalogSnapshot
    data class Unavailable(val reason: CatalogFailure) : CatalogSnapshot
}

enum class CatalogFailure { ACCESS_DENIED, PLATFORM_UNAVAILABLE }

sealed interface LaunchResult {
    data object Started : LaunchResult
    data object NotFound : LaunchResult
    data object Denied : LaunchResult
    data object Unavailable : LaunchResult
}

interface AppLauncher {
    suspend fun launch(id: AppId): LaunchResult
}

interface AppCatalog {
    suspend fun snapshot(): CatalogSnapshot
}
