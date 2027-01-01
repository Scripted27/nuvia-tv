package io.nuvia.tv.platform.tvinput

import android.content.Context
import android.media.tv.TvContract
import android.media.tv.TvView
import kotlinx.coroutines.flow.StateFlow

/**
 * Passthrough TvView prototype (NUV-NOI-005, completed NUV-NOI-006).
 * The host (Amande UI in the generic Pistache video slot) attaches
 * [view]; this class owns only the TIF session lifecycle. Typed refusals
 * and the lifecycle [StateFlow] live in the pure [TvViewStateMachine].
 * No HDCP/DRM/CAS bypass: protected reasons surface as
 * [VideoRestriction.PROTECTED_CAS] and playback stops there.
 *
 * Lifecycle contract: call [release] when home is hidden (ADR: release
 * video/audio), [pause] for a transient overlay, [resume] to re-tune the
 * last input. After [release], [tune] refuses until [resume]/new session.
 */
class PassthroughTvViewSession(
    context: Context,
    private val onEvent: (TvViewEvent) -> Unit = {},
) {
    val view: TvView = TvView(context)

    private val machine = TvViewStateMachine()

    /** Observable lifecycle state for the host UI. */
    val state: StateFlow<TvViewState> = machine.state

    val currentInputId: String? get() = machine.currentInputId
    val videoConfirmed: Boolean get() = machine.videoConfirmed

    init {
        view.setCallback(object : TvView.TvInputCallback() {
            override fun onVideoAvailable(inputId: String) =
                emit(TvViewEvent.VideoAvailable(inputId))
            override fun onVideoUnavailable(inputId: String, reason: Int) =
                emit(TvViewEvent.VideoUnavailable(
                    inputId, videoRestrictionOf(reason), reason))
            override fun onVideoSizeChanged(inputId: String, width: Int, height: Int) =
                emit(TvViewEvent.VideoSizeChanged(inputId, width, height))
            override fun onDisconnected(inputId: String) =
                emit(TvViewEvent.Disconnected(inputId))
            override fun onConnectionFailed(inputId: String) =
                emit(TvViewEvent.ConnectionFailed(inputId))
            override fun onContentBlocked(
                inputId: String,
                rating: android.media.tv.TvContentRating,
            ) = emit(TvViewEvent.ContentBlocked(inputId))
            override fun onContentAllowed(inputId: String) =
                emit(TvViewEvent.ContentAllowed(inputId))
        })
    }

    private fun emit(event: TvViewEvent) {
        machine.onEvent(event)
        onEvent(event)
    }

    /** Null on tune attempted; otherwise the exact refusal. Video is not yet proven. */
    fun tune(input: PhysicalInput): TuneRefusal? {
        val refusal = machine.onTuneAttempt(input)
        if (refusal != null) return refusal
        view.setStreamVolume(1.0f)
        if (android.os.Build.VERSION.SDK_INT >= 36) view.setVideoFrozen(false)
        view.tune(input.id, TvContract.buildChannelUriForPassthroughInput(input.id))
        return null
    }

    /** Transient overlay: silence + freeze, session kept. */
    fun pause() {
        machine.onPause()
        view.setStreamVolume(0.0f)
        if (android.os.Build.VERSION.SDK_INT >= 36) view.setVideoFrozen(true) else view.reset()
    }

    /** Re-tune the last input after pause/release; null refusal = attempted. */
    fun resume(): TuneRefusal? {
        val input = machine.onResume() ?: return TuneRefusal.NOT_ELIGIBLE
        return tune(input)
    }

    /** Home hidden / host destroyed: silence and release the TIF session. */
    fun release() {
        machine.onRelease()
        view.setStreamVolume(0.0f)
        view.reset()
    }
}
