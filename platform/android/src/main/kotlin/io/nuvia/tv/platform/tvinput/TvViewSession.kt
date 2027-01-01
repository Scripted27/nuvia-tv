package io.nuvia.tv.platform.tvinput

import android.content.Context
import android.media.tv.TvContract
import android.media.tv.TvView
import android.os.Build
import android.view.View
import kotlinx.coroutines.flow.StateFlow

/**
 * Passthrough TvView prototype (NUV-NOI-005, completed NUV-NOI-006,
 * hardened NUV-NOI-011 lot B).
 * The host (Amande UI in the generic Pistache video slot) attaches
 * [view]; this class owns only the TIF session lifecycle. Typed refusals
 * and the lifecycle [StateFlow] live in the pure [TvViewStateMachine].
 * No HDCP/DRM/CAS bypass: protected reasons surface as
 * [VideoRestriction.PROTECTED_CAS] and playback stops there.
 *
 * Lifecycle contract: call [release] when home is hidden (ADR: release
 * video/audio), [pause] for a transient overlay, [resume] to re-tune the
 * last input. After [release], [tune] refuses until [resume]/new session.
 *
 * Hardening (NOI-011): every view call is failure-contained — a TIF
 * service that vanishes mid-tune surfaces as ConnectionFailed, never
 * a crash; disconnect/blocked/failed events mute and hide the surface
 * immediately so audio never outlives its source; switching sources
 * resets the previous session before tuning the next; [release] is
 * idempotent, detaches the callback and frees video+audio; a source
 * that disconnected while paused is not blindly re-tuned on resume.
 * Below API 36 (MiBox API 34, minSdk 24) pause is mute + hide, the
 * documented Android 14 fallback — setVideoFrozen is never called.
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

    /** Best-effort view call: a vanishing TIF service must
     *  never crash pause/release/switch paths. */
    private inline fun safely(block: () -> Unit) {
        try { block() } catch (e: RuntimeException) { /* contained */ }
    }

    private var callbackAttached = false
    private var released = false

    private fun callbackFor(generation: Long) = object : TvView.TvInputCallback() {
        private fun emit(event: TvViewEvent) {
            // Stale-generation callbacks are dropped even for the
            // same TvInput id (rapid HDMI1 -> HDMI2 -> HDMI1).
            if (machine.accepts(generation, event)) {
                this@PassthroughTvViewSession.emit(event)
            }
        }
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
    }

    private fun attachCallback() {
        view.setCallback(callbackFor(machine.tuneGeneration))
        callbackAttached = true
    }

    private fun detachCallback() {
        if (!callbackAttached) return
        safely { view.setCallback(null) }
        callbackAttached = false
    }

    private fun emit(event: TvViewEvent) {
        if (!machine.accepts(event)) return
        machine.onEvent(event)
        // Audio/video must not outlive the source: on disconnect,
        // connection failure or content block, silence and hide
        // immediately (the machine already recorded the state).
        val eventInputId = when (event) {
            is TvViewEvent.Disconnected -> event.inputId
            is TvViewEvent.ConnectionFailed -> event.inputId
            is TvViewEvent.ContentBlocked -> event.inputId
            else -> null
        }
        if (eventInputId != null &&
            (eventInputId == machine.currentInputId ||
                eventInputId == machine.disconnectedInputId)) {
            silenceAndHide()
            safely { view.visibility = View.INVISIBLE }
        }
        onEvent(event)
    }

    private fun silenceAndHide() {
        safely { view.setStreamVolume(0.0f) }
        safely { setFrozen(true) }
    }

    /**
     * Freeze/unfreeze without ever calling an API the device lacks
     * (NUV-NOI-010): native setVideoFrozen is API 36+ only; below
     * that (MiBox API 34, minSdk 24) pause mutes and hides the
     * surface, tune/resume shows it again. The SDK check is the
     * gate — the API-36 call is unreachable on older devices.
     */
    private fun setFrozen(frozen: Boolean) {
        when (videoFreezeMode(Build.VERSION.SDK_INT)) {
            VideoFreezeMode.NATIVE_API36 -> view.setVideoFrozen(frozen)
            VideoFreezeMode.HIDE_AND_MUTE_FALLBACK ->
                view.visibility = if (frozen) View.INVISIBLE else View.VISIBLE
        }
    }

    /** Null on tune attempted; otherwise the exact refusal. Video is not yet proven. */
    fun tune(input: PhysicalInput): TuneRefusal? {
        val previousId = machine.currentInputId
        val refusal = machine.onTuneAttempt(input)
        if (refusal != null) return refusal
        released = false
        return try {
            // Rapid source switch: free the previous session's
            // video/audio before tuning the next input, so two
            // sources never overlap.
            if (previousId != null && previousId != input.id) {
                safely { view.setStreamVolume(0.0f) }
                view.reset()
            }
            attachCallback()
            view.visibility = View.VISIBLE
            view.setStreamVolume(1.0f)
            setFrozen(false)
            view.tune(input.id, TvContract.buildChannelUriForPassthroughInput(input.id))
            null
        } catch (e: RuntimeException) {
            // TIF service unavailable/refusing mid-tune: typed
            // failure state, silenced surface, no crash. A later
            // explicit reconnection + tune recovers the session.
            emit(TvViewEvent.ConnectionFailed(input.id))
            TuneRefusal.NOT_ELIGIBLE
        }
    }

    /** Transient overlay: silence + freeze (or hide fallback), session kept. */
    fun pause() {
        if (released) return
        // Repeated pause is a no-op state-wise and re-asserts
        // silence + hidden surface every time.
        machine.onPause()
        silenceAndHide()
        safely { view.visibility = View.INVISIBLE }
    }

    /** Re-tune the last input after pause/release; null refusal = attempted. */
    fun resume(): TuneRefusal? {
        // Already tuning/playing and neither paused nor released:
        // repeated resume must not re-tune or reset the session.
        if (!released && !machine.isPaused &&
            machine.currentInputId != null &&
            machine.state.value !is TvViewState.Disconnected &&
            machine.state.value !is TvViewState.ConnectionFailed &&
            machine.state.value !is TvViewState.ContentBlocked
        ) return null
        machine.resumeRefusal()?.let { refusal ->
            // Disconnected or content-blocked while paused: stay
            // paused, do not re-tune a stale/blocked snapshot and
            // never restore volume into blocked content.
            if (refusal == TuneRefusal.NOT_CONNECTED ||
                refusal == TuneRefusal.CONTENT_BLOCKED) return refusal
            if (machine.lastInput == null) return refusal
        }
        val input = machine.onResume() ?: return TuneRefusal.NOT_ELIGIBLE
        released = false
        return tune(input)
    }

    /**
     * Explicit reconnection of a stable TvInput id, from discovery:
     * re-tunes only when the machine says this exact input should
     * come back now (current/last, freshly eligible, not paused,
     * not released). Returns true when a re-tune was attempted.
     */
    fun onSourceReconnected(input: PhysicalInput): Boolean {
        if (!machine.onSourceReconnected(input)) return false
        return tune(input) == null
    }

    /** Home hidden / host destroyed: silence and release the TIF session. */
    fun release() {
        // Idempotent and unconditional (NUV-NOI-012): repeated
        // release, or release after a refused tune attempt that
        // overwrote the visible state, always ends Released with
        // no residual session, callback, volume or surface.
        released = true
        machine.onRelease()
        safely { view.setStreamVolume(0.0f) }
        safely { view.visibility = View.INVISIBLE }
        safely { view.reset() }
        detachCallback()
    }
}
