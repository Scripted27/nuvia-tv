package io.nuvia.tv.platform.tvinput

import android.content.Context
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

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
    private fun manager(): TvInputManager? = try {
        appContext.getSystemService(TvInputManager::class.java)
    } catch (e: RuntimeException) {
        null
    }

    fun snapshot(): TvDiscoveryResult {
        val mgr = manager() ?: return TvDiscoveryResult.Unsupported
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
        val mgr = manager()
        if (mgr == null) {
            // Unsupported now; recollecting after the service
            // appears recovers (manager is never cached).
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
        val registered = try {
            mgr.registerCallback(
                callback,
                android.os.Handler(android.os.Looper.getMainLooper()))
            true
        } catch (e: RuntimeException) {
            // Registration refused: report Unavailable, keep the
            // flow alive for the initial snapshot already sent,
            // never crash the collector.
            trySend(TvDiscoveryResult.Unavailable(
                "callback registration failed: ${e.javaClass.simpleName}"))
            false
        }
        awaitClose {
            if (registered) {
                try {
                    mgr.unregisterCallback(callback)
                } catch (e: RuntimeException) { /* already gone */ }
            }
        }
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
