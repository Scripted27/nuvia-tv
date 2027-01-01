package io.nuvia.tv.feature.live

import io.nuvia.tv.model.CapabilityStatus
import io.nuvia.tv.model.ConnectionStatus
import io.nuvia.tv.model.DeviceCapabilities
import io.nuvia.tv.model.InputDiscovery
import io.nuvia.tv.model.InputKind
import io.nuvia.tv.model.LiveInput
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiveStateTest {
    private val hdmi = LiveInput(
        "hdmi1", InputKind.HDMI, ConnectionStatus.CONNECTED,
        CapabilityStatus.AVAILABLE, CapabilityStatus.UNKNOWN,
    )
    private val tunerFallback = LiveInput(
        "tuner1", InputKind.TUNER, ConnectionStatus.UNKNOWN,
        CapabilityStatus.UNSUPPORTED, CapabilityStatus.AVAILABLE,
    )
    private val dead = LiveInput(
        "vga1", InputKind.VGA, ConnectionStatus.DISCONNECTED,
        CapabilityStatus.UNSUPPORTED, CapabilityStatus.UNSUPPORTED,
    )

    private fun capabilities(vararg inputs: LiveInput) =
        DeviceCapabilities(InputDiscovery.Ready(inputs.toList()))

    @Test
    fun miboxWithoutSourceHidesLiveTotally() {
        assertEquals(LiveUiState.Hidden, resolveLiveUiState(capabilities()))
        assertEquals(LiveUiState.Hidden, resolveLiveUiState(DeviceCapabilities()))
        assertEquals(
            LiveUiState.Hidden,
            resolveLiveUiState(DeviceCapabilities(InputDiscovery.Unsupported)),
        )
        assertEquals(
            LiveUiState.Hidden,
            resolveLiveUiState(DeviceCapabilities(InputDiscovery.Unavailable)),
        )
    }

    @Test
    fun nonActionableInputsAreAbsentFromSelector() {
        val state = resolveLiveUiState(capabilities(hdmi, dead))
        val visible = state as LiveUiState.Visible
        assertEquals(listOf("hdmi1"), visible.inputs.map { it.id })
    }

    @Test
    fun fallbackOnlyInputShowsWithoutPreview() {
        val state = resolveLiveUiState(capabilities(tunerFallback))
        val visible = state as LiveUiState.Visible
        assertEquals("tuner1", visible.selectedInputId)
        assertFalse(tunerFallback.canPreview())
        assertTrue(tunerFallback.isFallbackOnly())
    }

    @Test
    fun disconnectedPreviewInputCannotPreview() {
        val disconnected = hdmi.copy(connection = ConnectionStatus.DISCONNECTED)
        assertFalse(disconnected.canPreview())
        // showLive reste vrai via l'aperçu déclaré, mais aucun démarrage
        // d'aperçu n'est proposé tant que la connexion n'est pas prouvée.
        val visible = resolveLiveUiState(capabilities(disconnected))
            as LiveUiState.Visible
        assertEquals(listOf("hdmi1"), visible.inputs.map { it.id })
    }

    @Test
    fun selectionFallsBackToFirstActionable() {
        val visible = resolveLiveUiState(
            capabilities(hdmi, tunerFallback),
            selectedInputId = "removed",
        ) as LiveUiState.Visible
        assertEquals("hdmi1", visible.selectedInputId)
    }

    @Test
    fun playingRemovedInputBecomesDisconnected() {
        val visible = resolveLiveUiState(
            capabilities(hdmi),
            session = LiveSessionState.Playing("gone"),
        ) as LiveUiState.Visible
        assertEquals(
            LiveSessionState.Disconnected("gone"),
            visible.session,
        )
        assertFalse(visible.session.showsWindow())
    }

    @Test
    fun loadingAndPlayingShowWindowOnly() {
        assertTrue(LiveSessionState.Loading("hdmi1").showsWindow())
        assertTrue(LiveSessionState.Playing("hdmi1").showsWindow())
        assertFalse(LiveSessionState.Idle.showsWindow())
        assertFalse(LiveSessionState.Disconnected("hdmi1").showsWindow())
        assertFalse(
            LiveSessionState.Unavailable(LiveUnavailableReason.NO_USABLE_SOURCE)
                .showsWindow(),
        )
    }

    @Test
    fun focusKeysAreStablePerInput() {
        val visible = resolveLiveUiState(capabilities(tunerFallback, hdmi))
        assertEquals(listOf("live:tuner1", "live:hdmi1"), liveFocusKeys(visible))
        assertEquals(emptyList(), liveFocusKeys(LiveUiState.Hidden))
    }

    @Test
    fun restoreFocusExactAfterReorder() {
        val keys = listOf("live:b", "live:a", "live:c")
        assertEquals(1, restoreLiveFocusIndex(keys, "live:a", 0))
    }

    @Test
    fun restoreFocusNeighborWhenInputRemoved() {
        val keys = listOf("live:a", "live:c")
        assertEquals(1, restoreLiveFocusIndex(keys, "live:b", 1))
        assertEquals(1, restoreLiveFocusIndex(keys, "live:b", 9))
        assertNull(restoreLiveFocusIndex(emptyList(), "live:b", 0))
    }

    @Test
    fun focusAfterWindowGoneTargetsItsCard() {
        val visible = resolveLiveUiState(capabilities(hdmi, tunerFallback))
        assertEquals("live:tuner1", focusKeyAfterWindowGone(visible, "tuner1"))
        assertEquals("live:hdmi1", focusKeyAfterWindowGone(visible, "gone"))
        assertNull(focusKeyAfterWindowGone(LiveUiState.Hidden, "hdmi1"))
    }

    @Test
    fun labelsAndTalkBackDescription() {
        assertEquals("HDMI", liveInputLabel(hdmi))
        assertEquals("Connectée", liveConnectionLabel(hdmi))
        assertEquals("Live TV, HDMI, Connectée", liveContentDescription(hdmi))
        assertEquals("Tuner", liveInputLabel(tunerFallback))
    }

    @Test
    fun selectorColumnsByWidth() {
        assertEquals(3, liveSelectorColumnsForWidthDp(800))
        assertEquals(4, liveSelectorColumnsForWidthDp(1280))
        assertEquals(6, liveSelectorColumnsForWidthDp(1920))
    }
}

