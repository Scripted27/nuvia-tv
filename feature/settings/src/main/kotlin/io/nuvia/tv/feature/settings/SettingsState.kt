package io.nuvia.tv.feature.settings

/** Entrées de réglages préparées ; chaque action réelle reste fournie par l'appelant. */
enum class SettingsEntry(val id: String, val label: String) {
    APPEARANCE("appearance", "Apparence"),
    FAVORITES("favorites", "Favoris"),
    UPDATE("update", "Mise à jour"),
    ABOUT("about", "À propos"),
}

/**
 * État visuel de mise à jour, prêt à raccorder à l'écran développé par Diagnostics.
 * Aucune vérification réseau, aucun téléchargement et aucune installation ici.
 */
sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data object UpToDate : UpdateUiState
    data class Available(val versionLabel: String, val notes: String?) : UpdateUiState
    data class Downloading(val progressFraction: Float?) : UpdateUiState {
        init { require(progressFraction == null || progressFraction in 0f..1f) }
    }
    data class ReadyToInstall(val versionLabel: String) : UpdateUiState
    data class Error(val message: String) : UpdateUiState
    data class Unavailable(val reason: String) : UpdateUiState
}

fun restoreSettingsFocusIndex(entries: List<SettingsEntry>, rememberedId: String?): Int? {
    if (entries.isEmpty()) return null
    val exact = entries.indexOfFirst { it.id == rememberedId }
    return if (exact >= 0) exact else 0
}

fun settingsColumnsForWidthDp(widthDp: Int): Int = when {
    widthDp < 960 -> 1
    widthDp < 1600 -> 2
    else -> 2
}

/**
 * Anti-répétition télécommande : Back maintenu ne déclenche qu'une
 * fois jusqu'au relâchement. Équivalent pur de `repeatCount == 0`,
 * sans type Android (NUV-AMA-004).
 */
class RemoteKeyRepeatGuard {
    private val pressed = mutableSetOf<String>()

    fun onKeyDown(key: String): Boolean = pressed.add(key)

    fun onKeyUp(key: String) {
        pressed.remove(key)
    }

    /**
     * Réarmement après perte du KeyUp (lancement d'application,
     * changement de fenêtre) : sans lui, la touche resterait
     * « enfoncée » pour toujours et Back/Menu deviendraient morts.
     * À appeler quand l'écran regagne le focus.
     */
    fun reset() {
        pressed.clear()
    }
}
