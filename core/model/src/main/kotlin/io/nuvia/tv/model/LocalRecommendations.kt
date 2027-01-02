package io.nuvia.tv.model

/** An explanation, not a prediction or remote profile. */
enum class LocalSuggestionReason { LAST_OPENED }
data class LocalSuggestion(val app: LauncherApp, val reason: LocalSuggestionReason)

object LocalRecommendations {
    /** Opt-in only, no stale/unknown catalogue recommendation and no activity history collection. */
    fun suggest(enabled: Boolean, apps: List<LauncherApp>, lastOpened: AppId?, stale: Boolean): LocalSuggestion? {
        if (!enabled || stale || lastOpened == null) return null
        val app = apps.firstOrNull { it.id == lastOpened } ?: return null
        return LocalSuggestion(app, LocalSuggestionReason.LAST_OPENED)
    }
}
