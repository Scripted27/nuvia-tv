package io.nuvia.tv.feature.apps

import io.nuvia.design.core.EngineAdvancedFocusTokens
import io.nuvia.design.core.EngineFocusTokens
import io.nuvia.design.core.EngineRenderProfileTokens
import io.nuvia.design.core.RenderCapabilities
import io.nuvia.design.core.resolve
import io.nuvia.tv.model.CatalogFailure
import io.nuvia.tv.model.CatalogSnapshot
import io.nuvia.tv.model.LauncherApp
import java.text.Collator
import java.util.Locale

sealed interface AppsUiState {
    data object Loading : AppsUiState
    data object Empty : AppsUiState
    data class Unavailable(val failure: CatalogFailure) : AppsUiState
    data class Error(val message: String) : AppsUiState
    data class Ready(
        val apps: List<LauncherApp>,
        val favoriteKeys: Set<String>,
        /**
         * Clés (package/activité) des entrées TV découvertes par la
         * plateforme et transmises par l'hôte. `null` = non fourni :
         * l'écran n'affirme rien. Jamais reconstruit côté interface.
         */
        val tvAppKeys: Set<String>? = null,
    ) : AppsUiState
}

fun LauncherApp.stableKey(): String = id.packageName + "/" + id.activityName

fun resolveAppsState(
    snapshot: CatalogSnapshot,
    favoriteKeys: Set<String>,
    locale: Locale = Locale.getDefault(),
    tvAppKeys: Set<String>? = null,
): AppsUiState = when (snapshot) {
    CatalogSnapshot.Loading -> AppsUiState.Loading
    is CatalogSnapshot.Unavailable -> AppsUiState.Unavailable(snapshot.reason)
    is CatalogSnapshot.Ready -> {
        if (snapshot.apps.isEmpty()) {
            AppsUiState.Empty
        } else {
            val collator = Collator.getInstance(locale)
            val sorted = snapshot.apps
                .distinctBy { it.stableKey() }
                .sortedWith(compareBy(collator) { it.label })
            val presentKeys = sorted.map { it.stableKey() }.toSet()
            AppsUiState.Ready(
                apps = sorted,
                favoriteKeys = favoriteKeys.intersect(presentKeys),
                tvAppKeys = tvAppKeys?.intersect(presentKeys),
            )
        }
    }
}

/** Bascule favori pure ; la persistance appartient au contrat métier, pas à l'écran. */
fun toggleFavorite(favoriteKeys: Set<String>, key: String): Set<String> =
    if (key in favoriteKeys) favoriteKeys - key else favoriteKeys + key

enum class GridDirection { LEFT, RIGHT, UP, DOWN }

/**
 * Déplacement D-pad déterministe dans une grille à [columns] colonnes.
 * Aucun bouclage : un bord laisse le focus en place, jamais de piège ni de saut.
 */
fun moveGridFocus(index: Int, itemCount: Int, columns: Int, direction: GridDirection): Int {
    require(columns > 0)
    if (itemCount <= 0) return 0
    val current = index.coerceIn(0, itemCount - 1)
    val column = current % columns
    return when (direction) {
        GridDirection.LEFT -> if (column == 0) current else current - 1
        GridDirection.RIGHT -> if (column == columns - 1 || current == itemCount - 1) current else current + 1
        GridDirection.UP -> if (current - columns < 0) current else current - columns
        GridDirection.DOWN -> if (current + columns >= itemCount) current else current + columns
    }
}

fun restoreAppsFocusIndex(itemKeys: List<String>, rememberedKey: String?, rememberedIndex: Int): Int? {
    if (itemKeys.isEmpty()) return null
    val exact = itemKeys.indexOf(rememberedKey)
    return if (exact >= 0) exact else rememberedIndex.coerceIn(0, itemKeys.lastIndex)
}

/** Colonnes selon largeur logique : 720p, 1080p et 4K partagent la même règle. */
fun appsColumnsForWidthDp(widthDp: Int): Int = when {
    widthDp < 720 -> 3
    widthDp < 960 -> 4
    widthDp < 1600 -> 6
    else -> 8
}

