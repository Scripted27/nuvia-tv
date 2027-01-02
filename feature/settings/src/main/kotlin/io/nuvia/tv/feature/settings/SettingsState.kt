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

/** Destination réelle d'une entrée de base (NUV-AMA-008). */
enum class SettingsEntryTarget {
    /** Défilement interne vers la section personnalisation/apparence. */
    APPEARANCE,

    /** Défilement interne vers la section mise à jour. */
    UPDATE,

    /** Action fournie par l'hôte (navigation, information). */
    HOST,
}

/**
 * Apparence et Mise à jour vivent dans cet écran : leur entrée
 * défile jusqu'à la section au lieu de dépendre d'un hôte qui les
 * ignorait (`else -> Unit`, constat M1 AMA-007). Favoris et
 * À propos restent des actions hôte.
 */
fun settingsEntryTarget(entry: SettingsEntry): SettingsEntryTarget = when (entry) {
    SettingsEntry.APPEARANCE -> SettingsEntryTarget.APPEARANCE
    SettingsEntry.UPDATE -> SettingsEntryTarget.UPDATE
    SettingsEntry.FAVORITES, SettingsEntry.ABOUT -> SettingsEntryTarget.HOST
}

/**
 * Focus diagnostics (constat m1 AMA-007) : le bouton principal ne
 * reçoit le focus que lors d'une transition d'action alors que
 * l'utilisateur navigue déjà dans la section. Un aperçu qui
 * devient prêt pendant une navigation ailleurs ne vole pas le
 * focus ; la première apparition ne le demande pas non plus.
 */
fun shouldRequestDiagnosticsPrimaryFocus(
    sectionHasFocus: Boolean,
    previousActionKey: String?,
    actionKey: String,
): Boolean = sectionHasFocus &&
    previousActionKey != null &&
    previousActionKey != actionKey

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
 * MUSE-DEV-001 : clé de garde unique pour Retour et Échap. Les deux
 * touches déclenchent la même action ; les garder séparément
 * permettait un double déclenchement si les deux étaient maintenues.
 * Constante dupliquée par module feature faute de module partagé
 * (MUSE-DEV-010, décision architecte : settings.gradle.kts).
 */
const val BACK_GUARD_KEY: String = "back"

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
