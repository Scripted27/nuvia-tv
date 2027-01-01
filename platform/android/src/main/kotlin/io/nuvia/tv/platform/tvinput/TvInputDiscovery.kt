package io.nuvia.tv.platform.tvinput

import android.content.Context
import android.media.tv.TvInputManager
import android.os.Handler
import android.os.Looper
import io.nuvia.tv.model.DeviceCapabilities
import io.nuvia.tv.model.DeviceCapabilityProvider
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * Public TIF discovery (NUV-NOI-005). No permission is declared or needed
 * for TvInputManager.getTvInputList()/getInputState() or passthrough
 * TvView tuning; tuner channel access would need READ_TV_LISTINGS and is
 * deliberately not requested (see TVINPUT.md). No hidden API, no OEM
 * bypass, no HDCP/DRM circumvention: protected content stays blocked by
 * the system and is reported as such by the session layer.
 */
class TvInputDiscovery(context: Context) : DeviceCapabilityProvider {

    private val appContext = context.applicationContext

    private fun manager(): TvInputManager? =
        appContext.getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager

    /**
     * One-shot inventory. Manager absent -> Unsupported (box class);
     * query throwing (SecurityException etc.) -> Unavailable, never an
     * empty list in disguise; empty list -> Ready(empty), Live hidden.
     */
    fun discover(): DiscoveryOutcome {
        val manager = manager() ?: return DiscoveryOutcome.Unsupported
        return try {
            val sources = manager.tvInputList.orEmpty()
                .filter { it.id.isNotBlank() }
                .map { info ->
                    RawTvInput(
                        id = info.id,
                        type = info.type,
                        label = runCatching {
                            info.loadCustomLabel(appContext)?.toString()
                                ?: info.loadLabel(appContext)?.toString()
                        }.getOrNull(),
                        passthrough = info.isPassthroughInput,
                        inputState = runCatching {
                            manager.getInputState(info.id)
                        }.getOrNull(),
                        hidden = runCatching { info.isHidden(appContext) }
                            .getOrDefault(false),
                    ).toPhysicalSource()
                }
            DiscoveryOutcome.Ready(sources)
        } catch (e: SecurityException) {
            DiscoveryOutcome.Unavailable
        } catch (e: RuntimeException) {
            DiscoveryOutcome.Unavailable
        }
    }

    override suspend fun snapshot(): DeviceCapabilities =
        discover().toDeviceCapabilities()

    /**
     * Live inventory: emits the current outcome, then a fresh one on every
     * TvInputCallback event (added/removed/updated/state changed). The
     * callback is unregistered when collection stops; nothing is held
     * while the host is hidden if the host stops collecting.
     */
    fun observe(): Flow<DiscoveryOutcome> = callbackFlow {
        val manager = manager()
        if (manager == null) {
            trySend(DiscoveryOutcome.Unsupported)
            close()
            return@callbackFlow
        }
        trySend(discover())
        val callback = object : TvInputManager.TvInputCallback() {
            override fun onInputAdded(inputId: String) { trySend(discover()) }
            override fun onInputRemoved(inputId: String) { trySend(discover()) }
            override fun onInputUpdated(inputId: String) { trySend(discover()) }
            override fun onInputStateChanged(inputId: String, state: Int) {
                trySend(discover())
            }
            override fun onTvInputInfoUpdated(
                inputInfo: android.media.tv.TvInputInfo,
            ) { trySend(discover()) }
        }
        manager.registerCallback(callback, Handler(Looper.getMainLooper()))
        awaitClose { manager.unregisterCallback(callback) }
    }
}
