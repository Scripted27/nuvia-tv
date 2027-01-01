package io.nuvia.tv.feature.live

import io.nuvia.design.core.EngineAdvancedFocusTokens
import io.nuvia.design.core.EngineFocusTokens
import io.nuvia.design.core.EngineMediaState
import io.nuvia.design.core.EngineRenderProfile
import io.nuvia.design.core.EngineRenderProfileTokens
import io.nuvia.design.core.RenderCapabilities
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
    fun loadingPlayingPausedShowWindowOnly() {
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
        assertTrue(LiveSessionState.Paused("hdmi1").showsWindow())
    }

    @Test
    fun reasonLabelsCoverEveryClosedReason() {
        LiveUnavailableReason.entries.forEach { reason ->
            assertTrue(liveReasonLabel(reason).isNotBlank())
        }
    }
}

/** NUV-AMA-004 : faits fins, session active, projection unique, focus. */
class LiveAma004Test {
    private val hdmi = LiveInput(
        "hdmi1", InputKind.HDMI, ConnectionStatus.CONNECTED,
        CapabilityStatus.AVAILABLE, CapabilityStatus.UNKNOWN,
    )
    private val hdmi2 = hdmi.copy(id = "hdmi2")
    private val tunerFallback = LiveInput(
        "tuner1", InputKind.TUNER, ConnectionStatus.UNKNOWN,
        CapabilityStatus.UNSUPPORTED, CapabilityStatus.AVAILABLE,
    )

    private fun capabilities(vararg inputs: LiveInput) =
        DeviceCapabilities(InputDiscovery.Ready(inputs.toList()))

    @Test
    fun hiddenInputIsExcludedAndAloneHidesSection() {
        val hidden = mapOf(
            "hdmi1" to LiveSourceUi(hdmi, hidden = true, passthrough = true),
        )
        assertEquals(
            LiveUiState.Hidden,
            resolveLiveUiState(capabilities(hdmi), sourceLabels = hidden),
        )
        val visible = resolveLiveUiState(
            capabilities(hdmi, hdmi2),
            sourceLabels = hidden,
        ) as LiveUiState.Visible
        assertEquals(listOf("hdmi2"), visible.inputs.map { it.id })
        assertEquals("hdmi2", visible.selectedInputId)
    }

    @Test
    fun hiddenSourceNeverStartableNorFallback() {
        val source = LiveSourceUi(
            hdmi.copy(manufacturerFallback = CapabilityStatus.AVAILABLE),
            hidden = true,
        )
        assertFalse(source.canPreview())
        assertFalse(source.isFallbackOnly())
        assertEquals(
            LiveUnavailableReason.HIDDEN_SOURCE,
            source.startBlockReason(),
        )
    }

    @Test
    fun nonPassthroughNeverStartableButFallbackPossible() {
        val source = LiveSourceUi(
            hdmi.copy(manufacturerFallback = CapabilityStatus.AVAILABLE),
            passthrough = false,
            previewCandidate = false,
        )
        assertFalse(source.canPreview())
        assertTrue(source.isFallbackOnly())
        assertEquals(
            LiveUnavailableReason.NOT_PASSTHROUGH,
            source.startBlockReason(),
        )
    }

    @Test
    fun previewCandidateFalseBlocksStartDespiteContract() {
        val source = LiveSourceUi(hdmi, previewCandidate = false)
        assertTrue(hdmi.canPreview())
        assertFalse(source.canPreview())
        assertEquals(
            LiveUnavailableReason.PREVIEW_NOT_ELIGIBLE,
            source.startBlockReason(),
        )
        assertNull(LiveSourceUi(hdmi, previewCandidate = true).startBlockReason())
        assertNull(LiveSourceUi(hdmi).startBlockReason())
    }

    @Test
    fun defaultSelectionPrefersStartableOverEarlierFallback() {
        val visible = resolveLiveUiState(capabilities(tunerFallback, hdmi))
            as LiveUiState.Visible
        assertEquals("hdmi1", visible.selectedInputId)
        val fallbackOnly = resolveLiveUiState(capabilities(tunerFallback))
            as LiveUiState.Visible
        assertEquals("tuner1", fallbackOnly.selectedInputId)
    }

