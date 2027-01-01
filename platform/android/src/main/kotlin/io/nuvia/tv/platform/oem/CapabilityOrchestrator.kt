package io.nuvia.tv.platform.oem

import java.util.concurrent.atomic.AtomicLong

/**
 * NUV-NOI-009 — dynamic capability orchestration.
 *
 * Single source of truth stays the PR11/12 matrix
 * ([oemCapabilityMatrix] + [OemCapabilityState]); this class only
 * decides *when* to re-probe and *how* a probe result is applied.
 * It never invents a capability, a grant, or an absence:
 *
 * - a revoked/lost capability disappears from the effective set in
 *   the very snapshot that observes it (no cached grant);
 * - a source marked disconnected is never restored by a later probe
 *   alone — only an explicit reconnection event clears the mark,
 *   so a stale inventory cannot resurrect a disconnected HDMI/tuner;
 * - a capability that appears (new API surface, new device, grant)
 *   is reported in the next snapshot, no reinstall needed;
 * - a transient probe failure keeps the last authoritative states
 *   and flags the snapshot stale — an error is never a false
 *   absence and never an empty inventory;
 * - concurrent refreshes are generation-gated: only the latest
 *   trigger's probe may apply, stale results apply nothing.
 *
 * Snapshots are stable for Amande: states sorted by id, immutable
 * copies, monotonic sequence. Authorization changes (everything
 * that is not a NONE row) are exposed separately for Lumo.
 * Pistache consumes [CapabilityOrchestrationSnapshot.effectiveIds]
 * only; rendering never re-probes.
 */
enum class CapabilityTrigger {
    STARTUP,
    HOME_RETURN,
    SETTINGS_RETURN,
    ROLE_CHANGED,
    PACKAGE_INSTALLED,
    PACKAGE_REMOVED,
    PACKAGE_CHANGED,
    DEVICE_SLEEP,
    DEVICE_WAKE,
    PERIPHERAL_CONNECTED,
    PERIPHERAL_DISCONNECTED,
    SOURCE_CONNECTED,
    SOURCE_DISCONNECTED,
    MANUAL,
}

enum class SnapshotFreshness { FRESH, STALE_PROBE_ERROR, NO_AUTHORITATIVE_SNAPSHOT }

data class CapabilityOrchestrationSnapshot(
    val sequence: Long,
    val trigger: CapabilityTrigger,
    val freshness: SnapshotFreshness,
    /** Sorted by capability id; empty only before any successful probe. */
    val states: List<OemCapabilityState>,
    val changes: List<OemCapabilityChange>,
    /** Probe failure reason when [freshness] is not FRESH. */
    val probeError: String? = null,
) {
    val effectiveIds: Set<String> get() = effectiveCapabilityIds(states)
    /** Stable presentation rows for Amande (sorted, no Android types). */
    val uiRows: List<OemCapabilityUiRow> get() = capabilityUiRows(states)
    /** Grant/refusal/revocation changes for Lumo provisioning. */
    val authorizationChanges: List<OemCapabilityChange>
        get() {
            val byId = states.associateBy { it.capability.id }
            return changes.filter {
                byId[it.id]?.capability?.access != OemAccessClass.NONE
            }
        }
}

/** Probe contract: read the matrix states, or fail transiently. */
fun interface CapabilityProbe {
    /** May throw on transient failure; must never fabricate states. */
    fun probe(previous: List<OemCapabilityState>): List<OemCapabilityState>
}

class CapabilityOrchestrator(private val probe: CapabilityProbe) {
    private val generation = AtomicLong(0)
    private val lock = Any()
    private var sequence = 0L
    private var authoritative: List<OemCapabilityState> = emptyList()
    private var hasAuthoritative = false
    private val disconnectedSources = mutableSetOf<String>()

    /** Mark a physical source disconnected; probes cannot restore it. */
    fun markSourceDisconnected(capabilityId: String) {
        synchronized(lock) { disconnectedSources += capabilityId }
    }

    /** Explicit reconnection event: the only way back for a source. */
    fun markSourceConnected(capabilityId: String) {
        synchronized(lock) { disconnectedSources -= capabilityId }
    }

    fun disconnectedSourceIds(): Set<String> =
        synchronized(lock) { disconnectedSources.toSet() }

    fun currentStates(): List<OemCapabilityState> =
        synchronized(lock) { authoritative }

    /**
     * Re-probe and apply. Concurrent callers race on a generation
     * token: a probe that finishes after a newer trigger arrived is
     * discarded and re-run against the newest previous states, so
     * the returned snapshot always reflects the latest trigger and
     * no stale result overwrites a fresher one.
     */
    fun refresh(trigger: CapabilityTrigger): CapabilityOrchestrationSnapshot {
        while (true) {
            val token = generation.incrementAndGet()
            val previous = synchronized(lock) { authoritative }
            val probed = try {
                Result.success(probe.probe(previous))
            } catch (e: Exception) {
                Result.failure(e)
            }
            synchronized(lock) {
                if (token != generation.get()) {
                    // A newer trigger arrived while probing: discard.
                    return@synchronized null
                }
                sequence += 1
                return probed.fold(
                    onSuccess = { raw ->
                        val applied = applyDisconnectedGuard(raw)
                            .sortedBy { it.capability.id }
                        val changes = diffCapabilityStates(authoritative, applied)
                        authoritative = applied
                        hasAuthoritative = true
                        CapabilityOrchestrationSnapshot(
                            sequence, trigger, SnapshotFreshness.FRESH,
                            applied, changes,
                        )
                    },
                    onFailure = { e ->
                        // Transient error: keep last authoritative
                        // states, flag stale, report no change —
                        // never a false absence, never empty.
                        CapabilityOrchestrationSnapshot(
                            sequence, trigger,
                            if (hasAuthoritative) {
                                SnapshotFreshness.STALE_PROBE_ERROR
                            } else {
                                SnapshotFreshness.NO_AUTHORITATIVE_SNAPSHOT
                            },
                            authoritative, emptyList(),
                            probeError = e.message ?: e.javaClass.simpleName,
                        )
                    },
                )
            } ?: continue
        }
    }

    private fun applyDisconnectedGuard(
        states: List<OemCapabilityState>,
    ): List<OemCapabilityState> {
        if (disconnectedSources.isEmpty()) return states
        return states.map { state ->
            if (state.capability.id in disconnectedSources &&
                state.state == OemGrantState.GRANTED
            ) {
                state.copy(
                    state = OemGrantState.UNAVAILABLE,
                    evidence = "source disconnected; probe grant not " +
                        "restored without reconnection event",
                )
            } else {
                state
            }
        }
    }
}
