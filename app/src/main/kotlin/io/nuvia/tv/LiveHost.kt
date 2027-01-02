package io.nuvia.tv

import android.view.ViewGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import io.nuvia.design.core.EngineMediaSurfaceKind
import io.nuvia.design.core.EngineRenderProfileTokens
import io.nuvia.design.core.RenderCapabilities
import io.nuvia.tv.feature.live.LiveHostSessionProjection as Projection
import io.nuvia.tv.feature.live.*
import io.nuvia.tv.model.DeviceCapabilities
import io.nuvia.tv.model.LiveInput
import io.nuvia.tv.platform.tvinput.*

internal fun mediaState(id: String, state: TvViewState): LiveSessionState {
    val projected = when (state) {
        TvViewState.Idle -> Projection.Idle
        TvViewState.Released -> Projection.Released
        is TvViewState.Tuning -> Projection.Tuning(state.inputId)
        is TvViewState.VideoAvailable -> Projection.VideoAvailable(state.inputId, state.width, state.height)
        is TvViewState.VideoUnavailable -> Projection.VideoUnavailable(state.inputId,
            LiveVideoRestriction.valueOf(state.restriction.name))
        is TvViewState.Disconnected -> Projection.Disconnected(state.inputId)
        is TvViewState.ConnectionFailed -> Projection.ConnectionFailed(state.inputId)
        is TvViewState.ContentBlocked -> Projection.ContentBlocked(state.inputId)
        is TvViewState.Paused -> Projection.Paused(state.inputId)
        is TvViewState.Refused -> when (state.refusal) {
            TuneRefusal.CONTENT_BLOCKED -> Projection.ContentBlocked(state.inputId)
            TuneRefusal.HIDDEN -> Projection.Refused(state.inputId, LiveTuneRefusal.HIDDEN)
            TuneRefusal.NOT_CONNECTED -> Projection.Refused(state.inputId, LiveTuneRefusal.NOT_CONNECTED)
            TuneRefusal.NOT_ELIGIBLE -> Projection.Refused(state.inputId, LiveTuneRefusal.NOT_ELIGIBLE)
            TuneRefusal.NOT_PASSTHROUGH -> Projection.Refused(state.inputId, LiveTuneRefusal.NOT_PASSTHROUGH)
            TuneRefusal.RELEASED -> Projection.Refused(state.inputId, LiveTuneRefusal.RELEASED)
        }
    }
    val session = liveSessionForHostProjection(projected)
    val source = session.sessionInputId()
    return if (source != null && source != id) LiveSessionState.Loading(id) else session
}

internal fun liveSources(inputs: List<PhysicalInput>) = inputs.associate { source ->
    source.id to LiveSourceUi(
        input = source.toLiveInput(), label = source.label,
        previewCandidate = source.previewCandidate,
        hidden = source.isHidden.takeIf { source.isHiddenKnown },
        passthrough = source.isPassthrough,
    )
}

@Composable
internal fun LiveHost(inputs: List<PhysicalInput>, capabilities: DeviceCapabilities, foreground: Boolean,
    profile: EngineRenderProfileTokens, renderCaps: RenderCapabilities) {
    val context = LocalContext.current
    var selected by remember { mutableStateOf<String?>(null) }
    var requested by remember { mutableStateOf<String?>(null) }
    var failure by remember { mutableStateOf<LiveSessionState?>(null) }
    val input = inputs.firstOrNull { it.id == requested && it.previewCandidate && foreground }
    val session = remember(input?.id) {
        if (input == null) null else try { PassthroughTvViewSession(context) }
        catch (_: RuntimeException) { null }
    }
    DisposableEffect(session) {
        onDispose { try { session?.release() } catch (_: RuntimeException) { } }
    }
    LaunchedEffect(session, input?.id, requested) {
        val id = requested ?: return@LaunchedEffect
        if (input == null || session == null) {
            failure = if (foreground) LiveSessionState.Unavailable(LiveUnavailableReason.PLATFORM_UNAVAILABLE, id) else null
            requested = null
        } else try {
            session.tune(input)
        } catch (_: RuntimeException) {
            failure = LiveSessionState.Error(id, LiveUnavailableReason.CONNECTION_FAILED)
            requested = null
        }
    }
    val state = if (session != null && input != null) {
        mediaState(input.id, session.state.collectAsState().value)
    } else failure ?: LiveSessionState.Idle
    LaunchedEffect(state) {
        if (session != null && state !is LiveSessionState.Idle && !state.showsWindow()) {
            failure = state
            requested = null
        }
    }
    val start: (LiveInput) -> Unit = { failure = null; selected = it.id; requested = it.id }
    LiveSection(
        state = resolveLiveUiState(capabilities, state, selected, liveSources(inputs)),
        requestInitialFocus = true,
        renderProfile = profile, renderCapabilities = renderCaps,
        videoSurfaceKind = EngineMediaSurfaceKind.SURFACE_VIEW,
        modifier = Modifier.verticalScroll(rememberScrollState()),
        onSelectInput = { requested = null; failure = null; selected = it.id },
        onStartPreview = start, onRetry = start,
        onStopPreview = { requested = null; failure = null },
        videoSlot = { source, modifier ->
            if (session != null && source.id == input?.id) {
                AndroidView(
                    factory = {
                        (session.view.parent as? ViewGroup)?.removeView(session.view)
                        session.view
                    },
                    modifier = modifier,
                )
            }
        },
    )
}
