package io.nuvia.tv.platform.oem

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** NUV-NOI-009 — orchestration: revocation, reappearance, HOME,
 * sleep/wake, role, peripherals, concurrency, transient errors. */
class CapabilityOrchestratorTest {

    private fun cap(id: String, access: OemAccessClass = OemAccessClass.NONE) =
        OemCapability(id, id, access, fallback = "fallback", owner = "Noisette")

    private fun state(id: String, s: OemGrantState) =
        OemCapabilityState(cap(id), s, "probe")

    @Test
    fun revokedCapabilityDisappearsImmediately() {
        var granted = true
        val orchestrator = CapabilityOrchestrator {
            listOf(state("usage.stats",
                if (granted) OemGrantState.GRANTED else OemGrantState.REVOKED))
        }
        val first = orchestrator.refresh(CapabilityTrigger.STARTUP)
        assertTrue("usage.stats" in first.effectiveIds)
        granted = false
        val second = orchestrator.refresh(CapabilityTrigger.SETTINGS_RETURN)
        assertFalse("usage.stats" in second.effectiveIds)
        assertEquals(OemCapabilityChange.Kind.REVOKED,
            second.changes.single().kind)
    }

    @Test
    fun reappearanceWithoutReinstallIsReported() {
        var present = false
        val orchestrator = CapabilityOrchestrator {
            if (present) listOf(state("tvinput.sources", OemGrantState.GRANTED))
            else listOf(state("tvinput.sources", OemGrantState.UNAVAILABLE))
        }
        orchestrator.refresh(CapabilityTrigger.STARTUP)
        present = true
        val snap = orchestrator.refresh(CapabilityTrigger.PERIPHERAL_CONNECTED)
        assertTrue("tvinput.sources" in snap.effectiveIds)
        assertEquals(OemCapabilityChange.Kind.GRANTED, snap.changes.single().kind)
    }

    @Test
    fun disconnectedSourceNeverRestoredByProbeAlone() {
        val orchestrator = CapabilityOrchestrator {
            listOf(state("tvinput.sources", OemGrantState.GRANTED))
        }
        orchestrator.refresh(CapabilityTrigger.STARTUP)
        orchestrator.markSourceDisconnected("tvinput.sources")
        val stale = orchestrator.refresh(CapabilityTrigger.HOME_RETURN)
        assertFalse("tvinput.sources" in stale.effectiveIds)
        assertEquals(OemGrantState.UNAVAILABLE, stale.states.single().state)
        orchestrator.markSourceConnected("tvinput.sources")
        val back = orchestrator.refresh(CapabilityTrigger.SOURCE_CONNECTED)
        assertTrue("tvinput.sources" in back.effectiveIds)
    }

    @Test
    fun transientErrorKeepsAuthoritativeStatesNeverFalseAbsence() {
        var fail = false
        val orchestrator = CapabilityOrchestrator {
            if (fail) error("binder died")
            listOf(state("catalogue.discover", OemGrantState.GRANTED))
        }
        orchestrator.refresh(CapabilityTrigger.STARTUP)
        fail = true
        val snap = orchestrator.refresh(CapabilityTrigger.DEVICE_WAKE)
        assertEquals(SnapshotFreshness.STALE_PROBE_ERROR, snap.freshness)
        assertEquals(1, snap.states.size)
        // Last-known is display only; stale ids are not usable.
        assertTrue("catalogue.discover" in snap.lastKnownEffectiveIds)
        assertFalse("catalogue.discover" in snap.effectiveIds)
        assertTrue(snap.usableEffectiveIds.isEmpty())
        assertFalse(snap.isUsableForSensitiveAction("catalogue.discover"))
        assertTrue(snap.changes.isEmpty())
        assertEquals("binder died", snap.probeError)
    }

    @Test
    fun errorBeforeAnySnapshotIsNotAuthoritativeEmpty() {
        val orchestrator = CapabilityOrchestrator { error("no service") }
        val snap = orchestrator.refresh(CapabilityTrigger.STARTUP)
        assertEquals(SnapshotFreshness.NO_AUTHORITATIVE_SNAPSHOT, snap.freshness)
        assertTrue(snap.states.isEmpty())
    }

    @Test
    fun homeSleepWakeRolePeripheralTriggersSequenceMonotonicSorted() {
        val orchestrator = CapabilityOrchestrator {
            listOf(
                state("z.last", OemGrantState.GRANTED),
                state("a.first", OemGrantState.GRANTED),
            )
        }
        val triggers = listOf(
            CapabilityTrigger.STARTUP, CapabilityTrigger.HOME_RETURN,
            CapabilityTrigger.DEVICE_SLEEP, CapabilityTrigger.DEVICE_WAKE,
            CapabilityTrigger.ROLE_CHANGED,
            CapabilityTrigger.PERIPHERAL_DISCONNECTED,
            CapabilityTrigger.PERIPHERAL_CONNECTED,
            CapabilityTrigger.PACKAGE_INSTALLED,
            CapabilityTrigger.PACKAGE_REMOVED,
        )
        val snaps = triggers.map { orchestrator.refresh(it) }
        assertEquals((1L..triggers.size.toLong()).toList(),
            snaps.map { it.sequence })
        assertEquals(listOf("a.first", "z.last"),
            snaps.last().states.map { it.capability.id })
        assertEquals(snaps.last().states.map { it.capability.id },
            snaps.last().uiRows.map { it.id })
    }