/** Libellé de type d'entrée, seulement si la plateforme l'a réellement fourni. */
fun appsAppKindLabel(key: String, tvAppKeys: Set<String>?): String? = when {
    tvAppKeys == null -> null
    key in tvAppKeys -> "Application TV"
    else -> "Sans entrée TV"
}

/** Demandeur unique du focus initial des applications (NUV-AMA-004). */
enum class AppsInitialFocusTarget { NONE, GRID, STATE_ACTION }

/**
 * Arbitrage : grille prête avec éléments -> première carte restaurée ;
 * chargement/erreur/vide/indisponible -> action d'état (Retour),
 * jamais un écran sans cible D-pad.
 */
fun appsInitialFocusTarget(
    state: AppsUiState,
    requestInitialFocus: Boolean = true,
    hasStateAction: Boolean = true,
): AppsInitialFocusTarget = when {
    !requestInitialFocus -> AppsInitialFocusTarget.NONE
    state is AppsUiState.Ready && state.apps.isNotEmpty() ->
        AppsInitialFocusTarget.GRID
    // Sans action d'état réelle (onBack absent), aucun demandeur :
    // jamais de focus initial sur un bouton mort (NUV-AMA-008).
    !hasStateAction -> AppsInitialFocusTarget.NONE
    else -> AppsInitialFocusTarget.STATE_ACTION
}

/**
 * MUSE-DEV-001 qualification : garde Retour/Échap comptant les
 * touches physiques maintenues. Une clé unique ne suffit pas :
 * relâcher Retour pendant qu'Échap reste maintenue réarmait la
 * garde et la répétition d'Échap redéclenchait l'action. Ici,
 * l'action ne part qu'au premier appui de l'ensemble {Retour,
 * Échap} et la garde ne se réarme qu'après relâchement de toutes
 * les touches, ou [reset] après perte du focus (KeyUp perdu).
 * Dupliquée par module feature faute de module partagé
 * (MUSE-DEV-010, ADR-001 non arbitré).
 */
class BackKeyGuard {
    private val held = mutableSetOf<String>()

    /** Vrai seulement pour le premier appui de l'ensemble. */
    fun onKeyDown(key: String): Boolean {
        val first = held.isEmpty()
        held.add(key)
        return first
    }

    fun onKeyUp(key: String) {
        held.remove(key)
    }

    /** Réarmement après perte du focus / KeyUp perdu. */
    fun reset() {
        held.clear()
    }
}

/**
 * Anti-répétition télécommande : Back/Menu maintenu ne déclenche
 * qu'une fois jusqu'au relâchement. Équivalent pur de
 * `repeatCount == 0`, sans type Android.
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

/**
 * Pont focus premium (lot C) : profil explicite de l'hôte résolu
 * contre les capacités, puis converti par le pont moteur
 * `toEngineFocusTokens` — pas de second système de focus, les
 * cartes gardent leur focus propre (aucun EngineFocusFrame autour
 * d'EngineCard). Sans profil explicite, les tokens hôte inchangés.
 */
fun appsPremiumFocusTokens(
    renderProfile: EngineRenderProfileTokens?,
    capabilities: RenderCapabilities,
    fallback: EngineFocusTokens,
): EngineFocusTokens = renderProfile
    ?.resolve(capabilities)
    ?.focus
    ?.toEngineFocusTokens()
    ?: fallback

/** Halo effectif pour la marge de grille (cartes de bord non rognées). */
fun appsPremiumHaloWidthDp(
    renderProfile: EngineRenderProfileTokens?,
    capabilities: RenderCapabilities,
): Float = renderProfile?.resolve(capabilities)?.focus?.haloWidthDp
    ?: EngineAdvancedFocusTokens().haloWidthDp

fun appsGridContentPaddingDp(currentDp: Int, haloWidthDp: Float): Int =
    maxOf(currentDp, kotlin.math.ceil(haloWidthDp).toInt())
