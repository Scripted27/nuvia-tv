package io.nuvia.tv.feature.home

import io.nuvia.design.core.EngineBackdropKind
import io.nuvia.design.core.EngineBackdropTokens
import io.nuvia.tv.model.CatalogFailure
import io.nuvia.tv.model.CatalogSnapshot
import io.nuvia.tv.model.DeviceCapabilities
import io.nuvia.tv.model.LauncherApp

/** États d'accueil indépendants des services Android (NUV-AMA-001). */
sealed interface HomeUiState {
    data object Loading : HomeUiState
    data object Empty : HomeUiState
    data class Unavailable(val failure: CatalogFailure) : HomeUiState
    data class Error(val message: String) : HomeUiState
    data class Ready(
        val favorites: List<LauncherApp>,
        val appCount: Int,
        /**
         * Clés (package/activité) des entrées TV, telles que découvertes par
         * la plateforme et transmises par l'hôte. `null` = information non
         * fournie : l'écran n'affirme alors rien sur le type d'entrée.
         * Jamais reconstruit côté interface.
         */
        val tvAppKeys: Set<String>? = null,
    ) : HomeUiState
}

/**
 * Résout l'accueil depuis le contrat métier existant.
 * Un échec catalogue n'est jamais assimilé à un catalogue vide.
 */
fun resolveHomeState(
    snapshot: CatalogSnapshot,
    favoriteIds: Set<String>,
    tvAppKeys: Set<String>? = null,
): HomeUiState = when (snapshot) {
    CatalogSnapshot.Loading -> HomeUiState.Loading
    is CatalogSnapshot.Unavailable -> HomeUiState.Unavailable(snapshot.reason)
    is CatalogSnapshot.Ready -> {
        if (snapshot.apps.isEmpty()) {
            HomeUiState.Empty
        } else {
            val byKey = snapshot.apps.associateBy { it.id.packageName + "/" + it.id.activityName }
            // Ordre des favoris = ordre d'insertion de l'ensemble fourni par l'appelant.
            val favorites = favoriteIds.mapNotNull { byKey[it] }
            HomeUiState.Ready(
                favorites = favorites,
                appCount = snapshot.apps.size,
                tvAppKeys = tvAppKeys?.intersect(byKey.keys),
            )
        }
    }
}

fun LauncherApp.stableKey(): String = id.packageName + "/" + id.activityName

/**
 * Restauration de focus déterministe : élément mémorisé s'il existe encore,
 * sinon voisin qui a pris sa place, sinon premier, sinon aucun.
 */
fun restoreFocusIndex(
    itemKeys: List<String>,
    rememberedKey: String?,
    rememberedIndex: Int,
): Int? {
    if (itemKeys.isEmpty()) return null
    val exact = itemKeys.indexOf(rememberedKey)
    if (exact >= 0) return exact
    return rememberedIndex.coerceIn(0, itemKeys.lastIndex)
}

/** Adaptation 720p / 1080p / 4K exprimée en dp logiques, sans supposer un appareil. */
data class HomeLayout(val horizontalMarginDp: Int, val favoriteTileWidthDp: Int, val heroHeightFraction: Float)

fun homeLayoutForWidthDp(widthDp: Int): HomeLayout =
    homeLayoutForWidthDp(widthDp, fontScale = 1f)

/**
 * Polices personnalisées (NUV-AMA-005 lot B) : à grande échelle de
 * police, tuiles élargies pour les libellés longs et marge réduite
 * pour garder le contenu dans le champ, sans plafond arbitraire.
 */
fun homeLayoutForWidthDp(widthDp: Int, fontScale: Float): HomeLayout {
    val base = when {
    // Tuiles assez larges pour le sous-titre de type d'entrée
    // (« Sans entrée TV ») sans troncature à une ligne (NUV-AMA-004).
    widthDp < 960 -> HomeLayout(horizontalMarginDp = 32, favoriteTileWidthDp = 188, heroHeightFraction = 0.52f)
    widthDp < 1600 -> HomeLayout(horizontalMarginDp = 48, favoriteTileWidthDp = 220, heroHeightFraction = 0.56f)
    else -> HomeLayout(horizontalMarginDp = 64, favoriteTileWidthDp = 256, heroHeightFraction = 0.60f)
    }
    if (fontScale <= 1.15f) return base
    val tile = (base.favoriteTileWidthDp * fontScale).toInt()
        .coerceAtMost(widthDp.coerceAtLeast(base.favoriteTileWidthDp))
    return base.copy(
        horizontalMarginDp = (base.horizontalMarginDp - 8).coerceAtLeast(24),
        favoriteTileWidthDp = tile,
    )
}

