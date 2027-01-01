package io.nuvia.tv.platform.tvinput

import android.content.Context
import android.media.tv.TvContract
import android.media.tv.TvInputManager
import android.media.tv.TvView

/** Why video is not (yet) effective. Protected content is reported, never bypassed. */
enum class VideoRestriction {
    NONE, NOT_CONNECTED, TUNING, BUFFERING, WEAK_SIGNAL, AUDIO_ONLY,
    PROTECTED_CAS, INSUFFICIENT_RESOURCE, STOPPED, UNKNOWN
}

fun videoRestrictionOf(reason: Int): VideoRestriction = when (reason) {
    TvInputManager.VIDEO_UNAVAILABLE_REASON_NOT_CONNECTED -> VideoRestriction.NOT_CONNECTED
    TvInputManager.VIDEO_UNAVAILABLE_REASON_TUNING -> VideoRestriction.TUNING
    TvInputManager.VIDEO_UNAVAILABLE_REASON_BUFFERING -> VideoRestriction.BUFFERING
    TvInputManager.VIDEO_UNAVAILABLE_REASON_WEAK_SIGNAL -> VideoRestriction.WEAK_SIGNAL
    TvInputManager.VIDEO_UNAVAILABLE_REASON_AUDIO_ONLY -> VideoRestriction.AUDIO_ONLY
    TvInputManager.VIDEO_UNAVAILABLE_REASON_INSUFFICIENT_RESOURCE ->
        VideoRestriction.INSUFFICIENT_RESOURCE
    TvInputManager.VIDEO_UNAVAILABLE_REASON_STOPPED -> VideoRestriction.STOPPED
    TvInputManager.VIDEO_UNAVAILABLE_REASON_CAS_BLACKOUT,
    TvInputManager.VIDEO_UNAVAILABLE_REASON_CAS_CARD_INVALID,
    TvInputManager.VIDEO_UNAVAILABLE_REASON_CAS_CARD_MUTE,
    TvInputManager.VIDEO_UNAVAILABLE_REASON_CAS_INSUFFICIENT_OUTPUT_PROTECTION,
    TvInputManager.VIDEO_UNAVAILABLE_REASON_CAS_LICENSE_EXPIRED,
    TvInputManager.VIDEO_UNAVAILABLE_REASON_CAS_NEED_ACTIVATION,
    TvInputManager.VIDEO_UNAVAILABLE_REASON_CAS_NEED_PAIRING,
    TvInputManager.VIDEO_UNAVAILABLE_REASON_CAS_NO_CARD,
    TvInputManager.VIDEO_UNAVAILABLE_REASON_CAS_PVR_RECORDING_NOT_ALLOWED,
    TvInputManager.VIDEO_UNAVAILABLE_REASON_CAS_REBOOTING,
    TvInputManager.VIDEO_UNAVAILABLE_REASON_CAS_UNKNOWN -> VideoRestriction.PROTECTED_CAS
    else -> VideoRestriction.UNKNOWN
}

sealed interface TvViewEvent {
    /** The only event that proves effective video for [inputId]. */
    data class VideoAvailable(val inputId: String) : TvViewEvent
    data class VideoUnavailable(
        val inputId: String,
        val restriction: VideoRestriction,
        val rawReason: Int,
    ) : TvViewEvent
    data class VideoSizeChanged(val inputId: String, val width: Int, val height: Int) : TvViewEvent
    data class Disconnected(val inputId: String) : TvViewEvent
    data class ConnectionFailed(val inputId: String) : TvViewEvent
    data class ContentBlocked(val inputId: String) : TvViewEvent
    data class ContentAllowed(val inputId: String) : TvViewEvent
}

enum class TuneRefusal { NOT_PASSTHROUGH, HIDDEN, NOT_CONNECTED, NOT_ELIGIBLE, RELEASED }

/**
 * Passthrough TvView prototype (NUV-NOI-005). The host (Amande UI in the
 * generic Pistache video slot) attaches [view]; this class owns only the
 * TIF session lifecycle. No HDCP/DRM/CAS bypass: protected reasons are
 * surfaced as [VideoRestriction.PROTECTED_CAS] and playback stops there.
 *
 * Lifecycle contract: call [release] when home is hidden (ADR: release
 * video/audio), [pause] for a transient overlay, [resume] to re-tune the
 * last input. After [release], [tune] refuses until [resume]/new session.
 */
class PassthroughTvViewSession(
    context: Context,
    private val onEvent: (TvViewEvent) -> Unit,
) {
    val view: TvView = TvView(context)

    var currentInputId: String? = null
        private set
    var videoConfirmed: Boolean = false
        private set
    private var lastInput: PhysicalInput? = null
    private var released = false

    init {
        view.setCallback(object : TvView.TvInputCallback() {
            override fun onVideoAvailable(inputId: String) {
                if (inputId == currentInputId) videoConfirmed = true
                onEvent(TvViewEvent.VideoAvailable(inputId))
            }
            override fun onVideoUnavailable(inputId: String, reason: Int) {
                if (inputId == currentInputId) videoConfirmed = false
                onEvent(TvViewEvent.VideoUnavailable(inputId, videoRestrictionOf(reason), reason))
            }
            override fun onVideoSizeChanged(inputId: String, width: Int, height: Int) {
                onEvent(TvViewEvent.VideoSizeChanged(inputId, width, height))
            }
            override fun onDisconnected(inputId: String) {
                if (inputId == currentInputId) videoConfirmed = false
                onEvent(TvViewEvent.Disconnected(inputId))
            }
            override fun onConnectionFailed(inputId: String) {
                if (inputId == currentInputId) videoConfirmed = false
                onEvent(TvViewEvent.ConnectionFailed(inputId))
            }
            override fun onContentBlocked(inputId: String, rating: android.media.tv.TvContentRating) {
                if (inputId == currentInputId) videoConfirmed = false
                onEvent(TvViewEvent.ContentBlocked(inputId))
            }
            override fun onContentAllowed(inputId: String) {
                onEvent(TvViewEvent.ContentAllowed(inputId))
            }
        })
    }

    /** Null on tune attempted; otherwise the exact refusal. Video is not yet proven. */
    fun tune(input: PhysicalInput): TuneRefusal? {
        if (released) return TuneRefusal.RELEASED
        if (!input.isPassthrough) return TuneRefusal.NOT_PASSTHROUGH
        if (input.isHidden) return TuneRefusal.HIDDEN
        if (input.connection != io.nuvia.tv.model.ConnectionStatus.CONNECTED) {
            return TuneRefusal.NOT_CONNECTED
        }
        if (!input.previewCandidate) return TuneRefusal.NOT_ELIGIBLE
        lastInput = input
        currentInputId = input.id
        videoConfirmed = false
        view.setStreamVolume(1.0f)
        view.tune(input.id, TvContract.buildChannelUriForPassthroughInput(input.id))
        return null
    }

    /** Transient overlay: silence + freeze, session kept. */
    fun pause() {
        view.setStreamVolume(0.0f)
        view.setVideoFrozen(true)
    }

    /** Re-tune the last input after pause/release; null refusal = attempted. */
    fun resume(): TuneRefusal? {
        released = false
        view.setVideoFrozen(false)
        val input = lastInput ?: return TuneRefusal.NOT_ELIGIBLE
        return tune(input)
    }

    /** Home hidden / host destroyed: silence and release the TIF session. */
    fun release() {
        view.setStreamVolume(0.0f)
        view.reset()
        currentInputId = null
        videoConfirmed = false
        released = true
    }
}