    @Test
    fun rememberedHiddenSelectionFallsBackToStartable() {
        val visible = resolveLiveUiState(
            capabilities(hdmi, hdmi2),
            selectedInputId = "hdmi1",
            sourceLabels = mapOf(
                "hdmi1" to LiveSourceUi(hdmi, hidden = true),
            ),
        ) as LiveUiState.Visible
        assertEquals("hdmi2", visible.selectedInputId)
    }

    @Test
    fun blockedSessionIsActiveAndSelectionStopsFirst() {
        val visible = resolveLiveUiState(
            capabilities(hdmi, hdmi2),
            session = LiveSessionState.Blocked("hdmi1"),
            selectedInputId = "hdmi1",
        ) as LiveUiState.Visible
        val intent = liveSelectionIntent(visible, "hdmi2")
        assertEquals(true, intent?.stopCurrentFirst)
        assertEquals(false, intent?.startRequested)
        assertTrue(LiveSessionState.Blocked("hdmi1").isActiveSession())
    }

    @Test
    fun blockedSessionCannotStartSelected() {
        val visible = resolveLiveUiState(
            capabilities(hdmi, hdmi2),
            session = LiveSessionState.Blocked("hdmi1"),
            selectedInputId = "hdmi2",
        ) as LiveUiState.Visible
        assertFalse(visible.canStartSelected())
    }

    @Test
    fun pausedWithoutInputNormalizesToIdleAndCanStart() {
        assertEquals(
            LiveSessionState.Idle,
            normalizeLiveSession(LiveSessionState.Paused(null)),
        )
        val visible = resolveLiveUiState(
            capabilities(hdmi),
            session = LiveSessionState.Paused(null),
        ) as LiveUiState.Visible
        assertEquals(LiveSessionState.Idle, visible.session)
        assertTrue(visible.canStartSelected())
    }

    @Test
    fun pausedWithInputStaysActive() {
        assertTrue(LiveSessionState.Paused("hdmi1").isActiveSession())
        val visible = resolveLiveUiState(
            capabilities(hdmi, hdmi2),
            session = LiveSessionState.Paused("hdmi1"),
            selectedInputId = "hdmi2",
        ) as LiveUiState.Visible
        assertFalse(visible.canStartSelected())
        assertEquals(true, liveSelectionIntent(visible, "hdmi2")?.stopCurrentFirst)
    }

    @Test
    fun projectionOnlyVideoAvailablePlays() {
        assertEquals(
            LiveSessionState.Loading("hdmi1"),
            liveSessionForHostProjection(
                LiveHostSessionProjection.Tuning("hdmi1"),
            ),
        )
        assertEquals(
            LiveSessionState.Playing("hdmi1", 1920, 1080),
            liveSessionForHostProjection(
                LiveHostSessionProjection.VideoAvailable("hdmi1", 1920, 1080),
            ),
        )
        assertEquals(
            LiveSessionState.Blocked("hdmi1"),
            liveSessionForHostProjection(
                LiveHostSessionProjection.ContentBlocked("hdmi1"),
            ),
        )
    }

    @Test
    fun projectionRefusalsKeepClosedReasons() {
        assertEquals(
            LiveSessionState.Error(
                "hdmi1", LiveUnavailableReason.HIDDEN_SOURCE,
            ),
            liveSessionForHostProjection(
                LiveHostSessionProjection.Refused(
                    "hdmi1", LiveTuneRefusal.HIDDEN,
                ),
            ),
        )
        assertEquals(
            LiveSessionState.Error(
                "hdmi1", LiveUnavailableReason.NOT_PASSTHROUGH,
            ),
            liveSessionForHostProjection(
                LiveHostSessionProjection.Refused(
                    "hdmi1", LiveTuneRefusal.NOT_PASSTHROUGH,
                ),
            ),
        )
        assertEquals(
            LiveSessionState.Disconnected("hdmi1"),
            liveSessionForHostProjection(
                LiveHostSessionProjection.Refused(
                    "hdmi1", LiveTuneRefusal.NOT_CONNECTED,
                ),
            ),
        )
    }

