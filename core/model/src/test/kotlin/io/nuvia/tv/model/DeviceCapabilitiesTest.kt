package io.nuvia.tv.model

import kotlin.test.*

class DeviceCapabilitiesTest {
    private val hdmi = LiveInput("hdmi1", InputKind.HDMI, ConnectionStatus.CONNECTED,
        CapabilityStatus.AVAILABLE, CapabilityStatus.UNKNOWN)
    private fun capabilities(vararg inputs: LiveInput) =
        DeviceCapabilities(InputDiscovery.Ready(inputs.toList()))

    @Test fun emptyBoxHidesLive() = assertFalse(capabilities().showLive)
    @Test fun unknownHidesLive() = assertFalse(DeviceCapabilities().showLive)
    @Test fun unavailableHidesLive() =
        assertFalse(DeviceCapabilities(InputDiscovery.Unavailable).showLive)
    @Test fun tunerWithoutAccessHidesLive() =
        assertFalse(capabilities(hdmi.copy(kind = InputKind.TUNER,
            preview = CapabilityStatus.UNSUPPORTED)).showLive)
    @Test fun verifiedFallbackShowsLiveWithoutPreview() {
        val c = capabilities(hdmi.copy(preview = CapabilityStatus.UNSUPPORTED,
            manufacturerFallback = CapabilityStatus.AVAILABLE))
        assertTrue(c.showLive)
        assertNull(c.previewCandidate("hdmi1"))
    }
    @Test fun connectedPreviewRestoresLastSource() =
        assertEquals(hdmi, capabilities(hdmi).previewCandidate("hdmi1"))
    @Test fun disconnectedSourceDoesNotAutoplay() {
        val c = capabilities(hdmi.copy(connection = ConnectionStatus.DISCONNECTED))
        assertTrue(c.showLive)
        assertNull(c.previewCandidate("hdmi1"))
    }
    @Test fun removedSourceDoesNotAutoplay() =
        assertNull(capabilities(hdmi).previewCandidate("removed"))
}
