package io.nuvia.tv.platform.tvinput

import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import io.nuvia.tv.model.CapabilityStatus
import io.nuvia.tv.model.ConnectionStatus
import io.nuvia.tv.model.DeviceCapabilities
import io.nuvia.tv.model.InputDiscovery
import io.nuvia.tv.model.InputKind
import io.nuvia.tv.model.LiveInput

/**
 * Physical-source vocabulary for NUV-NOI-005 (public TIF only).
 *
 * Four facts are kept strictly separate, per ADR adaptive-devices:
 *  1. presence     — a TvInputInfo exists for this input;
 *  2. connection   — TvInputManager input state (connected/standby/off);
 *  3. preview      — passthrough candidate eligibility, NOT video proof;
 *  4. video        — confirmed only by TvView onVideoAvailable.
 * Unknown is never rewritten as unsupported, and no OEM fallback is
 * announced AVAILABLE without a hardware-verified adapter (NUV-NOI-006).
 */

/** Finer than core:model InputKind; DVB/TNT split is label-derived only. */
enum class DetailedSourceKind {
    HDMI, VGA, DVI, DISPLAY_PORT, COMPONENT, COMPOSITE, SVIDEO, SCART,
    TUNER_DVB, TUNER_TNT, TUNER_UNKNOWN, OTHER,
}

enum class Presence { PRESENT, ABSENT }

enum class PreviewEligibility {
    /** Passthrough input: TvView.tune(id, null) may be attempted. */
    CANDIDATE,
    /** Tuner/other: needs channel tuning or OEM cooperation, not attempted. */
    NOT_ELIGIBLE,
    UNKNOWN,
}

enum class VideoConfirmation {
    NOT_STARTED, TUNING, VIDEO_AVAILABLE, VIDEO_UNAVAILABLE,
    CONTENT_BLOCKED, DISCONNECTED, CONNECTION_FAILED, RELEASED,
}

/** Raw, Android-free descriptor so mapping logic is JVM-testable. */
data class RawTvInput(
    val id: String,
    val type: Int,
    val label: String?,
    val passthrough: Boolean,
    val inputState: Int?,
    val hidden: Boolean = false,
)

data class PhysicalSource(
    val id: String,
    val label: String?,
    val detailedKind: DetailedSourceKind,
    val presence: Presence,
    val connection: ConnectionStatus,
    val previewEligibility: PreviewEligibility,
    val video: VideoConfirmation = VideoConfirmation.NOT_STARTED,
) {
    val kind: InputKind get() = detailedKind.toInputKind()

    /** Candidate for a preview attempt: present, passthrough, not proven video. */
    val previewCandidate: Boolean
        get() = presence == Presence.PRESENT &&
            previewEligibility == PreviewEligibility.CANDIDATE

    /** Autoplay/restore gate: candidate AND connected; video still unproven. */
    val restoreCandidate: Boolean
        get() = previewCandidate && connection == ConnectionStatus.CONNECTED

    fun toLiveInput(): LiveInput = LiveInput(
        id = id,
        kind = kind,
        connection = connection,
        preview = when (previewEligibility) {
            PreviewEligibility.CANDIDATE -> CapabilityStatus.AVAILABLE
            PreviewEligibility.NOT_ELIGIBLE -> CapabilityStatus.UNSUPPORTED
            PreviewEligibility.UNKNOWN -> CapabilityStatus.UNKNOWN
        },
        // Never AVAILABLE here: only a hardware-verified OEM adapter
        // (NUV-NOI-006 registry) may claim a manufacturer fallback.
        manufacturerFallback = CapabilityStatus.UNKNOWN,
    )
}

fun DetailedSourceKind.toInputKind(): InputKind = when (this) {
    DetailedSourceKind.HDMI -> InputKind.HDMI
    DetailedSourceKind.VGA -> InputKind.VGA
    DetailedSourceKind.DVI -> InputKind.DVI
    DetailedSourceKind.DISPLAY_PORT -> InputKind.DISPLAY_PORT
    DetailedSourceKind.COMPONENT -> InputKind.COMPONENT
    DetailedSourceKind.COMPOSITE, DetailedSourceKind.SVIDEO,
    DetailedSourceKind.SCART -> InputKind.COMPOSITE
    DetailedSourceKind.TUNER_DVB, DetailedSourceKind.TUNER_TNT,
    DetailedSourceKind.TUNER_UNKNOWN -> InputKind.TUNER
    DetailedSourceKind.OTHER -> InputKind.OTHER
}

