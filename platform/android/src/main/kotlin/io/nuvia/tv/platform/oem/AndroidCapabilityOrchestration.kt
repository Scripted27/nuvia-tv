package io.nuvia.tv.platform.oem

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.input.InputManager
import android.os.Build
import android.view.InputDevice
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.map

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
 * unregistered on cancellation. Triggers are conflated: a burst
 * (install + change + wake) collapses to the latest refresh,
 * the orchestrator's generation gate discards stale probes.
 */
fun Context.capabilityTriggers(): Flow<CapabilityTrigger> = callbackFlow {
    val receiver = object : BroadcastReceiver() {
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
    if (Build.VERSION.SDK_INT >= 33) {
        registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        registerReceiver(receiver, systemFilter, Context.RECEIVER_EXPORTED)
    } else {
        @Suppress("UnspecifiedRegisterReceiverFlag")
        registerReceiver(receiver, filter)
        @Suppress("UnspecifiedRegisterReceiverFlag")
        registerReceiver(receiver, systemFilter)
    }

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
    inputManager?.registerInputDeviceListener(listener, null)

    awaitClose {
        val ignored = runCatching { unregisterReceiver(receiver) }
        val ignored2 = runCatching {
            inputManager?.unregisterInputDeviceListener(listener)
        }
    }
}.conflate()

/**
 * Orchestrated snapshot stream: initial STARTUP probe, then one
 * refresh per (conflated) trigger. Probe failures surface as
 * STALE_PROBE_ERROR snapshots keeping the last authoritative
 * states — collectors never see a false empty inventory.
 */
fun Context.observeOrchestratedCapabilities(
    integration: AndroidOemIntegration,
    orchestrator: CapabilityOrchestrator = CapabilityOrchestrator { previous ->
        integration.capabilityStates(previous)
    },
): Flow<CapabilityOrchestrationSnapshot> = kotlinx.coroutines.flow.flow {
    emit(orchestrator.refresh(CapabilityTrigger.STARTUP))
    capabilityTriggers()
        .map { trigger -> orchestrator.refresh(trigger) }
        .collect { emit(it) }
}