    @Test
    fun projectionReleasedAndPausedNullReturnToIdle() {
        assertEquals(
            LiveSessionState.Idle,
            liveSessionForHostProjection(LiveHostSessionProjection.Released),
        )
        assertEquals(
            LiveSessionState.Idle,
            liveSessionForHostProjection(
                LiveHostSessionProjection.Paused(null),
            ),
        )
        assertEquals(
            LiveSessionState.Paused("hdmi1"),
            liveSessionForHostProjection(
                LiveHostSessionProjection.Paused("hdmi1"),
            ),
        )
        assertEquals(
            LiveSessionState.Idle,
            liveSessionForHostProjection(
                LiveHostSessionProjection.Refused(
                    "hdmi1", LiveTuneRefusal.RELEASED,
                ),
            ),
        )
    }

    @Test
    fun projectionRestrictionsMapToClosedStates() {
        fun projected(restriction: LiveVideoRestriction) =
            liveSessionForHostProjection(
                LiveHostSessionProjection.VideoUnavailable("hdmi1", restriction),
            )
        assertEquals(
            LiveSessionState.Error("hdmi1", LiveUnavailableReason.WEAK_SIGNAL),
            projected(LiveVideoRestriction.WEAK_SIGNAL),
        )
        assertEquals(
            LiveSessionState.Error("hdmi1", LiveUnavailableReason.AUDIO_ONLY),
            projected(LiveVideoRestriction.AUDIO_ONLY),
        )
        assertEquals(
            LiveSessionState.Disconnected("hdmi1"),
            projected(LiveVideoRestriction.NOT_CONNECTED),
        )
        assertEquals(LiveSessionState.Idle, projected(LiveVideoRestriction.STOPPED))
        assertEquals(
            LiveSessionState.Loading("hdmi1", LiveLoadingPhase.BUFFERING),
            projected(LiveVideoRestriction.BUFFERING),
        )
    }

    @Test
    fun focusRequestersPrunedToLiveInputs() {
        val requesters = mutableMapOf("hdmi1" to 1, "gone" to 2, "hdmi2" to 3)
        pruneLiveFocusRequesters(requesters, listOf("hdmi1", "hdmi2"))
        assertEquals(setOf("hdmi1", "hdmi2"), requesters.keys)
        pruneLiveFocusRequesters(requesters, emptyList())
        assertTrue(requesters.isEmpty())
    }

    @Test
    fun focusRestoreRetryIsBoundedToOneRetry() {
        val policy = FocusRestoreRetryPolicy()
        assertTrue(policy.shouldRetry(attempt = 1, succeeded = false))
        assertFalse(policy.shouldRetry(attempt = 2, succeeded = false))
        assertFalse(policy.shouldRetry(attempt = 1, succeeded = true))
    }

    @Test
    fun startBlockReasonDisconnectedAndNotEligible() {
        val disconnected = LiveSourceUi(
            hdmi.copy(connection = ConnectionStatus.DISCONNECTED),
        )
        assertEquals(
            LiveUnavailableReason.SOURCE_DISCONNECTED,
            disconnected.startBlockReason(),
        )
        val notEligible = LiveSourceUi(
            hdmi.copy(preview = CapabilityStatus.UNSUPPORTED),
        )
        assertEquals(
            LiveUnavailableReason.PREVIEW_NOT_ELIGIBLE,
            notEligible.startBlockReason(),
        )
    }

    @Test
    fun sessionOnNowHiddenInputBecomesDisconnected() {
        val visible = resolveLiveUiState(
            capabilities(hdmi, hdmi2),
            session = LiveSessionState.Playing("hdmi1"),
            sourceLabels = mapOf(
                "hdmi1" to LiveSourceUi(hdmi, hidden = true),
            ),
        ) as LiveUiState.Visible
        assertEquals(
            LiveSessionState.Disconnected("hdmi1"),
            visible.session,
        )
    }
}

/**
 * NUV-AMA-004 lot B : mapping pur session -> cadre média moteur
 * (`EngineMediaFrame`, référence épinglée `f1311d8`).
 */
class LiveMediaFrameTest {
    @Test
    fun tuningMapsToLoadingWithLocalizedMessage() {
        val presentation = LiveSessionState.Loading(
            "hdmi1", LiveLoadingPhase.TUNING,
        ).liveMediaFramePresentation()
        assertEquals(EngineMediaState.LOADING, presentation?.state)
        assertEquals("Démarrage de la source…", presentation?.stateMessage)
    }

    @Test
    fun bufferingMapsToBufferingWithLocalizedMessage() {
        val presentation = LiveSessionState.Loading(
            "hdmi1", LiveLoadingPhase.BUFFERING,
        ).liveMediaFramePresentation()
        assertEquals(EngineMediaState.BUFFERING, presentation?.state)
        assertEquals("Mise en mémoire tampon…", presentation?.stateMessage)
    }

