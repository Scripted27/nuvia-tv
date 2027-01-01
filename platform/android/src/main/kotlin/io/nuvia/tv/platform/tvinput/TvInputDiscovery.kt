package io.nuvia.tv.platform.tvinput

import android.content.Context
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import io.nuvia.tv.model.CapabilityStatus
import io.nuvia.tv.model.ConnectionStatus
import io.nuvia.tv.model.DeviceCapabilities
import io.nuvia.tv.model.InputDiscovery
import io.nuvia.tv.model.InputKind
import io.nuvia.tv.model.LiveInput
import io.nuvia.tv.model.SettingsKind
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** Physical classification of a TIF input. TUNER does not by itself prove DVB/TNT. */
enum class PhysicalSourceKind {
    HDMI, VGA, DVI, DISPLAY_PORT, COMPONENT, COMPOSITE, SVIDEO, SCART, TUNER, OTHER
}

/** Only an explicit label/extra hint may name a tuner standard; otherwise UNKNOWN. */
enum class TunerStandardHint { UNKNOWN, DVB, TNT, ATSC, ISDB, DTMB }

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
    val connection: ConnectionStatus,
    val previewEligibility: CapabilityStatus,
    val tunerStandardHint: TunerStandardHint = TunerStandardHint.UNKNOWN,
    val tunerCount: Int = 0,
    val videoConfirmed: Boolean = false,
) {
    init { require(id.isNotBlank()) }

    /** Candidate for a preview attempt; not proof of video. */
    val previewCandidate: Boolean
        get() = isPassthrough && !isHidden &&
            connection == ConnectionStatus.CONNECTED &&
            previewEligibility == CapabilityStatus.AVAILABLE

    fun toLiveInput(): LiveInput = LiveInput(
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
        // OEM fallback is never claimed from discovery alone: it needs a
        // verified public intent/adapter on hardware (NUV-NOI-006).
        manufacturerFallback = CapabilityStatus.UNKNOWN,
    )
}

sealed interface TvDiscoveryResult {
    /** No TvInputManager service on this device (typical streaming box). */
    data object Unsupported : TvDiscoveryResult
    /** Service present but query failed/refused. Unknown is not unsupported. */
    data class Unavailable(val reason: String) : TvDiscoveryResult
    data class Ready(val inputs: List<PhysicalInput>) : TvDiscoveryResult

    fun toDeviceCapabilities(settings: Set<SettingsKind> = emptySet()): DeviceCapabilities =
        DeviceCapabilities(
            discovery = when (this) {
                Unsupported -> InputDiscovery.Unsupported
                is Unavailable -> InputDiscovery.Unavailable
                is Ready -> InputDiscovery.Ready(inputs.map { it.toLiveInput() })
            },
            settings = settings,
        )
}

fun classifyTvInputType(rawType: Int): PhysicalSourceKind = when (rawType) {
    TvInputInfo.TYPE_HDMI -> PhysicalSourceKind.HDMI
    TvInputInfo.TYPE_VGA -> PhysicalSourceKind.VGA
    TvInputInfo.TYPE_DVI -> PhysicalSourceKind.DVI
    TvInputInfo.TYPE_DISPLAY_PORT -> PhysicalSourceKind.DISPLAY_PORT
    TvInputInfo.TYPE_COMPONENT -> PhysicalSourceKind.COMPONENT
    TvInputInfo.TYPE_COMPOSITE -> PhysicalSourceKind.COMPOSITE
    TvInputInfo.TYPE_SVIDEO -> PhysicalSourceKind.SVIDEO
    TvInputInfo.TYPE_SCART -> PhysicalSourceKind.SCART
    TvInputInfo.TYPE_TUNER -> PhysicalSourceKind.TUNER
    else -> PhysicalSourceKind.OTHER
}

fun connectionStatusOf(inputState: Int): ConnectionStatus = when (inputState) {
    TvInputManager.INPUT_STATE_CONNECTED -> ConnectionStatus.CONNECTED
    TvInputManager.INPUT_STATE_CONNECTED_STANDBY -> ConnectionStatus.STANDBY
    TvInputManager.INPUT_STATE_DISCONNECTED -> ConnectionStatus.DISCONNECTED
    else -> ConnectionStatus.UNKNOWN
}