class LiveAlignmentTest {
    private val hdmi = LiveInput(
        "hdmi1", InputKind.HDMI, ConnectionStatus.CONNECTED,
        CapabilityStatus.AVAILABLE, CapabilityStatus.UNKNOWN,
    )
    private val hdmi2 = hdmi.copy(id = "hdmi2")

    private fun capabilities(vararg inputs: LiveInput) =
        DeviceCapabilities(InputDiscovery.Ready(inputs.toList()))

    @Test
    fun hostLabelsDistinguishTwoHdmiWithoutReplacingFacts() {
        val visible = resolveLiveUiState(
            capabilities(hdmi, hdmi2),
            sourceLabels = mapOf(
                "hdmi1" to LiveSourceUi(hdmi, label = "HDMI 1"),
                "hdmi2" to LiveSourceUi(
                    hdmi2.copy(connection = ConnectionStatus.DISCONNECTED),
                    label = "HDMI 2",
                    detailedKindLabel = "HDMI",
                ),
            ),
        ) as LiveUiState.Visible
        assertEquals(listOf("HDMI 1", "HDMI 2"), visible.inputs.map { liveSourceLabel(it) })
        // Les faits restent ceux du contrat, pas ceux de la projection.
        assertEquals(ConnectionStatus.CONNECTED, visible.inputs[1].connection)
        assertEquals(
            "Live TV, HDMI 2, Connectée",
            liveContentDescription(visible.inputs[1]),
        )
    }