    @Test
    fun authorizationChangesExcludeNoneRowsForLumo() {
        var granted = false
        val orchestrator = CapabilityOrchestrator {
            listOf(
                OemCapabilityState(cap("catalogue.discover"),
                    if (granted) OemGrantState.GRANTED
                    else OemGrantState.UNAVAILABLE, "probe"),
                OemCapabilityState(
                    cap("usage.stats", OemAccessClass.SPECIAL_ACCESS),
                    if (granted) OemGrantState.GRANTED
                    else OemGrantState.DENIED, "probe"),
            )
        }
        orchestrator.refresh(CapabilityTrigger.STARTUP)
        granted = true
        val snap = orchestrator.refresh(CapabilityTrigger.SETTINGS_RETURN)
        assertEquals(2, snap.changes.size)
        assertEquals(listOf("usage.stats"),
            snap.authorizationChanges.map { it.id })
    }

    @Test
    fun concurrentRefreshesProbesAreSerialized() {
        val calls = AtomicInteger(0)
        val inProbe = AtomicInteger(0)
        val maxConcurrent = AtomicInteger(0)
        val firstProbeStarted = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)
        val orchestrator = CapabilityOrchestrator {
            val now = inProbe.incrementAndGet()
            maxConcurrent.accumulateAndGet(now) { a, b -> maxOf(a, b) }
            try {
                if (calls.incrementAndGet() == 1) {
                    firstProbeStarted.countDown()
                    releaseFirst.await(5, TimeUnit.SECONDS)
                    listOf(state("first.only", OemGrantState.GRANTED))
                } else {
                    listOf(state("fresh.only", OemGrantState.GRANTED))
                }
            } finally {
                inProbe.decrementAndGet()
            }
        }
        val pool = Executors.newFixedThreadPool(2)
        try {
            val slow = pool.submit<CapabilityOrchestrationSnapshot> {
                orchestrator.refresh(CapabilityTrigger.HOME_RETURN)
            }
            assertTrue(firstProbeStarted.await(5, TimeUnit.SECONDS))
            val fast = pool.submit<CapabilityOrchestrationSnapshot> {
                orchestrator.refresh(CapabilityTrigger.DEVICE_WAKE)
            }
            Thread.sleep(150)
            // Second probe must be queued, not running concurrently.
            assertEquals(1, calls.get())
            releaseFirst.countDown()
            slow.get(5, TimeUnit.SECONDS)
            val fastSnap = fast.get(5, TimeUnit.SECONDS)
            assertEquals(1, maxConcurrent.get())
            assertTrue(fastSnap.states.any { it.capability.id == "fresh.only" })
            assertTrue(orchestrator.currentStates()
                .any { it.capability.id == "fresh.only" })
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun hdmi1DisconnectedHdmi2UntouchedAndKeptOnProbeFailure() {
        var fail = false
        val orchestrator = CapabilityOrchestrator {
            if (fail) error("tvinput binder died")
            listOf(
                state("source.hdmi1", OemGrantState.GRANTED),
                state("source.hdmi2", OemGrantState.GRANTED),
            )
        }
        orchestrator.refresh(CapabilityTrigger.STARTUP)
        orchestrator.markSourceDisconnected("source.hdmi1")
        val snap = orchestrator.refresh(CapabilityTrigger.SOURCE_DISCONNECTED)
        assertFalse("source.hdmi1" in snap.effectiveIds)
        assertTrue("source.hdmi2" in snap.effectiveIds)
        fail = true
        val stale = orchestrator.refresh(CapabilityTrigger.HOME_RETURN)
        assertEquals(SnapshotFreshness.STALE_PROBE_ERROR, stale.freshness)
        // Mark survives probe failure; HDMI2 last-known kept,
        // but nothing stale is usable.
        assertEquals(OemGrantState.UNAVAILABLE,
            stale.states.first { it.capability.id == "source.hdmi1" }.state)
        assertTrue("source.hdmi2" in stale.lastKnownEffectiveIds)
        assertTrue(stale.usableEffectiveIds.isEmpty())
        assertEquals(setOf("source.hdmi1"), orchestrator.disconnectedSourceIds())
    }

    @Test
    fun verifySensitiveReprobesAtUseTime() {
        var granted = true
        var probes = 0
        val orchestrator = CapabilityOrchestrator {
            probes += 1
            listOf(OemCapabilityState(
                cap("usage.stats", OemAccessClass.SPECIAL_ACCESS),
                if (granted) OemGrantState.GRANTED
                else OemGrantState.REVOKED, "probe"))
        }
        val snap = orchestrator.refresh(CapabilityTrigger.STARTUP)
        assertTrue(snap.isUsableForSensitiveAction("usage.stats"))
        granted = false
        // Stale snapshot alone must not authorize; re-verify sees it.
        assertFalse(orchestrator.verifySensitive("usage.stats"))
        assertEquals(2, probes)
        granted = true
        assertTrue(orchestrator.verifySensitive("usage.stats"))
        // NONE rows are never sensitive authorizations.
        assertFalse(orchestrator.verifySensitive("catalogue.discover"))
    }

    @Test
    fun cancellationPropagatesNeverStaleSnapshot() {
        val orchestrator = CapabilityOrchestrator {
            throw java.util.concurrent.CancellationException("cancelled")
        }
        var propagated = false
        try {
            orchestrator.refresh(CapabilityTrigger.MANUAL)
        } catch (e: java.util.concurrent.CancellationException) {
            propagated = true
        }
        assertTrue(propagated)
        assertTrue(orchestrator.currentStates().isEmpty())
    }
}