/**
 * Preview eligibility from public facts only. Passthrough + visible +
 * connected is a candidate (AVAILABLE = may attempt, not video proven).
 * A tuner is not previewable through the passthrough path; channel tuning
 * or OEM cooperation is a separate, unapproved step.
 */
fun previewEligibilityOf(
    isPassthrough: Boolean,
    isHidden: Boolean,
    kind: PhysicalSourceKind,
    connection: ConnectionStatus,
): CapabilityStatus = when {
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

/**
 * Public TIF discovery. No permission is declared or requested by this
 * module for listing inputs or tuning a passthrough input; see TVINPUT.md.
 */
class AndroidTvInputDiscovery(context: Context) {
    private val appContext = context.applicationContext
    private val manager: TvInputManager? =
        appContext.getSystemService(TvInputManager::class.java)

    fun snapshot(): TvDiscoveryResult {
        val mgr = manager ?: return TvDiscoveryResult.Unsupported
        return try {
            val infos = mgr.tvInputList ?: return TvDiscoveryResult.Unavailable("null input list")
            TvDiscoveryResult.Ready(infos.map { it.toPhysicalInput(mgr) })
        } catch (e: SecurityException) {
            TvDiscoveryResult.Unavailable("security: ${e.message}")
        } catch (e: RuntimeException) {
            TvDiscoveryResult.Unavailable("runtime: ${e.message}")
        }
    }

    /**
     * Emits an initial snapshot, then a fresh snapshot on every public
     * TvInputManager callback (added/removed/updated/state/info). The
     * callback is unregistered when collection stops; collect only while
     * the host is started.
     */
    fun changes(): Flow<TvDiscoveryResult> = callbackFlow {
        val mgr = manager
        if (mgr == null) {
            trySend(TvDiscoveryResult.Unsupported)
            awaitClose { }
            return@callbackFlow
        }
        val callback = object : TvInputManager.TvInputCallback() {
            override fun onInputAdded(inputId: String) { trySend(snapshot()) }
            override fun onInputRemoved(inputId: String) { trySend(snapshot()) }
            override fun onInputUpdated(inputId: String) { trySend(snapshot()) }
            override fun onInputStateChanged(inputId: String, state: Int) { trySend(snapshot()) }
            override fun onTvInputInfoUpdated(info: TvInputInfo) { trySend(snapshot()) }
        }
        trySend(snapshot())
        mgr.registerCallback(callback, android.os.Handler(android.os.Looper.getMainLooper()))
        awaitClose { mgr.unregisterCallback(callback) }
    }

    private fun TvInputInfo.toPhysicalInput(mgr: TvInputManager): PhysicalInput {
        val kind = classifyTvInputType(type)
        val connection = try {
            connectionStatusOf(mgr.getInputState(id))
        } catch (e: RuntimeException) {
            ConnectionStatus.UNKNOWN
        }
        val hidden = try { isHidden(appContext) } catch (e: RuntimeException) { false }
        val label = try {
            (loadCustomLabel(appContext) ?: loadLabel(appContext))?.toString()
        } catch (e: RuntimeException) {
            null
        }
        return PhysicalInput(
            id = id,
            label = label,
            kind = kind,
            rawType = type,
            parentId = parentId,
            servicePackage = serviceInfo?.packageName,
            isPassthrough = isPassthroughInput,
            isHidden = hidden,
            connection = connection,
            previewEligibility = previewEligibilityOf(isPassthroughInput, hidden, kind, connection),
            tunerStandardHint = if (kind == PhysicalSourceKind.TUNER) {
                tunerStandardHintOf(label, extras?.keySet()?.joinToString(" "))
            } else {
                TunerStandardHint.UNKNOWN
            },
            tunerCount = tunerCount,
            videoConfirmed = false,
        )
    }
}
