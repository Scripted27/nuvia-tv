package io.nuvia.tv.platform.tvinput

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * NUV-NOI-012 lot B — TvView cycle hardening, pure JVM.
 * Pause/resume/release repeated, rapid HDMI1 -> HDMI2 -> HDMI1,
 * late same-id events, disconnect/block while paused, no residual
 * session after release.
 */
class TvViewCycle012Test {

    private fun hdmi(id: String, state: Int = RawInputState.CONNECTED) =
        RawTvInput(
            id = id, label = id, rawType = RawTvInputType.HDMI,
            parentId = null, servicePackage = "com.oem.tv",
            isPassthrough = true, isHidden = false,
            rawConnectionState = state,
        ).toPhysicalInput()

    private val hdmi1 = hdmi("com.oem.tv/.HdmiInputService/HW5")
    private val hdmi2 = hdmi("com.oem.tv/.HdmiInputService/HW6")

    @Test fun repeatedPauseResumeReleaseLeaveNoResidualSession() {
        val m = TvViewStateMachine()
        assertNull(m.onTuneAttempt(hdmi1))
        m.onEvent(TvViewEvent.VideoAvailable(hdmi1.id))
        repeat(3) { m.onPause() }
        assertEquals(TvViewState.Paused(hdmi1.id), m.state.value)
        assertTrue(m.isPaused)
        assertFalse(m.videoConfirmed)
        // Late video while paused confirms nothing.
        m.onEvent(TvViewEvent.VideoAvailable(hdmi1.id))
        assertEquals(TvViewState.Paused(hdmi1.id), m.state.value)
        assertEquals(hdmi1, m.onResume())
        assertNull(m.onTuneAttempt(hdmi1))
        m.onEvent(TvViewEvent.VideoAvailable(hdmi1.id))
        assertTrue(m.videoConfirmed)
        repeat(3) { m.onRelease() }
        assertEquals(TvViewState.Released, m.state.value)
        assertNull(m.currentInputId)
        assertFalse(m.isPaused)
        assertFalse(m.videoConfirmed)
        // Nothing resurrects a released session implicitly.
        m.onEvent(TvViewEvent.VideoAvailable(hdmi1.id))
        m.onPause()
        assertEquals(TvViewState.Released, m.state.value)
        assertFalse(m.onSourceReconnected(hdmi1))
        assertEquals(TvViewState.Released, m.state.value)
    }

    @Test fun rapidSwitchLateSameIdEventFromStaleGenerationIsDropped() {
        val m = TvViewStateMachine()
        assertNull(m.onTuneAttempt(hdmi1))
        val gen1 = m.tuneGeneration
        assertNull(m.onTuneAttempt(hdmi2))
        val gen2 = m.tuneGeneration
        assertNull(m.onTuneAttempt(hdmi1))
        val gen3 = m.tuneGeneration
        assertTrue(gen1 < gen2 && gen2 < gen3)
        // Same TvInput id, but callbacks from generations 1 and 2
        // are stale: neither video nor disconnect may touch the
        // fresh HDMI1 session.
        assertFalse(m.accepts(gen1, TvViewEvent.VideoAvailable(hdmi1.id)))
        assertFalse(m.accepts(gen1, TvViewEvent.Disconnected(hdmi1.id)))
        assertFalse(m.accepts(gen2, TvViewEvent.VideoAvailable(hdmi2.id)))
        assertTrue(m.accepts(gen3, TvViewEvent.VideoAvailable(hdmi1.id)))
        assertEquals(TvViewState.Tuning(hdmi1.id), m.state.value)
        assertNull(m.disconnectedInputId)
        m.onEvent(TvViewEvent.VideoAvailable(hdmi1.id))
        assertTrue(m.videoConfirmed)
    }

    @Test fun refusedAttemptDoesNotClobberPlayingSession() {
        val m = TvViewStateMachine()
        assertNull(m.onTuneAttempt(hdmi1))
        m.onEvent(TvViewEvent.VideoAvailable(hdmi1.id))
        val gone = hdmi(hdmi2.id, RawInputState.DISCONNECTED)
        assertEquals(TuneRefusal.NOT_CONNECTED, m.onTuneAttempt(gone))
        // HDMI1 keeps playing and its events keep being accepted.
        assertEquals(TvViewState.VideoAvailable(hdmi1.id), m.state.value)
        assertEquals(hdmi1.id, m.currentInputId)
        m.onEvent(TvViewEvent.Disconnected(hdmi1.id))
        assertEquals(TvViewState.Disconnected(hdmi1.id), m.state.value)
    }

    @Test fun contentBlockedWhilePausedBlocksResumeUntilAllowed() {
        val m = TvViewStateMachine()
        assertNull(m.onTuneAttempt(hdmi1))
        m.onEvent(TvViewEvent.VideoAvailable(hdmi1.id))
        m.onPause()
        m.onEvent(TvViewEvent.ContentBlocked(hdmi1.id))
        // Still visibly paused, but the block is recorded.
        assertEquals(TvViewState.Paused(hdmi1.id), m.state.value)
        assertEquals(hdmi1.id, m.contentBlockedInputId)
        assertEquals(TuneRefusal.CONTENT_BLOCKED, m.resumeRefusal())
        assertNull(m.onResume())
        val generation = m.tuneGeneration
        assertEquals(TuneRefusal.CONTENT_BLOCKED, m.onTuneAttempt(hdmi1))
        assertEquals(generation, m.tuneGeneration)
        assertTrue(m.isPaused)
        // Lifting the block while paused unblocks resume without
        // restarting video on its own.
        m.onEvent(TvViewEvent.ContentAllowed(hdmi1.id))
        assertNull(m.contentBlockedInputId)
        assertEquals(TvViewState.Paused(hdmi1.id), m.state.value)
        assertNull(m.resumeRefusal())
        assertEquals(hdmi1, m.onResume())
    }

    @Test fun disconnectWhilePausedThenReconnectOtherIdKeepsBlock() {
        val m = TvViewStateMachine()
        assertNull(m.onTuneAttempt(hdmi1))
        m.onPause()
        m.onEvent(TvViewEvent.Disconnected(hdmi1.id))
        assertEquals(TuneRefusal.NOT_CONNECTED, m.resumeRefusal())
        assertFalse(m.onSourceReconnected(hdmi2))
        assertEquals(TuneRefusal.NOT_CONNECTED, m.resumeRefusal())
        assertFalse(m.onSourceReconnected(hdmi1))
        assertNull(m.resumeRefusal())
        assertEquals(TvViewState.Paused(hdmi1.id), m.state.value)
    }

    @Test fun releaseAfterRefusedTuneEndsReleased() {
        val m = TvViewStateMachine()
        val gone = hdmi(hdmi1.id, RawInputState.DISCONNECTED)
        assertEquals(TuneRefusal.NOT_CONNECTED, m.onTuneAttempt(gone))
        assertEquals(
            TvViewState.Refused(hdmi1.id, TuneRefusal.NOT_CONNECTED),
            m.state.value)
        m.onRelease()
        m.onRelease()
        assertEquals(TvViewState.Released, m.state.value)
        assertNull(m.currentInputId)
    }
}
