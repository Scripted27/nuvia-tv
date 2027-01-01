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
