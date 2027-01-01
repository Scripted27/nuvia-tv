package io.nuvia.tv.platform.tvinput

import io.nuvia.tv.model.CapabilityStatus
import io.nuvia.tv.model.ConnectionStatus
import io.nuvia.tv.model.DeviceCapabilities
import io.nuvia.tv.model.InputDiscovery
import io.nuvia.tv.model.InputKind
import io.nuvia.tv.model.LiveInput
import io.nuvia.tv.model.SettingsKind

/**
 * NUV-NOI-005/006 — Android-free TIF model.
 *
 * The Android layer copies public TvInputInfo/TvInputManager values into
 * [RawTvInput]; every classification decision below is pure JVM logic so it
 * can be tested without android.jar, an emulator or hardware. Raw integer
 * values are the documented public TIF constants (verified against
 * android.jar API 36); unknown values stay OTHER/UNKNOWN, never guessed.
 */
enum class PhysicalSourceKind {
    HDMI, VGA, DVI, DISPLAY_PORT, COMPONENT, COMPOSITE, SVIDEO, SCART, TUNER, OTHER
}

/**
 * Tuner standard is a hint, kept separate from [PhysicalSourceKind.TUNER]
 * and from the core [InputKind]: a tuner never proves DVB/TNT by itself.
 * Only an explicit label/extra hint may name a standard.
 */
enum class TunerStandardHint { UNKNOWN, DVB, TNT, ATSC, ISDB, DTMB }

/** Public TvInputInfo.TYPE_* values. */
object RawTvInputType {
    const val TUNER = 0
    const val OTHER = 1000
    const val COMPOSITE = 1001
    const val SVIDEO = 1002
    const val SCART = 1003
    const val COMPONENT = 1004
    const val VGA = 1005
    const val DVI = 1006
    const val HDMI = 1007
    const val DISPLAY_PORT = 1008
}

/** Public TvInputManager.INPUT_STATE_* values. */
object RawInputState {
    const val CONNECTED = 0
    const val CONNECTED_STANDBY = 1
    const val DISCONNECTED = 2
}

fun classifyTvInputType(rawType: Int): PhysicalSourceKind = when (rawType) {
    RawTvInputType.HDMI -> PhysicalSourceKind.HDMI
    RawTvInputType.VGA -> PhysicalSourceKind.VGA
    RawTvInputType.DVI -> PhysicalSourceKind.DVI
    RawTvInputType.DISPLAY_PORT -> PhysicalSourceKind.DISPLAY_PORT
    RawTvInputType.COMPONENT -> PhysicalSourceKind.COMPONENT
    RawTvInputType.COMPOSITE -> PhysicalSourceKind.COMPOSITE
    RawTvInputType.SVIDEO -> PhysicalSourceKind.SVIDEO
    RawTvInputType.SCART -> PhysicalSourceKind.SCART
    RawTvInputType.TUNER -> PhysicalSourceKind.TUNER
    else -> PhysicalSourceKind.OTHER
}

fun connectionStatusOf(inputState: Int): ConnectionStatus = when (inputState) {
    RawInputState.CONNECTED -> ConnectionStatus.CONNECTED
    RawInputState.CONNECTED_STANDBY -> ConnectionStatus.STANDBY
    RawInputState.DISCONNECTED -> ConnectionStatus.DISCONNECTED
    else -> ConnectionStatus.UNKNOWN
}

/**
 * Preview eligibility from public facts only. Passthrough + visible +
 * connected is a candidate (AVAILABLE = may attempt, not video proven).
 * A non-passthrough tuner is not previewable through this path; channel
 * tuning or OEM cooperation is a separate, unapproved step.
 */
fun previewEligibilityOf(
    isPassthrough: Boolean,
    isHidden: Boolean,
    kind: PhysicalSourceKind,
    connection: ConnectionStatus,
    isHiddenKnown: Boolean = true,
): CapabilityStatus = when {
    // A failed isHidden query proves neither visible nor hidden
    // (NUV-NOI-010): eligibility is UNKNOWN, never a visible claim.
    !isHiddenKnown -> CapabilityStatus.UNKNOWN
    isHidden -> CapabilityStatus.UNAVAILABLE
    kind == PhysicalSourceKind.TUNER && !isPassthrough -> CapabilityStatus.UNSUPPORTED
    !isPassthrough -> CapabilityStatus.UNKNOWN
    connection == ConnectionStatus.CONNECTED -> CapabilityStatus.AVAILABLE
    connection == ConnectionStatus.UNKNOWN -> CapabilityStatus.UNKNOWN
    else -> CapabilityStatus.UNAVAILABLE // standby / disconnected
}

/** Explicit textual hint only; a bare TUNER type stays UNKNOWN. */
fun tunerStandardHintOf(label: String?, extraText: String? = null): TunerStandardHint {
    val text = listOfNotNull(label, extraText).joinToString(" ").uppercase()
    return when {
        "TNT" in text -> TunerStandardHint.TNT
        "DVB" in text -> TunerStandardHint.DVB
        "ATSC" in text -> TunerStandardHint.ATSC
        "ISDB" in text -> TunerStandardHint.ISDB
        "DTMB" in text -> TunerStandardHint.DTMB
        else -> TunerStandardHint.UNKNOWN
    }
}

