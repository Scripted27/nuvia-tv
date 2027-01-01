package io.nuvia.tv.platform.tvinput

import android.content.Context
import android.media.tv.TvContentRating
import android.media.tv.TvView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Passthrough TvView prototype session (NUV-NOI-005), for the generic
 * video slot owned by Pistache (frame/focus) and Amande (adaptive UI):
 * the host embeds [view] in that slot; this class owns only the Android
 * session lifecycle. Candidate != confirmed video: [state] reaches
 * VIDEO_AVAILABLE solely via onVideoAvailable. Protected content reported
 * blocked by the system stays CONTENT_BLOCKED — no HDCP/DRM workaround.
 *
 * Lifecycle contract: [start] on a CANDIDATE source only, [release] when
 * the home surface is hidden or the source disappears; release mutes and
 * resets the TvView so no audio/video survives in the background, and is
 * idempotent. A released session can be started again.
 */
class TvViewSession(context: Context) {

    val view: TvView = TvView(context)

    private val _state = MutableStateFlow(VideoConfirmation.NOT_STARTED)
    val state: StateFlow<VideoConfirmation> = _state.asStateFlow()

    private val _currentInputId = MutableStateFlow<String?>(null)
    val currentInputId: StateFlow<String?> = _currentInputId.asStateFlow()

    /** Last onVideoUnavailable reason (TvInputManager constant), if any. */
    private val _unavailableReason = MutableStateFlow<Int?>(null)
    val unavailableReason: StateFlow<Int?> = _unavailableReason.asStateFlow()

    init {
        view.setCallback(object : TvView.TvInputCallback() {
            override fun onVideoAvailable(inputId: String) {
                if (inputId == _currentInputId.value) {
                    _unavailableReason.value = null
                    _state.value = VideoConfirmation.VIDEO_AVAILABLE
                }
            }
            override fun onVideoUnavailable(inputId: String, reason: Int) {
                if (inputId == _currentInputId.value) {
                    _unavailableReason.value = reason
                    _state.value = VideoConfirmation.VIDEO_UNAVAILABLE
                }
            }
            override fun onContentBlocked(
                inputId: String,
                rating: TvContentRating,
            ) {
                if (inputId == _currentInputId.value) {
                    _state.value = VideoConfirmation.CONTENT_BLOCKED
                }
            }
            override fun onContentAllowed(inputId: String) {
                if (inputId == _currentInputId.value &&
                    _state.value == VideoConfirmation.CONTENT_BLOCKED
                ) {
                    _state.value = VideoConfirmation.TUNING
                }
            }
            override fun onDisconnected(inputId: String) {
                if (inputId == _currentInputId.value) {
                    _state.value = VideoConfirmation.DISCONNECTED
                }
            }
            override fun onConnectionFailed(inputId: String) {
                if (inputId == _currentInputId.value) {
                    _state.value = VideoConfirmation.CONNECTION_FAILED
                }
            }
        })
    }

    /**
     * Attempt passthrough preview. Refuses non-candidates (tuner/unknown)
     * instead of guessing: returns false and leaves state untouched.
     */
    fun start(source: PhysicalSource, volume: Float = 0f): Boolean {
        if (!source.previewCandidate) return false
        _currentInputId.value = source.id
        _unavailableReason.value = null
        _state.value = VideoConfirmation.TUNING
        view.setStreamVolume(volume.coerceIn(0f, 1f))
        // Passthrough inputs tune with a null channel URI (public TIF).
        view.tune(source.id, null)
        return true
    }

    fun setVolume(volume: Float) {
        if (_currentInputId.value != null) {
            view.setStreamVolume(volume.coerceIn(0f, 1f))
        }
    }

    /** Mute + reset; safe to call repeatedly and from onStop/onDestroy. */
    fun release() {
        if (_currentInputId.value == null &&
            _state.value == VideoConfirmation.RELEASED
        ) return
        try { view.setStreamVolume(0f) } catch (_: RuntimeException) { }
        try { view.reset() } catch (_: RuntimeException) { }
        _currentInputId.value = null
        _unavailableReason.value = null
        _state.value = VideoConfirmation.RELEASED
    }
}
