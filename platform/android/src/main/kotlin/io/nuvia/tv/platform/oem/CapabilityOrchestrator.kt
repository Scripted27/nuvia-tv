package io.nuvia.tv.platform.oem

import java.util.concurrent.CancellationException
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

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
 * - probes are serialized: at most one probe runs at a time, so
 *   concurrent triggers can never race or loop against each other;
 * - last-known state is not a usable authorization: a stale
 *   snapshot exposes [CapabilityOrchestrationSnapshot.lastKnownEffectiveIds]
 *   for display only, while usable/effective ids are empty unless
 *   the snapshot is FRESH. Sensitive actions must re-verify at
 *   use time via [CapabilityOrchestrator.verifySensitive].
 *
 * Snapshots are stable for UI: states sorted by id, immutable
 * copies, monotonic sequence. Authorization changes (everything
 * that is not a NONE row) are exposed separately for Diagnostics.
 * Design consumes [CapabilityOrchestrationSnapshot.effectiveIds]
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
    /**
     * Real TvInput ids currently marked disconnected (NUV-NOI-010),
     * carried on every snapshot including stale ones so the host
     * can downgrade exactly those inputs (HDMI1, not HDMI2) via
     * applyDisconnectedSourceMarks. A probe failure never clears
     * a mark; only an explicit reconnection of the same id does.
     */
    val disconnectedSourceIds: Set<String> = emptySet(),
) {
    /** Last authoritative states, for display even when stale. */
    val lastKnownStates: List<OemCapabilityState> get() = states
    /** Display only when stale: never authorize an action from this. */
    val lastKnownEffectiveIds: Set<String>
        get() = effectiveCapabilityIds(states)
    /**
     * Authorizations usable right now. Empty unless FRESH: a stale
     * effective id must never drive a sensitive action.
     */
    val usableEffectiveIds: Set<String>
        get() = if (freshness == SnapshotFreshness.FRESH) {
            lastKnownEffectiveIds
        } else {
            emptySet()
        }
    /** Alias of [usableEffectiveIds] (fresh-only semantics). */
    val effectiveIds: Set<String> get() = usableEffectiveIds
    fun isUsableForSensitiveAction(capabilityId: String): Boolean =
        freshness == SnapshotFreshness.FRESH &&
            capabilityId in usableEffectiveIds &&
            states.firstOrNull { it.capability.id == capabilityId }
                ?.capability?.access != OemAccessClass.NONE
    /** Stable presentation rows for UI (sorted, no Android types). */
    val uiRows: List<OemCapabilityUiRow> get() = capabilityUiRows(states)
    /** Grant/refusal/revocation changes for Diagnostics provisioning. */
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
    private val _snapshots =
        MutableStateFlow<CapabilityOrchestrationSnapshot?>(null)

    /**
     * Latest snapshot stream (NUV-NOI-010): every refresh —
     * broadcast-driven, lifecycle, MANUAL or verifySensitive —
     * publishes here, so a manual refresh from the host propagates
     * to collectors instead of only returning to its caller.
     */
    val snapshots: StateFlow<CapabilityOrchestrationSnapshot?> =
        _snapshots.asStateFlow()

    /** Serializes whole probe+apply cycles (no concurrent probes). */
    private val probeLock = ReentrantLock()
    private val lock = Any()
    private var sequence = 0L
    private var authoritative: List<OemCapabilityState> = emptyList()
    private var hasAuthoritative = false
    private val disconnectedSources = mutableSetOf<String>()

    /**
     * Mark a physical source disconnected by its stable source id
     * (e.g. a TvInput id for HDMI1, distinct from HDMI2); probes
     * cannot restore it, and a later probe failure keeps the mark.
     * Only that exact id is affected. The last-known state is
     * downgraded immediately so display never shows it granted.
     */
    fun markSourceDisconnected(sourceId: String) {
        synchronized(lock) {
            disconnectedSources += sourceId
            authoritative = applyDisconnectedGuard(authoritative)
        }
    }

    /** Explicit reconnection event: the only way back for a source. */
    fun markSourceConnected(sourceId: String) {
        synchronized(lock) { disconnectedSources -= sourceId }
    }

    fun disconnectedSourceIds(): Set<String> =
        synchronized(lock) { disconnectedSources.toSet() }

    fun currentStates(): List<OemCapabilityState> =
        synchronized(lock) { authoritative }

    /**
     * Re-probe and apply, serialized by [probeLock]: concurrent
     * callers queue instead of probing in parallel, so no probe
     * loop can overwrite another. [CancellationException] from the
     * probe propagates untouched (never a stale snapshot).
     */
    fun refresh(trigger: CapabilityTrigger): CapabilityOrchestrationSnapshot =
        probeLock.withLock {
            val previous = synchronized(lock) { authoritative }
            val probed = try {
                Result.success(probe.probe(previous))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            val snapshot = synchronized(lock) {
                sequence += 1
                probed.fold(
                    onSuccess = { raw ->
                        val applied = applyDisconnectedGuard(raw)
                            .sortedBy { it.capability.id }
                        val changes = diffCapabilityStates(authoritative, applied)
                        authoritative = applied
                        hasAuthoritative = true
                        CapabilityOrchestrationSnapshot(
                            sequence, trigger, SnapshotFreshness.FRESH,
                            applied, changes,
                            disconnectedSourceIds = disconnectedSources.toSet(),
                        )
                    },
                    onFailure = { e ->
                        // Transient error: keep last authoritative
                        // states (disconnection marks still applied),
                        // flag stale, report no change — never a
                        // false absence, never empty, and usable
                        // ids stay empty until a fresh probe.
                        CapabilityOrchestrationSnapshot(
                            sequence, trigger,
                            if (hasAuthoritative) {
                                SnapshotFreshness.STALE_PROBE_ERROR
                            } else {
                                SnapshotFreshness.NO_AUTHORITATIVE_SNAPSHOT
                            },
                            applyDisconnectedGuard(authoritative),
                            emptyList(),
                            probeError = e.message ?: e.javaClass.simpleName,
                            disconnectedSourceIds = disconnectedSources.toSet(),
                        )
                    },
                )
            }
            _snapshots.value = snapshot
            snapshot
        }

    /**
     * Re-verify a sensitive authorization at use time with a fresh
     * serialized probe. Returns true only on a FRESH snapshot
     * where the capability is effectively granted; a stale
     * last-known grant is never enough.
     */
    fun verifySensitive(
        capabilityId: String,
        trigger: CapabilityTrigger = CapabilityTrigger.MANUAL,
    ): Boolean = refresh(trigger).isUsableForSensitiveAction(capabilityId)

    private fun applyDisconnectedGuard(
        states: List<OemCapabilityState>,
    ): List<OemCapabilityState> {
        if (disconnectedSources.isEmpty()) return states
        return states.map { state ->
            // Marks are real TvInput ids; they downgrade only the
            // dynamic per-source row "source:<tvInputId>" for that
            // exact input, never a generic capability and never a
            // sibling input (HDMI1 mark leaves HDMI2 untouched).
            val sourceId = state.capability.id.removePrefix("source:")
            if (state.capability.id.startsWith("source:") &&
                sourceId in disconnectedSources &&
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
