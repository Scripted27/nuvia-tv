package io.nuvia.tv.model

enum class CapabilityStatus { UNKNOWN, UNSUPPORTED, UNAVAILABLE, AVAILABLE }
enum class InputKind { HDMI, VGA, DVI, DISPLAY_PORT, COMPONENT, COMPOSITE, TUNER, OTHER }
enum class ConnectionStatus { UNKNOWN, CONNECTED, STANDBY, DISCONNECTED }
enum class SettingsKind { SYSTEM, DISPLAY, SOUND, SOURCES, OEM_IMAGE, PROJECTION, DEVELOPER }

data class LiveInput(
    val id: String,
    val kind: InputKind,
    val connection: ConnectionStatus,
    val preview: CapabilityStatus,
    val manufacturerFallback: CapabilityStatus
) {
    init { require(id.isNotBlank()) }
    val actionable: Boolean
        get() = preview == CapabilityStatus.AVAILABLE ||
            manufacturerFallback == CapabilityStatus.AVAILABLE
}

sealed interface InputDiscovery {
    data object Unknown : InputDiscovery
    data object Unsupported : InputDiscovery
    data object Unavailable : InputDiscovery
    data class Ready(val inputs: List<LiveInput>) : InputDiscovery
}

data class DeviceCapabilities(
    val discovery: InputDiscovery = InputDiscovery.Unknown,
    val settings: Set<SettingsKind> = emptySet(),
    val extendedDiagnostics: CapabilityStatus = CapabilityStatus.UNKNOWN
) {
    val showLive: Boolean
        get() = (discovery as? InputDiscovery.Ready)?.inputs?.any { it.actionable } == true

    fun previewCandidate(lastSuccessfulId: String?): LiveInput? =
        (discovery as? InputDiscovery.Ready)?.inputs?.firstOrNull {
            it.id == lastSuccessfulId &&
                it.preview == CapabilityStatus.AVAILABLE &&
                it.connection == ConnectionStatus.CONNECTED
        }
}

interface DeviceCapabilityProvider {
    suspend fun snapshot(): DeviceCapabilities
}