    @Test
    fun playingMapsToPresentingWithoutOverlayMessage() {
        val presentation = LiveSessionState.Playing("hdmi1")
            .liveMediaFramePresentation()
        assertEquals(EngineMediaState.PRESENTING, presentation?.state)
        assertNull(presentation?.stateMessage)
    }

    @Test
    fun pausedOnNamedInputMapsToPausedBadge() {
        val session = LiveSessionState.Paused("hdmi1")
        val presentation = session.liveMediaFramePresentation()
        assertEquals(EngineMediaState.PAUSED, presentation?.state)
        assertEquals("Aperçu en pause.", presentation?.stateMessage)
        assertTrue(session.showsWindow())
    }

    @Test
    fun pausedWithoutInputHasNoFrame() {
        val session = LiveSessionState.Paused(null)
        assertNull(session.liveMediaFramePresentation())
        assertFalse(session.showsWindow())
    }

    @Test
    fun blockedHasNoFrameNeverErrorOrUnavailable() {
        // Message de blocage hors fenêtre, aucun overlay opaque.
        val session = LiveSessionState.Blocked("hdmi1")
        assertNull(session.liveMediaFramePresentation())
        assertFalse(session.showsWindow())
    }

    @Test
    fun disconnectedErrorUnavailableIdleHaveNoFrame() {
        // Fenêtre absente : message unique hors fenêtre, pas de double.
        val sessions = listOf(
            LiveSessionState.Idle,
            LiveSessionState.Disconnected("hdmi1"),
            LiveSessionState.Error(
                "hdmi1", LiveUnavailableReason.CONNECTION_FAILED,
            ),
            LiveSessionState.Unavailable(
                LiveUnavailableReason.PLATFORM_UNAVAILABLE, "hdmi1",
            ),
        )
        sessions.forEach { session ->
            assertNull(session.liveMediaFramePresentation())
            assertFalse(session.showsWindow())
        }
    }

    @Test
    fun noSessionMapsToOpaqueOverlayState() {
        val sessions = listOf(
            LiveSessionState.Idle,
            LiveSessionState.Loading("hdmi1"),
            LiveSessionState.Loading("hdmi1", LiveLoadingPhase.BUFFERING),
            LiveSessionState.Playing("hdmi1"),
            LiveSessionState.Paused("hdmi1"),
            LiveSessionState.Paused(null),
            LiveSessionState.Blocked("hdmi1"),
            LiveSessionState.Disconnected("hdmi1"),
            LiveSessionState.Error(
                "hdmi1", LiveUnavailableReason.WEAK_SIGNAL,
            ),
            LiveSessionState.Unavailable(
                LiveUnavailableReason.NO_USABLE_SOURCE,
            ),
        )
        val opaque = setOf(
            EngineMediaState.IDLE,
            EngineMediaState.ERROR,
            EngineMediaState.UNAVAILABLE,
        )
        sessions.forEach { session ->
            val state = session.liveMediaFramePresentation()?.state
            assertTrue(state == null || state !in opaque)
        }
    }

    @Test fun livePremiumFocusWithoutProfileKeepsHostTokens() {
        val host = EngineFocusTokens(focusedScale = 1.04f)
        assertEquals(
            host,
            livePremiumFocusTokens(
                null,
                RenderCapabilities(supportsBlur = false, supportsTransparency = true),
                host,
            ),
        )
    }

    @Test fun livePremiumFocusReducedAndRowPadding() {
        val caps = RenderCapabilities(supportsBlur = true, supportsTransparency = true)
        val profile = EngineRenderProfileTokens(
            profile = EngineRenderProfile.REDUCED,
            focus = EngineAdvancedFocusTokens(
                haloWidthDp = 16f,
                animationDurationMs = 150,
            ),
        )
        val tokens = livePremiumFocusTokens(profile, caps, EngineFocusTokens())
        assertEquals(0, tokens.animationDurationMs)
        assertEquals(16f, livePremiumHaloWidthDp(profile, caps))
        assertEquals(16, liveRowContentPaddingDp(12, 16f))
        assertEquals(12, liveRowContentPaddingDp(12, 6f))
    }

}