    @Test
    fun tuneRefusalsAreTypedAndReleasedNeverSurfaces() {
        assertEquals(
            LiveSessionState.Loading("hdmi1"),
            liveSessionForTuneAttempt("hdmi1", null),
        )
        assertEquals(
            LiveSessionState.Idle,
            liveSessionForTuneAttempt("hdmi1", LiveTuneRefusal.RELEASED),
        )
        assertEquals(
            LiveSessionState.Error(
                "hdmi1", LiveUnavailableReason.PREVIEW_NOT_ELIGIBLE,
            ),
            liveSessionForTuneAttempt("hdmi1", LiveTuneRefusal.NOT_ELIGIBLE),
        )
        assertEquals(
            LiveSessionState.Disconnected("hdmi1"),
            liveSessionForTuneAttempt("hdmi1", LiveTuneRefusal.NOT_CONNECTED),
        )
    }

    @Test
    fun bufferingAndTuningStayLoadingNeverPlaying() {
        val loading = LiveSessionState.Loading("hdmi1")
        assertEquals(
            LiveSessionState.Loading("hdmi1", LiveLoadingPhase.BUFFERING),
            liveSessionForHostEvent(
                loading,
                LiveHostEvent.VideoUnavailable(
                    "hdmi1", LiveVideoRestriction.BUFFERING,
                ),
            ),
        )
        assertEquals(
            LiveSessionState.Loading("hdmi1", LiveLoadingPhase.TUNING),
            liveSessionForHostEvent(
                LiveSessionState.Playing("hdmi1"),
                LiveHostEvent.VideoUnavailable(
                    "hdmi1", LiveVideoRestriction.TUNING,
                ),
            ),
        )
    }

    @Test
    fun protectedAudioWeakAndResourceAreClosedReasons() {
        val playing = LiveSessionState.Playing("hdmi1")
        assertEquals(
            LiveSessionState.Error("hdmi1", LiveUnavailableReason.PROTECTED_CONTENT),
            liveSessionForHostEvent(
                playing,
                LiveHostEvent.VideoUnavailable(
                    "hdmi1", LiveVideoRestriction.PROTECTED_CAS,
                ),
            ),
        )
        assertEquals(
            LiveSessionState.Error("hdmi1", LiveUnavailableReason.AUDIO_ONLY),
            liveSessionForHostEvent(
                playing,
                LiveHostEvent.VideoUnavailable(
                    "hdmi1", LiveVideoRestriction.AUDIO_ONLY,
                ),
            ),
        )
        assertEquals(
            LiveSessionState.Error("hdmi1", LiveUnavailableReason.WEAK_SIGNAL),
            liveSessionForHostEvent(
                playing,
                LiveHostEvent.VideoUnavailable(
                    "hdmi1", LiveVideoRestriction.WEAK_SIGNAL,
                ),
            ),
        )
        assertEquals(
            LiveSessionState.Error(
                "hdmi1", LiveUnavailableReason.INSUFFICIENT_RESOURCE,
            ),
            liveSessionForHostEvent(
                playing,
                LiveHostEvent.VideoUnavailable(
                    "hdmi1", LiveVideoRestriction.INSUFFICIENT_RESOURCE,
                ),
            ),
        )
    }

    @Test
    fun contentAllowedReturnsToLoadingNeverPlaying() {
        val blocked = liveSessionForHostEvent(
            LiveSessionState.Playing("hdmi1"),
            LiveHostEvent.ContentBlocked("hdmi1"),
        )
        assertEquals(LiveSessionState.Blocked("hdmi1"), blocked)
        assertEquals(
            LiveSessionState.Loading("hdmi1"),
            liveSessionForHostEvent(blocked, LiveHostEvent.ContentAllowed("hdmi1")),
        )
        // Seule VideoAvailable prouve la lecture.
        assertEquals(
            LiveSessionState.Playing("hdmi1"),
            liveSessionForHostEvent(
                LiveSessionState.Loading("hdmi1"),
                LiveHostEvent.VideoAvailable("hdmi1"),
            ),
        )
    }

