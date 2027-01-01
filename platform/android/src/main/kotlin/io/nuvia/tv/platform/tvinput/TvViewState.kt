package io.nuvia.tv.platform.tvinput

import io.nuvia.tv.model.ConnectionStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * NUV-NOI-005/006 — pure TvView lifecycle.
 *
 * Refusals are typed (never a bare boolean), the session state is exposed
 * as a [StateFlow] for the host UI, and every transition is Android-free
 * testable. Protected content is reported, never bypassed.
 */
enum class VideoRestriction {
    NONE, NOT_CONNECTED, TUNING, BUFFERING, WEAK_SIGNAL, AUDIO_ONLY,
    PROTECTED_CAS, INSUFFICIENT_RESOURCE, STOPPED, UNKNOWN
}

/** Public TvInputManager.VIDEO_UNAVAILABLE_REASON_* values. */
object RawVideoUnavailableReason {
    const val UNKNOWN = 0
    const val TUNING = 1
    const val WEAK_SIGNAL = 2
    const val BUFFERING = 3
    const val AUDIO_ONLY = 4
    const val NOT_CONNECTED = 5
    const val INSUFFICIENT_RESOURCE = 6
    const val STOPPED = 19
    val CAS: Set<Int> = setOf(7, 8, 10, 11, 12, 13, 14, 15, 16, 17, 18)
}

fun videoRestrictionOf(reason: Int): VideoRestriction = when (reason) {
    RawVideoUnavailableReason.NOT_CONNECTED -> VideoRestriction.NOT_CONNECTED
    RawVideoUnavailableReason.TUNING -> VideoRestriction.TUNING
    RawVideoUnavailableReason.BUFFERING -> VideoRestriction.BUFFERING
    RawVideoUnavailableReason.WEAK_SIGNAL -> VideoRestriction.WEAK_SIGNAL
    RawVideoUnavailableReason.AUDIO_ONLY -> VideoRestriction.AUDIO_ONLY
    RawVideoUnavailableReason.INSUFFICIENT_RESOURCE ->
        VideoRestriction.INSUFFICIENT_RESOURCE
    RawVideoUnavailableReason.STOPPED -> VideoRestriction.STOPPED
    in RawVideoUnavailableReason.CAS -> VideoRestriction.PROTECTED_CAS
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

/**
 * How a pause freezes video on this Android version (NUV-NOI-010).
 * `TvView.setVideoFrozen` only exists from API 36 (verified against
 * android.jar 34/35/36); calling it on the MiBox (API 34) or any
 * minSdk-24 device would crash with NoSuchMethodError. Below 36 the
 * fallback is mute + hide the surface, restored on tune/resume.
 */
enum class VideoFreezeMode { NATIVE_API36, HIDE_AND_MUTE_FALLBACK }

fun videoFreezeMode(sdkInt: Int): VideoFreezeMode =
    if (sdkInt >= 36) VideoFreezeMode.NATIVE_API36
    else VideoFreezeMode.HIDE_AND_MUTE_FALLBACK

/** Typed tune refusals (PR7 surface, preserved). */
enum class TuneRefusal { NOT_PASSTHROUGH, HIDDEN, NOT_CONNECTED, NOT_ELIGIBLE, RELEASED }

sealed interface TvViewState {
    data object Idle : TvViewState
    data class Refused(val inputId: String, val refusal: TuneRefusal) : TvViewState
    /** Tune attempted; video is NOT yet proven. */
    data class Tuning(val inputId: String) : TvViewState
    data class VideoAvailable(
        val inputId: String,
        val width: Int? = null,
        val height: Int? = null,
    ) : TvViewState
    data class VideoUnavailable(
        val inputId: String,
        val restriction: VideoRestriction,
        val rawReason: Int,
    ) : TvViewState
    data class Disconnected(val inputId: String) : TvViewState
    data class ConnectionFailed(val inputId: String) : TvViewState
    data class ContentBlocked(val inputId: String) : TvViewState
    data class Paused(val inputId: String?) : TvViewState
    data object Released : TvViewState
}

/**
 * Pure lifecycle state machine behind PassthroughTvViewSession.
 * Events for a non-current input never confirm or revoke video.
 */
class TvViewStateMachine {
    private val _state = MutableStateFlow<TvViewState>(TvViewState.Idle)
    val state: StateFlow<TvViewState> = _state.asStateFlow()

    var currentInputId: String? = null
        private set
    var lastInput: PhysicalInput? = null
        private set
    private var released = false

    val videoConfirmed: Boolean
        get() = _state.value is TvViewState.VideoAvailable

    /** Null = tune may be attempted; otherwise the exact typed refusal. */
    fun tuneRefusalFor(input: PhysicalInput): TuneRefusal? = when {
        released -> TuneRefusal.RELEASED
        !input.isPassthrough -> TuneRefusal.NOT_PASSTHROUGH
        input.isHidden -> TuneRefusal.HIDDEN
        input.connection != ConnectionStatus.CONNECTED -> TuneRefusal.NOT_CONNECTED
        !input.previewCandidate -> TuneRefusal.NOT_ELIGIBLE
        else -> null
    }

    fun onTuneAttempt(input: PhysicalInput): TuneRefusal? {
        val refusal = tuneRefusalFor(input)
        if (refusal != null) {
            _state.value = TvViewState.Refused(input.id, refusal)
            return refusal
        }
        lastInput = input
        currentInputId = input.id
        _state.value = TvViewState.Tuning(input.id)
        return null
    }

    fun onEvent(event: TvViewEvent) {
        when (event) {
            is TvViewEvent.VideoAvailable ->
                if (event.inputId == currentInputId) {
                    _state.value = TvViewState.VideoAvailable(event.inputId)
                }
            is TvViewEvent.VideoUnavailable ->
                if (event.inputId == currentInputId) {
                    _state.value = TvViewState.VideoUnavailable(
                        event.inputId, event.restriction, event.rawReason)
                }
            is TvViewEvent.VideoSizeChanged -> {
                val current = _state.value
                if (event.inputId == currentInputId &&
                    current is TvViewState.VideoAvailable
                ) {
                    _state.value = current.copy(
                        width = event.width, height = event.height)
                }
            }
            is TvViewEvent.Disconnected ->
                if (event.inputId == currentInputId) {
                    _state.value = TvViewState.Disconnected(event.inputId)
                }
            is TvViewEvent.ConnectionFailed ->
                if (event.inputId == currentInputId) {
                    _state.value = TvViewState.ConnectionFailed(event.inputId)
                }
            is TvViewEvent.ContentBlocked ->
                if (event.inputId == currentInputId) {
                    _state.value = TvViewState.ContentBlocked(event.inputId)
                }
            is TvViewEvent.ContentAllowed ->
                if (event.inputId == currentInputId &&
                    _state.value is TvViewState.ContentBlocked
                ) {
                    _state.value = TvViewState.Tuning(event.inputId)
                }
        }
    }

    fun onPause() {
        if (!released) _state.value = TvViewState.Paused(currentInputId)
    }

    /** Clears the released latch so [onTuneAttempt] can re-tune the last input. */
    fun onResume(): PhysicalInput? {
        released = false
        return lastInput
    }

    fun onRelease() {
        currentInputId = null
        released = true
        _state.value = TvViewState.Released
    }
}
