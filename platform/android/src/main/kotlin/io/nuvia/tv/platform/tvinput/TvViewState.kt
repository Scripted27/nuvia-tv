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
enum class TuneRefusal {
    NOT_PASSTHROUGH, HIDDEN, NOT_CONNECTED, NOT_ELIGIBLE, RELEASED,
    /** Content was blocked (possibly while paused); never resume into it. */
    CONTENT_BLOCKED,
}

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
    private var paused = false
    /**
     * Input that disconnected (or failed) while paused: resume
     * must not blindly re-tune its stale eligibility snapshot
     * (NUV-NOI-011 lot B). Cleared by an explicit reconnection
     * of the same stable id or by a fresh tune attempt.
     */
    var disconnectedInputId: String? = null
        private set
    /**
     * Input whose content is blocked, including a block that
     * arrived while paused (NUV-NOI-012): resume must not restore
     * volume/visibility into blocked content. Cleared only by
     * ContentAllowed for the same id or a fresh tune of another.
     */
    var contentBlockedInputId: String? = null
        private set
    /** Monotonic tune generation: rapid A->B->A switches are
     *  distinguishable in diagnostics even though Android events
     *  carry only the input id. */
    var tuneGeneration: Long = 0
        private set
    val isReleased: Boolean get() = released
    val isPaused: Boolean get() = paused

    val videoConfirmed: Boolean
        get() = _state.value is TvViewState.VideoAvailable

    /** Null = tune may be attempted; otherwise the exact typed refusal. */
    fun tuneRefusalFor(input: PhysicalInput): TuneRefusal? = when {
        released -> TuneRefusal.RELEASED
        input.id == contentBlockedInputId -> TuneRefusal.CONTENT_BLOCKED
        !input.isPassthrough -> TuneRefusal.NOT_PASSTHROUGH
        input.isHidden -> TuneRefusal.HIDDEN
        input.connection != ConnectionStatus.CONNECTED -> TuneRefusal.NOT_CONNECTED
        !input.previewCandidate -> TuneRefusal.NOT_ELIGIBLE
        else -> null
    }

    fun onTuneAttempt(input: PhysicalInput): TuneRefusal? {
        val refusal = tuneRefusalFor(input)
        if (refusal != null) {
            // A refused attempt must not clobber a live or paused
            // session (NUV-NOI-012): the previous source keeps its
            // state and its events keep being accepted. Refused is
            // only the visible state when nothing is playing.
            if (currentInputId == null && !paused) {
                _state.value = TvViewState.Refused(input.id, refusal)
            }
            return refusal
        }
        lastInput = input
        currentInputId = input.id
        paused = false
        if (contentBlockedInputId != input.id) contentBlockedInputId = null
        if (disconnectedInputId == input.id) disconnectedInputId = null
        tuneGeneration += 1
        _state.value = TvViewState.Tuning(input.id)
        return null
    }

    /**
     * Generation-gated acceptance (NUV-NOI-012): a callback created
     * for an earlier tune generation is stale even when it carries
     * the same TvInput id again (rapid HDMI1 -> HDMI2 -> HDMI1).
     * Android events carry only the id, so the callback identity
     * is the only way to tell a late event from a fresh one.
     */
    internal fun accepts(generation: Long, event: TvViewEvent): Boolean =
        generation == tuneGeneration && accepts(event)

    internal fun accepts(event: TvViewEvent): Boolean {
        val id = when (event) {
            is TvViewEvent.VideoAvailable -> event.inputId
            is TvViewEvent.VideoUnavailable -> event.inputId
            is TvViewEvent.VideoSizeChanged -> event.inputId
            is TvViewEvent.Disconnected -> event.inputId
            is TvViewEvent.ConnectionFailed -> event.inputId
            is TvViewEvent.ContentBlocked -> event.inputId
            is TvViewEvent.ContentAllowed -> event.inputId
        }
        if (released || id != currentInputId) return false
        if (event is TvViewEvent.Disconnected || event is TvViewEvent.ConnectionFailed) return true
        // A block (or its lifting) arriving while paused is real
        // information about the paused source: record it so resume
        // cannot restore audio into blocked content.
        if (event is TvViewEvent.ContentBlocked ||
            event is TvViewEvent.ContentAllowed) return true
        if (paused || id == disconnectedInputId) return false
        return when (_state.value) {
            is TvViewState.Disconnected, is TvViewState.ConnectionFailed,
            is TvViewState.Paused, is TvViewState.Refused -> false
            is TvViewState.ContentBlocked -> event is TvViewEvent.ContentAllowed
            else -> true
        }
    }

    fun onEvent(event: TvViewEvent) {
        if (!accepts(event)) return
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
                    disconnectedInputId = event.inputId
                    // While paused the visible state stays Paused,
                    // but the mark above stops a blind resume.
                    if (!paused) {
                        _state.value = TvViewState.Disconnected(event.inputId)
                    }
                }
            is TvViewEvent.ConnectionFailed ->
                if (event.inputId == currentInputId) {
                    disconnectedInputId = event.inputId
                    if (!paused) {
                        _state.value =
                            TvViewState.ConnectionFailed(event.inputId)
                    }
                }
            is TvViewEvent.ContentBlocked ->
                if (event.inputId == currentInputId) {
                    contentBlockedInputId = event.inputId
                    if (!paused) {
                        _state.value =
                            TvViewState.ContentBlocked(event.inputId)
                    }
                }
            is TvViewEvent.ContentAllowed ->
                if (event.inputId == currentInputId) {
                    if (contentBlockedInputId == event.inputId) {
                        contentBlockedInputId = null
                    }
                    if (!paused &&
                        _state.value is TvViewState.ContentBlocked
                    ) {
                        _state.value = TvViewState.Tuning(event.inputId)
                    }
                }
        }
    }

    fun onPause() {
        if (released) return
        paused = true
        _state.value = TvViewState.Paused(currentInputId)
    }

    /**
     * Why [onResume] would refuse, or null when re-tuning the
     * last input is allowed. A source that disconnected while
     * paused refuses NOT_CONNECTED until an explicit reconnection
     * of the same id; the stale snapshot never resurrects it.
     */
    fun resumeRefusal(): TuneRefusal? = when {
        lastInput == null -> TuneRefusal.NOT_ELIGIBLE
        disconnectedInputId != null &&
            disconnectedInputId == lastInput?.id ->
            TuneRefusal.NOT_CONNECTED
        contentBlockedInputId != null &&
            contentBlockedInputId == lastInput?.id ->
            TuneRefusal.CONTENT_BLOCKED
        else -> null
    }

    /**
     * Explicit reconnection of a stable TvInput id (discovery
     * callback / inventory): clears the disconnect mark for that
     * exact id only. Returns true when the host should re-tune
     * now — the input is the current/last one, freshly eligible,
     * not paused and not released. HDMI2 reconnecting never
     * re-tunes HDMI1, and a paused/released session never
     * restarts video on its own.
     */
    fun onSourceReconnected(input: PhysicalInput): Boolean {
        if (disconnectedInputId != input.id || !input.previewCandidate) return false
        disconnectedInputId = null
        if (lastInput?.id == input.id) lastInput = input
        if (released || paused || contentBlockedInputId == input.id) return false
        if (input.id != currentInputId && input.id != lastInput?.id) {
            return false
        }
        val state = _state.value
        return state is TvViewState.Disconnected ||
            state is TvViewState.ConnectionFailed
    }

    /** Clears the released/paused latches so [onTuneAttempt] can
     *  re-tune the last input. Callers check [resumeRefusal] first. */
    fun onResume(): PhysicalInput? {
        if (resumeRefusal() != null) return null
        released = false
        paused = false
        return lastInput
    }

    /** Idempotent: releasing twice keeps Released and the last
     *  input for an explicit later resume. */
    fun onRelease() {
        currentInputId = null
        paused = false
        released = true
        _state.value = TvViewState.Released
    }
}