    @Test
    fun staleHostEventsAndIdleEventsAreIgnored() {
        val playing = LiveSessionState.Playing("hdmi1")
        assertEquals(
            playing,
            liveSessionForHostEvent(playing, LiveHostEvent.Disconnected("hdmi2")),
        )
        assertEquals(
            LiveSessionState.Idle,
            liveSessionForHostEvent(
                LiveSessionState.Idle,
                LiveHostEvent.VideoAvailable("hdmi1"),
            ),
        )
        assertEquals(
            LiveSessionState.Error(
                "hdmi1", LiveUnavailableReason.CONNECTION_FAILED,
            ),
            liveSessionForHostEvent(
                LiveSessionState.Loading("hdmi1"),
                LiveHostEvent.ConnectionFailed("hdmi1"),
            ),
        )
    }

    @Test
    fun stoppedRestrictionReturnsToIdleAndSizeKeepsPlaying() {
        assertEquals(
            LiveSessionState.Idle,
            liveSessionForHostEvent(
                LiveSessionState.Playing("hdmi1"),
                LiveHostEvent.VideoUnavailable(
                    "hdmi1", LiveVideoRestriction.STOPPED,
                ),
            ),
        )
        assertEquals(
            LiveSessionState.Playing("hdmi1", 1920, 1080),
            liveSessionForHostEvent(
                LiveSessionState.Playing("hdmi1"),
                LiveHostEvent.VideoSizeChanged("hdmi1", 1920, 1080),
            ),
        )
    }

    @Test
    fun selectionDuringPlaybackIsIntentOnlyStopFirst() {
        val visible = resolveLiveUiState(
            capabilities(hdmi, hdmi2),
            session = LiveSessionState.Playing("hdmi1"),
            selectedInputId = "hdmi1",
        ) as LiveUiState.Visible
        val intent = liveSelectionIntent(visible, "hdmi2")
        assertEquals("hdmi2", intent?.selectedInputId)
        assertFalse(intent?.startRequested ?: true)
        assertTrue(intent?.stopCurrentFirst ?: false)
        assertNull(liveSelectionIntent(visible, "gone"))
        assertFalse(visible.canStartSelected())
    }

    @Test
    fun selectionWhenIdleDoesNotStartAndStartIsExplicit() {
        val visible = resolveLiveUiState(
            capabilities(hdmi, hdmi2),
            selectedInputId = "hdmi2",
        ) as LiveUiState.Visible
        val intent = liveSelectionIntent(visible, "hdmi2")
        assertFalse(intent?.startRequested ?: true)
        assertFalse(intent?.stopCurrentFirst ?: true)
        assertTrue(visible.canStartSelected())
    }

    @Test
    fun sectionJustHiddenOnlyOnVisibleToHiddenTransition() {
        assertTrue(liveSectionJustHidden(true, LiveUiState.Hidden))
        assertFalse(liveSectionJustHidden(false, LiveUiState.Hidden))
        val visible = resolveLiveUiState(capabilities(hdmi))
        assertFalse(liveSectionJustHidden(true, visible))
    }

    @Test
    fun blockedAndPausedSessionsOnRemovedInputDisconnect() {
        val blocked = resolveLiveUiState(
            capabilities(hdmi),
            session = LiveSessionState.Blocked("gone"),
        ) as LiveUiState.Visible
        assertEquals(LiveSessionState.Disconnected("gone"), blocked.session)
        val paused = resolveLiveUiState(
            capabilities(hdmi),
            session = LiveSessionState.Paused("gone"),
        ) as LiveUiState.Visible
        assertEquals(LiveSessionState.Disconnected("gone"), paused.session)
        assertFalse(LiveSessionState.Blocked("hdmi1").showsWindow())
        assertFalse(LiveSessionState.Paused("hdmi1").showsWindow())
    }

    @Test
    fun reasonLabelsCoverEveryClosedReason() {
        LiveUnavailableReason.entries.forEach { reason ->
            assertTrue(liveReasonLabel(reason).isNotBlank())
        }
    }
}
