package io.nuvia.tv.platform

import java.util.concurrent.atomic.AtomicLong

/**
 * Generation guard against concurrent catalogue refreshes (NUV-NOI-003).
 *
 * Every refresh calls [begin] and keeps its token. Starting a newer refresh
 * (or [invalidate], e.g. on destroy) makes every older token stale. A stale
 * refresh must apply nothing: no display update, no cache store and above
 * all no favourites pruning, because its catalogue may predate an install
 * or uninstall that a newer refresh already observed. Only the latest
 * token may apply show/store/prune.
 *
 * Pure and thread-safe so the guard is unit-testable on the JVM; callers
 * additionally cancel the previous refresh job, but cancellation alone is
 * not enough because a blocking PackageManager query cannot be interrupted
 * mid-call, so the token is re-checked at every apply point, including
 * inside the DataStore edit that persists cache/favourites.
 */
class RefreshGate {

    private val generation = AtomicLong(0L)

    /** Start a refresh; returns its token and stales every previous one. */
    fun begin(): Long = generation.incrementAndGet()

    /** True only while [token] is still the latest refresh started. */
    fun isCurrent(token: Long): Boolean = token != 0L && generation.get() == token

    /** Stale every outstanding token without starting a new refresh. */
    fun invalidate() {
        generation.incrementAndGet()
    }
}