/** Verbatim public TIF facts for one input, before any interpretation. */
data class RawTvInput(
    val id: String,
    val label: String?,
    val rawType: Int,
    val parentId: String?,
    val servicePackage: String?,
    val isPassthrough: Boolean,
    val isHidden: Boolean,
    /** False when the isHidden query itself failed (NUV-NOI-010). */
    val isHiddenKnown: Boolean = true,
    /** Raw INPUT_STATE_* value, or null when the query itself failed. */
    val rawConnectionState: Int?,
    val tunerCount: Int = 0,
    val extraText: String? = null,
) {
    init { require(id.isNotBlank()) }

    fun toPhysicalInput(): PhysicalInput {
        val kind = classifyTvInputType(rawType)
        val connection = rawConnectionState?.let { connectionStatusOf(it) }
            ?: ConnectionStatus.UNKNOWN
        return PhysicalInput(
            id = id,
            label = label,
            kind = kind,
            rawType = rawType,
            parentId = parentId,
            servicePackage = servicePackage,
            isPassthrough = isPassthrough,
            isHidden = isHidden,
            isHiddenKnown = isHiddenKnown,
            connection = connection,
            previewEligibility = previewEligibilityOf(
                isPassthrough, isHidden, kind, connection, isHiddenKnown),
            tunerStandardHint = if (kind == PhysicalSourceKind.TUNER) {
                tunerStandardHintOf(label, extraText)
            } else {
                TunerStandardHint.UNKNOWN
            },
            tunerCount = tunerCount,
            videoConfirmed = false,
        )
    }
}

/**
 * One discovered physical input, with the four states kept distinct:
 * presence (this object exists), [connection], [previewEligibility] and
 * [videoConfirmed]. Discovery NEVER sets [videoConfirmed]: only a TvView
 * onVideoAvailable callback for this id may do that (see TvViewSession).
 */
data class PhysicalInput(
    val id: String,
    val label: String?,
    val kind: PhysicalSourceKind,
    val rawType: Int,
    val parentId: String?,
    val servicePackage: String?,
    val isPassthrough: Boolean,
    val isHidden: Boolean,
    val isHiddenKnown: Boolean = true,
    val connection: ConnectionStatus,
    val previewEligibility: CapabilityStatus,
    val tunerStandardHint: TunerStandardHint = TunerStandardHint.UNKNOWN,
    val tunerCount: Int = 0,
    val videoConfirmed: Boolean = false,
) {
    init { require(id.isNotBlank()) }

    /** Candidate for a preview attempt; not proof of video. */
    val previewCandidate: Boolean
        get() = isPassthrough && isHiddenKnown && !isHidden &&
            connection == ConnectionStatus.CONNECTED &&
            previewEligibility == CapabilityStatus.AVAILABLE

    fun toLiveInput(
        manufacturerFallback: CapabilityStatus = CapabilityStatus.UNKNOWN,
    ): LiveInput = LiveInput(
        id = id,
        kind = when (kind) {
            PhysicalSourceKind.HDMI -> InputKind.HDMI
            PhysicalSourceKind.VGA -> InputKind.VGA
            PhysicalSourceKind.DVI -> InputKind.DVI
            PhysicalSourceKind.DISPLAY_PORT -> InputKind.DISPLAY_PORT
            PhysicalSourceKind.COMPONENT -> InputKind.COMPONENT
            PhysicalSourceKind.COMPOSITE, PhysicalSourceKind.SVIDEO,
            PhysicalSourceKind.SCART -> InputKind.COMPOSITE
            PhysicalSourceKind.TUNER -> InputKind.TUNER
            PhysicalSourceKind.OTHER -> InputKind.OTHER
        },
        connection = connection,
        preview = previewEligibility,
        // AVAILABLE only when the caller holds a hardware-verified OEM
        // adapter for this exact device/build; discovery alone never does.
        manufacturerFallback = manufacturerFallback,
    )
}

sealed interface TvDiscoveryResult {
    /** No TvInputManager service on this device (typical streaming box). */
    data object Unsupported : TvDiscoveryResult

    /**
     * Service present but query failed/refused. Unknown is not unsupported,
     * and an error is never an empty Ready: [reason] is always non-blank.
     */
    data class Unavailable(val reason: String) : TvDiscoveryResult {
        init { require(reason.isNotBlank()) { "unavailable reason must not be blank" } }
    }

    data class Ready(val inputs: List<PhysicalInput>) : TvDiscoveryResult

    fun toDeviceCapabilities(
        settings: Set<SettingsKind> = emptySet(),
        manufacturerFallback: CapabilityStatus = CapabilityStatus.UNKNOWN,
    ): DeviceCapabilities =
        DeviceCapabilities(
            discovery = when (this) {
                Unsupported -> InputDiscovery.Unsupported
                is Unavailable -> InputDiscovery.Unavailable
                is Ready -> InputDiscovery.Ready(
                    inputs.map { it.toLiveInput(manufacturerFallback) })
            },
            settings = settings,
        )
}

/**
 * Apply explicit disconnection marks keyed by the *real* TvInput id
 * (e.g. "com.oem.tv/.HdmiInputService/HW5" for HDMI1), never by a
 * capability id or a label (NUV-NOI-010). Only the exact marked
 * input is downgraded — HDMI2 keeps its own observed state — and a
 * later inventory that still lists the marked input connected does
 * not restore it; only removing the mark (explicit reconnection
 * event for that same id) does.
 */
fun applyDisconnectedSourceMarks(
    inputs: List<PhysicalInput>,
    disconnectedTvInputIds: Set<String>,
): List<PhysicalInput> {
    if (disconnectedTvInputIds.isEmpty()) return inputs
    return inputs.map { input ->
        if (input.id in disconnectedTvInputIds) {
            input.copy(
                connection = ConnectionStatus.DISCONNECTED,
                previewEligibility = CapabilityStatus.UNAVAILABLE,
                videoConfirmed = false,
            )
        } else {
            input
        }
    }
}
