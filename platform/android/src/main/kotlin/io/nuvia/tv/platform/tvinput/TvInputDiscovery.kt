package io.nuvia.tv.platform.tvinput

import android.content.Context
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.isActive

/**
 * Public TIF discovery (Android layer). Copies public TvInputInfo facts
 * into the Android-free [RawTvInput] model; all classification lives in
 * RawTvInput.kt. No permission is declared or requested by this module
 * for listing inputs or tuning a passthrough input; see TVINPUT.md.
 * An error is [TvDiscoveryResult.Unavailable] with a non-blank reason,
 * never an empty Ready.
 */
class AndroidTvInputDiscovery(context: Context) {
    private val appContext = context.applicationContext

    /**
     * Re-queried on every use, never cached (NUV-NOI-011 lot B):
     * a TIF service absent at construction (early boot, OEM
     * restart) can appear later, and a vanished service must
     * surface as Unavailable/Unsupported on the next snapshot
     * instead of a stale manager failing forever.
     */
    /**
     * Absent service (streaming box) is Unsupported; a service
     * lookup that throws is Unavailable — the two must not
     * collapse (NUV-NOI-012), or a transient TIF failure would
     * be reported as "this device has no Live, ever".
     */
    private sealed interface ManagerProbe {
        data object Absent : ManagerProbe
        data class Failed(val reason: String) : ManagerProbe
        data class Present(val manager: TvInputManager) : ManagerProbe
    }

    private fun probeManager(): ManagerProbe = try {
        appContext.getSystemService(TvInputManager::class.java)
            ?.let { ManagerProbe.Present(it) } ?: ManagerProbe.Absent
    } catch (e: RuntimeException) {
        ManagerProbe.Failed(
            "service lookup: ${e.message ?: e.javaClass.simpleName}")
    }

    fun snapshot(): TvDiscoveryResult {
        val mgr = when (val probe = probeManager()) {
            ManagerProbe.Absent -> return TvDiscoveryResult.Unsupported
            is ManagerProbe.Failed ->
                return TvDiscoveryResult.Unavailable(probe.reason)
            is ManagerProbe.Present -> probe.manager
        }
        return readInputs(mgr)
    }

    private fun readInputs(mgr: TvInputManager): TvDiscoveryResult {
        return try {
            val infos = mgr.tvInputList
                ?: return TvDiscoveryResult.Unavailable("null input list")
            TvDiscoveryResult.Ready(infos.map { it.toRawTvInput(mgr).toPhysicalInput() })
        } catch (e: SecurityException) {
            TvDiscoveryResult.Unavailable("security: ${e.message ?: e.javaClass.simpleName}")
        } catch (e: RuntimeException) {
            TvDiscoveryResult.Unavailable("runtime: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    /**
     * Emits an initial snapshot, then a fresh snapshot on every public
     * TvInputManager callback (added/removed/updated/state/info). The
     * callback is unregistered when collection stops; collect only while
     * the host is started.
     */
    fun changes(): Flow<TvDiscoveryResult> = flow {
        while (currentCoroutineContext().isActive) {
            when (val probe = probeManager()) {
                ManagerProbe.Absent -> emit(TvDiscoveryResult.Unsupported)
                is ManagerProbe.Failed -> emit(TvDiscoveryResult.Unavailable(probe.reason))
                is ManagerProbe.Present -> {
                    val mgr = probe.manager
                    // Callbacks only invalidate the inventory. Serialize all binder queries
                    // off the main thread and read from the manager we actually registered.
                    val changes = Channel<Unit>(Channel.CONFLATED)
                    val callback = object : TvInputManager.TvInputCallback() {
                        override fun onInputAdded(inputId: String) { changes.trySend(Unit) }
                        override fun onInputRemoved(inputId: String) { changes.trySend(Unit) }
                        override fun onInputUpdated(inputId: String) { changes.trySend(Unit) }
                        override fun onInputStateChanged(inputId: String, state: Int) { changes.trySend(Unit) }
                        override fun onTvInputInfoUpdated(info: TvInputInfo) { changes.trySend(Unit) }
                    }
                    var registered = false
                    try {
                        try {
                            mgr.registerCallback(callback, android.os.Handler(android.os.Looper.getMainLooper()))
                            registered = true
                        } catch (e: RuntimeException) {
                            emit(TvDiscoveryResult.Unavailable("callback registration failed: " +
                                e.javaClass.simpleName))
                        }
                        while (registered && currentCoroutineContext().isActive) {
                            val result = readInputs(mgr)
                            emit(result)
                            if (result !is TvDiscoveryResult.Ready) break
                            changes.receive()
                        }
                    } finally {
                        changes.close()
                        if (registered) {
                            try { mgr.unregisterCallback(callback) }
                            catch (_: RuntimeException) { /* service already gone */ }
                        }
                    }
                }
            }
            delay(RETRY_DELAY_MS)
        }
    }.distinctUntilChanged { previous, next ->
        next !is TvDiscoveryResult.Ready && previous == next
    }.flowOn(Dispatchers.IO)

    private companion object {
        /** Probe cadence while TIF is absent/failing; collection
         *  cancellation stops it immediately. */
        const val RETRY_DELAY_MS = 2_000L
    }

    private fun TvInputInfo.toRawTvInput(mgr: TvInputManager): RawTvInput {
        val rawState = try {
            mgr.getInputState(id)
        } catch (e: RuntimeException) {
            null // query failed: connection UNKNOWN, never invented
        }
        // Failed isHidden query: hidden state unknown, never claimed
        // visible (NUV-NOI-010); eligibility becomes UNKNOWN.
        var hiddenKnown = true
        val hidden = try {
            isHidden(appContext)
        } catch (e: RuntimeException) {
            hiddenKnown = false
            false
        }
        val label = try {
            (loadCustomLabel(appContext) ?: loadLabel(appContext))?.toString()
        } catch (e: RuntimeException) {
            null
        }
        return RawTvInput(
            id = id,
            label = label,
            rawType = type,
            parentId = parentId,
            servicePackage = try {
                serviceInfo?.packageName
            } catch (e: RuntimeException) {
                null
            },
            isPassthrough = isPassthroughInput,
            isHidden = hidden,
            isHiddenKnown = hiddenKnown,
            rawConnectionState = rawState,
            tunerCount = tunerCount,
            extraText = try {
                extras?.keySet()?.joinToString(" ")
            } catch (e: RuntimeException) {
                null
            },
        )
    }
}
