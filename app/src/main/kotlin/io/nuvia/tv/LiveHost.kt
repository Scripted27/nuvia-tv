package io.nuvia.tv

import android.view.ViewGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import io.nuvia.design.core.EngineMediaState
import io.nuvia.design.ui.EngineMediaFrame
import io.nuvia.tv.feature.live.*
import io.nuvia.tv.model.DeviceCapabilities
import io.nuvia.tv.model.LiveInput
import io.nuvia.tv.platform.tvinput.*

internal fun mediaState(id: String, state: TvViewState): LiveSessionState = when (state) {
    is TvViewState.VideoAvailable -> if (state.inputId == id)
        LiveSessionState.Playing(id, state.width, state.height) else LiveSessionState.Loading(id)
    is TvViewState.ContentBlocked -> LiveSessionState.Blocked(id)
    is TvViewState.Disconnected -> LiveSessionState.Disconnected(id)
    is TvViewState.ConnectionFailed -> LiveSessionState.Error(id, LiveUnavailableReason.CONNECTION_FAILED)
    is TvViewState.Refused -> LiveSessionState.Unavailable(LiveUnavailableReason.PREVIEW_NOT_ELIGIBLE, id)
    is TvViewState.VideoUnavailable -> when (state.restriction) {
        VideoRestriction.TUNING -> LiveSessionState.Loading(id)
        VideoRestriction.BUFFERING -> LiveSessionState.Loading(id, LiveLoadingPhase.BUFFERING)
        VideoRestriction.PROTECTED_CAS -> LiveSessionState.Unavailable(LiveUnavailableReason.PROTECTED_CONTENT, id)
        else -> LiveSessionState.Unavailable(LiveUnavailableReason.VIDEO_UNAVAILABLE, id)
    }
    else -> LiveSessionState.Loading(id)
}

@Composable
internal fun LiveHost(inputs: List<PhysicalInput>, capabilities: DeviceCapabilities, foreground: Boolean) {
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
        if (session != null && !state.showsWindow()) {
            failure = state
            requested = null
        }
    }
    val start: (LiveInput) -> Unit = { failure = null; selected = it.id; requested = it.id }
    LiveSection(
        state = resolveLiveUiState(capabilities, state, selected),
        modifier = Modifier.verticalScroll(rememberScrollState()),
        onSelectInput = { requested = null; failure = null; selected = it.id },
        onStartPreview = start, onRetry = start,
        onStopPreview = { requested = null; failure = null },
        videoSlot = { source, modifier ->
            if (session != null && source.id == input?.id) {
                EngineMediaFrame(
                    state = if (state is LiveSessionState.Playing) EngineMediaState.PRESENTING else EngineMediaState.LOADING,
                    contentDescription = liveInputLabel(source),
                    factory = {
                        (session.view.parent as? ViewGroup)?.removeView(session.view)
                        session.view
                    },
                    modifier = modifier, focusable = false,
                )
            }
        },
    )
}