/**
 * Classify a TvInputInfo type. The DVB/TNT distinction is NOT exposed by
 * the public type: it is inferred from the OEM label only ("TNT", "DVB-T"
 * -> TNT; other "DVB" -> DVB) and stays TUNER_UNKNOWN otherwise. A label
 * is a hint for display, never proof of reception.
 */
fun classifySource(type: Int, label: String?): DetailedSourceKind = when (type) {
    TvInputInfo.TYPE_HDMI -> DetailedSourceKind.HDMI
    TvInputInfo.TYPE_VGA -> DetailedSourceKind.VGA
    TvInputInfo.TYPE_DVI -> DetailedSourceKind.DVI
    TvInputInfo.TYPE_DISPLAY_PORT -> DetailedSourceKind.DISPLAY_PORT
    TvInputInfo.TYPE_COMPONENT -> DetailedSourceKind.COMPONENT
    TvInputInfo.TYPE_COMPOSITE -> DetailedSourceKind.COMPOSITE
    TvInputInfo.TYPE_SVIDEO -> DetailedSourceKind.SVIDEO
    TvInputInfo.TYPE_SCART -> DetailedSourceKind.SCART
    TvInputInfo.TYPE_TUNER -> {
        val text = label?.uppercase().orEmpty()
        when {
            "TNT" in text || "DVB-T" in text -> DetailedSourceKind.TUNER_TNT
            "DVB" in text -> DetailedSourceKind.TUNER_DVB
            else -> DetailedSourceKind.TUNER_UNKNOWN
        }
    }
    else -> DetailedSourceKind.OTHER
}

fun connectionOf(inputState: Int?): ConnectionStatus = when (inputState) {
    TvInputManager.INPUT_STATE_CONNECTED -> ConnectionStatus.CONNECTED
    TvInputManager.INPUT_STATE_CONNECTED_STANDBY -> ConnectionStatus.STANDBY
    TvInputManager.INPUT_STATE_DISCONNECTED -> ConnectionStatus.DISCONNECTED
    else -> ConnectionStatus.UNKNOWN
}

/** Passthrough inputs are preview candidates; tuners are not attempted. */
fun previewEligibilityOf(raw: RawTvInput): PreviewEligibility = when {
    raw.passthrough -> PreviewEligibility.CANDIDATE
    raw.type == TvInputInfo.TYPE_TUNER -> PreviewEligibility.NOT_ELIGIBLE
    else -> PreviewEligibility.UNKNOWN
}

fun RawTvInput.toPhysicalSource(): PhysicalSource = PhysicalSource(
    id = id,
    label = label,
    detailedKind = classifySource(type, label),
    presence = Presence.PRESENT,
    connection = connectionOf(inputState),
    previewEligibility = previewEligibilityOf(this),
)

/**
 * Map a discovery outcome to the shared contract. [inputs] null means the
 * platform could not answer (see [DiscoveryOutcome]); an empty list is a
 * proven negative (e.g. MiBox without physical inputs) and hides Live.
 */
sealed interface DiscoveryOutcome {
    /** TvInputManager absent: this device class has no TIF inputs. */
    data object Unsupported : DiscoveryOutcome
    /** Manager present but query failed/refused: unknown, not empty. */
    data object Unavailable : DiscoveryOutcome
    data class Ready(val sources: List<PhysicalSource>) : DiscoveryOutcome
}

fun DiscoveryOutcome.toDeviceCapabilities(): DeviceCapabilities = when (this) {
    DiscoveryOutcome.Unsupported ->
        DeviceCapabilities(discovery = InputDiscovery.Unsupported)
    DiscoveryOutcome.Unavailable ->
        DeviceCapabilities(discovery = InputDiscovery.Unavailable)
    is DiscoveryOutcome.Ready -> DeviceCapabilities(
        discovery = InputDiscovery.Ready(
            sources.filter { it.presence == Presence.PRESENT }
                .map { it.toLiveInput() },
        ),
    )
}