/**
 * Hauteur du héros bornée en dp (NUV-AMA-004) : l'accueil défile, le
 * héros ne prend donc plus une fraction de la hauteur totale — sur un
 * viewport de 540 dp, favoris et Live restent atteignables au D-pad
 * par défilement, héros compris entre [HOME_HERO_MIN_HEIGHT_DP] et
 * [HOME_HERO_MAX_HEIGHT_DP].
 */
const val HOME_HERO_MIN_HEIGHT_DP: Int = 200
const val HOME_HERO_MAX_HEIGHT_DP: Int = 480

fun homeHeroHeightDp(viewportHeightDp: Int, heroHeightFraction: Float): Int {
    if (viewportHeightDp <= 0) return HOME_HERO_MIN_HEIGHT_DP
    // Viewport bas (540 dp logiques) : héros plafonné pour que
    // l'en-tête et le début des favoris restent dans le champ.
    val cap = if (viewportHeightDp <= 540) 280 else HOME_HERO_MAX_HEIGHT_DP
    return (viewportHeightDp * heroHeightFraction).toInt()
        .coerceIn(HOME_HERO_MIN_HEIGHT_DP, cap)
}

/** Demandeur unique du focus initial de l'accueil (NUV-AMA-004). */
enum class HomeInitialFocusTarget { NONE, HEADER, FAVORITES, STATE_ACTION }

/**
 * Arbitrage du focus initial : exactement un demandeur, jamais deux.
 * Favoris focalisables d'abord ; sinon, en chargement/erreur/
 * indisponible/vide, l'action de l'état (Retour) ; sinon l'en-tête.
 * La section Live composée par l'hôte ne demande rien par défaut
 * (`LiveSection.requestInitialFocus = false`).
 */
