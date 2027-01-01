package io.nuvia.tv.platform

/**
 * Applies one catalogue refresh result (NUV-NOI-003).
 *
 * This is the single decision point the host uses, so instrumented tests
 * exercise the real path instead of a copy of it:
 * - stale token (a newer refresh started): applies nothing at all;
 * - fresh failure (catalogue inaccessible): never interpreted as empty,
 *   no cache store and no favourites pruning;
 * - fresh success: stores the cache and prunes favourites to exactly the
 *   observed identities, both re-guarded inside their DataStore edits.
 *
 * Returns the fresh catalogue when it was applied, null otherwise; the
 * caller then keeps whatever it already shows (cache or unavailable).
 */
class CatalogueRefreshApplier(
    private val cache: CatalogCache,
    private val preferences: LauncherPreferencesRepository,
) {
    suspend fun apply(
        gate: RefreshGate,
        token: Long,
        result: Result<List<DiscoveredApp>>,
    ): List<DiscoveredApp>? {
        if (!gate.isCurrent(token)) return null
        val discovered = result.getOrNull() ?: return null
        cache.storeIfCurrent(discovered) { gate.isCurrent(token) }
        preferences.pruneFavouritesToCatalogueIfCurrent(
            discovered.map { it.id }.toSet(),
        ) { gate.isCurrent(token) }
        return discovered.takeIf { gate.isCurrent(token) }
    }
}
