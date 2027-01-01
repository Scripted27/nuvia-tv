package io.nuvia.tv.platform.oem

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.input.InputManager
import android.os.Build
import android.view.InputDevice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/**
 * NUV-NOI-009 — Android trigger sources for [CapabilityOrchestrator].
 *
 * Public APIs only, no extra permission: package broadcasts,
 * screen on/off, USB attach/detach broadcasts and
 * [InputManager.InputDeviceListener] for peripherals. HOME return,
 * settings return, startup and role change have no reliable public
 * broadcast: the host activity calls
 * [CapabilityOrchestrator.refresh] with HOME_RETURN /
 * SETTINGS_RETURN / STARTUP / ROLE_CHANGED from its lifecycle
 * (onResume / role-request result), which is the source of truth
 * for those events — documented in ORCHESTRATION.md.
 *
 * Receivers/listeners live only while collected and are always
 * unregistered on cancellation — including when registration
 * itself partially fails (whatever succeeded is released, then
 * the failure propagates). Triggers are conflated: a burst
 * (install + change + wake) collapses to the latest refresh and
 * probes are serialized inside the orchestrator.
 */
fun Context.capabilityTriggers(): Flow<CapabilityTrigger> = callbackFlow {
    fun makeReceiver() = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val trigger = when (intent?.action) {
                Intent.ACTION_PACKAGE_ADDED ->
                    if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) {
                        CapabilityTrigger.PACKAGE_CHANGED
                    } else {
                        CapabilityTrigger.PACKAGE_INSTALLED
                    }
                Intent.ACTION_PACKAGE_REMOVED ->
                    if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) {
                        CapabilityTrigger.PACKAGE_CHANGED
                    } else {
                        CapabilityTrigger.PACKAGE_REMOVED
                    }
                Intent.ACTION_PACKAGE_CHANGED,
                Intent.ACTION_PACKAGE_REPLACED,
                -> CapabilityTrigger.PACKAGE_CHANGED
                Intent.ACTION_SCREEN_OFF -> CapabilityTrigger.DEVICE_SLEEP
                Intent.ACTION_SCREEN_ON -> CapabilityTrigger.DEVICE_WAKE
                "android.hardware.usb.action.USB_DEVICE_ATTACHED",
                -> CapabilityTrigger.PERIPHERAL_CONNECTED
                "android.hardware.usb.action.USB_DEVICE_DETACHED",
                -> CapabilityTrigger.PERIPHERAL_DISCONNECTED
                else -> null
            } ?: return
            trySend(trigger)
        }
    }
    val filter = IntentFilter().apply {
        addAction(Intent.ACTION_PACKAGE_ADDED)
        addAction(Intent.ACTION_PACKAGE_REMOVED)
        addAction(Intent.ACTION_PACKAGE_CHANGED)
        addAction(Intent.ACTION_PACKAGE_REPLACED)
        addDataScheme("package")
    }
    // Screen/USB actions must not carry the package scheme.
    val systemFilter = IntentFilter().apply {
        addAction(Intent.ACTION_SCREEN_OFF)
        addAction(Intent.ACTION_SCREEN_ON)
        addAction("android.hardware.usb.action.USB_DEVICE_ATTACHED")
        addAction("android.hardware.usb.action.USB_DEVICE_DETACHED")
    }
    val packageReceiver = makeReceiver()
    val systemReceiver = makeReceiver()
    val inputManager = getSystemService(InputManager::class.java)
    val listener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) {
            if (InputDevice.getDevice(deviceId) != null) {
                trySend(CapabilityTrigger.PERIPHERAL_CONNECTED)
            }
        }

        override fun onInputDeviceRemoved(deviceId: Int) {
            trySend(CapabilityTrigger.PERIPHERAL_DISCONNECTED)
        }

        override fun onInputDeviceChanged(deviceId: Int) {
            trySend(CapabilityTrigger.PERIPHERAL_CONNECTED)
        }
    }
    var packageRegistered = false
    var systemRegistered = false
    var listenerRegistered = false
    fun releaseAll() {
        // Each release is independent: one failure never leaks
        // the others, and unregistered parts are never touched.
        if (listenerRegistered) {
            listenerRegistered = false
            try {
                inputManager?.unregisterInputDeviceListener(listener)
            } catch (e: RuntimeException) { /* already released */ }
        }
        if (systemRegistered) {
            systemRegistered = false
            try { unregisterReceiver(systemReceiver) } catch (e: RuntimeException) { }
        }
        if (packageRegistered) {
            packageRegistered = false
            try { unregisterReceiver(packageReceiver) } catch (e: RuntimeException) { }
        }
    }
    try {
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(
                packageReceiver, filter, Context.RECEIVER_NOT_EXPORTED,
            )
            packageRegistered = true
            registerReceiver(
                systemReceiver, systemFilter, Context.RECEIVER_EXPORTED,
            )
            systemRegistered = true
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(packageReceiver, filter)
            packageRegistered = true
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(systemReceiver, systemFilter)
            systemRegistered = true
        }
        if (inputManager != null) {
            inputManager.registerInputDeviceListener(listener, null)
            listenerRegistered = true
        }
    } catch (e: CancellationException) {
        releaseAll()
        throw e
    } catch (e: Exception) {
        // Partial registration: release what succeeded, propagate.
        releaseAll()
        throw e
    }

    awaitClose { releaseAll() }
}.conflate()

/**
 * Orchestrated snapshot stream: initial STARTUP probe, one
 * refresh per (conflated) trigger, and every manual/lifecycle
 * refresh the host calls on the orchestrator (published through
 * [CapabilityOrchestrator.snapshots]). Expensive probes run on
 * [Dispatchers.Default], never on the graphics/main thread.
 * Probe failures surface as STALE_PROBE_ERROR snapshots keeping
 * the last-known states (usable ids empty) — collectors never
 * see a false empty inventory. Collector cancellation
 * propagates: no snapshot is emitted after cancellation.
 */
fun Context.observeOrchestratedCapabilities(
    integration: AndroidOemIntegration,
    orchestrator: CapabilityOrchestrator = CapabilityOrchestrator { previous ->
        integration.capabilityStates(previous)
    },
): Flow<CapabilityOrchestrationSnapshot> = callbackFlow {
    // Every refresh publishes on orchestrator.snapshots, including
    // MANUAL / lifecycle refreshes the host calls directly on the
    // orchestrator (NUV-NOI-010): collectors see them without a
    // broadcast. Probes stay serialized inside the orchestrator
    // and run off the graphics thread.
    val snapshotJob = launch {
        orchestrator.snapshots.filterNotNull().collect { trySend(it) }
    }
    val triggerJob = launch(Dispatchers.Default) {
        try {
            capabilityTriggers().collect { trigger ->
                currentCoroutineContext().ensureActive()
                orchestrator.refresh(trigger)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            // Trigger registration failed (receiver/listener
            // refused): manual/lifecycle refreshes and the
            // snapshot stream keep working; a dead trigger
            // source must not kill capability observation
            // (NUV-NOI-011). Recollecting retries registration.
        }
    }
    launch(Dispatchers.Default) {
        currentCoroutineContext().ensureActive()
        orchestrator.refresh(CapabilityTrigger.STARTUP)
    }
    awaitClose {
        snapshotJob.cancel()
        triggerJob.cancel()
    }
}