fun homeInitialFocusTarget(
    state: HomeUiState,
    requestInitialFocus: Boolean = true,
    hasStateAction: Boolean = true,
): HomeInitialFocusTarget = when {
    !requestInitialFocus -> HomeInitialFocusTarget.NONE
    state is HomeUiState.Ready && state.favorites.isNotEmpty() ->
        HomeInitialFocusTarget.FAVORITES
    state is HomeUiState.Ready -> HomeInitialFocusTarget.HEADER
    // Sans action d'état réelle (onBack absent), le focus initial
    // va à l'en-tête, jamais sur un bouton mort (NUV-AMA-008, M2).
    !hasStateAction -> HomeInitialFocusTarget.HEADER
    else -> HomeInitialFocusTarget.STATE_ACTION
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
 * Anti-répétition télécommande : un appui maintenu (Back/Menu) ne
 * déclenche l'action qu'une fois, jusqu'au relâchement de la touche.
 * Équivalent pur du filtrage `repeatCount == 0`, sans type Android.
 */
class RemoteKeyRepeatGuard {
    private val pressed = mutableSetOf<String>()

    /** Vrai seulement pour le premier appui de [key]. */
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

/** Libellé de type d'entrée, seulement si la plateforme l'a réellement fourni. */
fun homeAppKindLabel(key: String, tvAppKeys: Set<String>?): String? = when {
    tvAppKeys == null -> null
    key in tvAppKeys -> "Application TV"
    else -> "Sans entrée TV"
}

/** Sections de l'accueil adaptatif (NUV-AMA-003). */
enum class HomeSection { HERO, LIVE, FAVORITES }

/**
 * Architecture d'accueil adaptative : la section Live n'existe que si
 * une source réelle utilisable est prouvée par les capacités
 * (`showLive`). Sur MiBox sans source, elle est totalement absente,
 * sans trou ni arrêt D-pad. Sans capacités fournies, accueil actuel.
 */
fun homeSections(capabilities: DeviceCapabilities): List<HomeSection> =
    if (capabilities.showLive) {
        listOf(HomeSection.HERO, HomeSection.LIVE, HomeSection.FAVORITES)
    } else {
        listOf(HomeSection.HERO, HomeSection.FAVORITES)
    }

/**
 * Voisin stable quand la section Live disparaît pendant la navigation
 * (capacité retirée) : le focus revient aux favoris, jamais perdu.
 * `null` si Live n'a pas disparu.
 */
fun homeFocusNeighborAfterLiveGone(
    previous: List<HomeSection>,
    current: List<HomeSection>,
): HomeSection? =
    if (HomeSection.LIVE in previous && HomeSection.LIVE !in current) {
        HomeSection.FAVORITES
    } else {
        null
    }

/**
 * Backdrop d'accueil honnête (NUV-AMA-004 lot C) : dégradé moteur
 * par défaut, contenu hôte seulement si le slot est réellement
 * fourni. La feature ne charge aucun média.
 */
fun homeBackdropTokens(
    base: EngineBackdropTokens,
    hostContentPresent: Boolean,
): EngineBackdropTokens = when {
    hostContentPresent -> base.copy(kind = EngineBackdropKind.HOST_CONTENT)
    base.kind == EngineBackdropKind.HOST_CONTENT ->
        base.copy(kind = EngineBackdropKind.GRADIENT)
    else -> base
}

/**
 * Marge interne de la rangée favoris : le halo du focus avancé des
 * tuiles de bord n'est pas rogné. Ne descend jamais sous l'actuelle.
 */
fun homeRowContentPaddingDp(currentDp: Int, haloWidthDp: Float): Int =
    maxOf(currentDp, kotlin.math.ceil(haloWidthDp).toInt())

/** Cible D-pad Haut depuis les favoris (NUV-AMA-005 lot A). */
enum class HomeUpTarget { LIVE_SECTION, HEADER }

/**
 * Haut depuis un favori : la section Live si elle est réellement
 * affichée, sinon l'en-tête (Applications/Réglages). Jamais le héros
 * (non focalisable) ni le vide au-dessus de la rangée défilée.
 */
fun homeUpTargetFromFavorites(liveVisible: Boolean): HomeUpTarget =
    if (liveVisible) HomeUpTarget.LIVE_SECTION else HomeUpTarget.HEADER

/**
 * Index de restauration après suppression de l'élément focalisé
 * (dernier favori retiré ou désinstallé pendant la navigation) :
 * le voisin qui a pris sa place, sinon le nouveau dernier, sinon
 * `null` (plus aucun favori : repli en-tête chez l'appelant).
 */
fun homeFocusIndexAfterRemoval(
    keysBefore: List<String>,
    removedKey: String?,
    keysAfter: List<String>,
): Int? {
    if (keysAfter.isEmpty() || removedKey == null) return null
    if (removedKey in keysAfter) return null
    val before = keysBefore.indexOf(removedKey)
    if (before < 0) return null
    return before.coerceAtMost(keysAfter.lastIndex)
}

/**
 * Action de focus après changement de la liste des favoris
 * (NUV-AMA-006, revue architecte PR #18) : voisin si le favori
 * focalisé a disparu, en-tête si c'était le dernier, aucune si le
 * focus n'était plus dans la rangée (clé oubliée, voir
 * [shouldForgetFavoriteFocus]) — jamais de vol de focus pendant une
 * navigation ailleurs.
 */
sealed interface FavoriteRemovalFocusAction {
    data class Neighbor(val index: Int) : FavoriteRemovalFocusAction
    data object Header : FavoriteRemovalFocusAction
    data object None : FavoriteRemovalFocusAction
}

fun favoriteRemovalFocusAction(
    keysBefore: List<String>,
    focusedKey: String?,
    keysAfter: List<String>,
): FavoriteRemovalFocusAction {
    if (focusedKey == null || focusedKey in keysAfter) {
        return FavoriteRemovalFocusAction.None
    }
    if (focusedKey !in keysBefore) return FavoriteRemovalFocusAction.None
    if (keysAfter.isEmpty()) return FavoriteRemovalFocusAction.Header
    val before = keysBefore.indexOf(focusedKey)
    return FavoriteRemovalFocusAction.Neighbor(
        before.coerceAtMost(keysAfter.lastIndex),
    )
}

/**
 * Oublier la clé focalisée quand le focus quitte la rangée alors que
 * la liste est stable (navigation vers l'en-tête/Live) : une
 * suppression ultérieure de cet ancien favori ne doit pas voler le
 * focus. Si la liste a déjà changé au moment de la perte (favori
 * focalisé supprimé sous le focus), ne pas oublier : l'action de
 * restauration ([favoriteRemovalFocusAction]) doit encore s'appliquer.
 */
fun shouldForgetFavoriteFocus(
    rowHasFocus: Boolean,
    keysBefore: List<String>,
    keysNow: List<String>,
): Boolean = !rowHasFocus && keysBefore == keysNow

/**
 * Repli en-tête quand le dernier favori disparaît (la rangée quitte
 * alors la composition, son effet interne ne peut pas restaurer) :
 * seulement si le focus était dans la rangée pour la liste
 * d'avant suppression. [focusLeftRowAtKeys] = liste en vigueur au
 * moment où la perte de focus de la rangée a été observée ;
 * égale à [keysBefore] = l'utilisateur naviguait déjà ailleurs,
 * aucun vol de focus. Différente (perte observée après suppression)
 * ou `null` avec rangée déjà focalisée = suppression sous le focus.
 */
fun shouldFallbackToHeaderAfterLastFavoriteRemoved(
    keysBefore: List<String>,
    keysAfter: List<String>,
    rowWasFocused: Boolean,
    focusLeftRowAtKeys: List<String>?,
): Boolean =
    keysBefore.isNotEmpty() &&
        keysAfter.isEmpty() &&
        rowWasFocused &&
        focusLeftRowAtKeys != keysBefore
