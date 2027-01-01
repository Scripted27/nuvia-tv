package io.nuvia.tv.platform.tvinput

import android.content.Context
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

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
    fun changes(): Flow<TvDiscoveryResult> = callbackFlow {
        // Recovery inside an open collection (NUV-NOI-012): if the
        // TIF service is absent, failing, or refuses callback
        // registration at collection start, keep probing while
        // collected and register as soon as it appears — the host
        // does not have to restart collection to recover. Stopping
        // collection cancels the probe and unregisters exactly once.
        var registeredManager: TvInputManager? = null
        var registeredCallback: TvInputManager.TvInputCallback? = null
        var lastEmitted: TvDiscoveryResult? = null
        fun emit(result: TvDiscoveryResult) {
            // Dedupe only the retry states so a failing/absent
            // service does not spam the collector every probe;
            // Ready snapshots always emit (fresh inventory).
            if (result is TvDiscoveryResult.Ready || result != lastEmitted) {
                lastEmitted = result
                trySend(result)
            }
        }
        val probeJob = launch {
            while (isActive && registeredManager == null) {
                when (val probe = probeManager()) {
                    ManagerProbe.Absent ->
                        emit(TvDiscoveryResult.Unsupported)
                    is ManagerProbe.Failed ->
                        emit(TvDiscoveryResult.Unavailable(probe.reason))
                    is ManagerProbe.Present -> {
                        val mgr = probe.manager
                        val callback =
                            object : TvInputManager.TvInputCallback() {
                                override fun onInputAdded(inputId: String) {
                                    emit(snapshot())
                                }
                                override fun onInputRemoved(inputId: String) {
                                    emit(snapshot())
                                }
                                override fun onInputUpdated(inputId: String) {
                                    emit(snapshot())
                                }
                                override fun onInputStateChanged(
                                    inputId: String, state: Int,
                                ) { emit(snapshot()) }
                                override fun onTvInputInfoUpdated(
                                    info: TvInputInfo,
                                ) { emit(snapshot()) }
                            }
                        try {
                            // Register before the first snapshot so
                            // no change is lost between snapshot and
                            // registration.
                            mgr.registerCallback(
                                callback,
                                android.os.Handler(
                                    android.os.Looper.getMainLooper()))
                            registeredManager = mgr
                            registeredCallback = callback
                            emit(snapshot())
                        } catch (e: RuntimeException) {
                            emit(TvDiscoveryResult.Unavailable(
                                "callback registration failed: " +
                                    e.javaClass.simpleName))
                        }
                    }
                }
                if (registeredManager == null) delay(RETRY_DELAY_MS)
            }
        }
        awaitClose {
            probeJob.cancel()
            val mgr = registeredManager
            val callback = registeredCallback
            if (mgr != null && callback != null) {
                try {
                    mgr.unregisterCallback(callback)
                } catch (e: RuntimeException) { /* already gone */ }
            }
        }
    }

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
