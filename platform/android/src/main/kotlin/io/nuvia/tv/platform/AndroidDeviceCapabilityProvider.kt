package io.nuvia.tv.platform

import android.content.Context
import io.nuvia.tv.model.DeviceCapabilities
import io.nuvia.tv.model.DeviceCapabilityProvider
import io.nuvia.tv.platform.oem.AndroidOemIntegration
import io.nuvia.tv.platform.oem.OemSettingsRegistry
import io.nuvia.tv.platform.oem.VerifiedOemAdapterRegistry
import io.nuvia.tv.platform.tvinput.AndroidTvInputDiscovery

/**
 * NUV-NOI-006 lot 6 — the single reference implementation wiring the
 * public TIF discovery and the OEM settings registry (including any
 * hardware-verified adapters, matched by exact device+build identity)
 * into the core [DeviceCapabilityProvider] contract for the host.
 *
 * Reference usage:
 * ```
 * val provider: DeviceCapabilityProvider =
 *     AndroidDeviceCapabilityProvider(context)
 * val capabilities = provider.snapshot() // showLive gates Live UI
 * ```
 * No permission is declared or requested; no contract is modified.
 */
class AndroidDeviceCapabilityProvider(
    context: Context,
    verifiedAdapters: VerifiedOemAdapterRegistry = VerifiedOemAdapterRegistry(),
) : DeviceCapabilityProvider {

    private val discovery = AndroidTvInputDiscovery(context)
    private val oem = AndroidOemIntegration(
        context,
        registry = OemSettingsRegistry().apply {
            verifiedAdapters.all().forEach { register(it.toCandidate()) }
        },
    )
    private val delegate = PlatformDeviceCapabilityProvider(
        discovery = { discovery.snapshot() },
        // Identity-gated discovery: verified adapters match exact
        // device+build only, never family alone.
        settingsEntries = { oem.discoverEntries() },
    )

    override suspend fun snapshot(): DeviceCapabilities = delegate.snapshot()
}
