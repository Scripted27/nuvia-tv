package io.nuvia.tv.platform

import io.nuvia.tv.model.CapabilityStatus
import io.nuvia.tv.model.DeviceCapabilities
import io.nuvia.tv.model.DeviceCapabilityProvider
import io.nuvia.tv.model.SettingsKind
import io.nuvia.tv.platform.oem.OemSettingsEntry
import io.nuvia.tv.platform.oem.OemSettingsSelection
import io.nuvia.tv.platform.oem.selectSettings
import io.nuvia.tv.platform.tvinput.TvDiscoveryResult

/**
 * NUV-NOI-006 lot 1 — [DeviceCapabilityProvider] adapter.
 *
 * Combines TIF discovery and OEM settings selection into the core
 * contract WITHOUT modifying it. Rules, all preserved end to end:
 * Unsupported / Unavailable / Ready stay distinct; a discovery error is
 * never an empty Ready; settings kinds are offered only from a specific
 * or generic-fallback selection (unverified/unknown never offered);
 * manufacturerFallback is AVAILABLE only when a hardware-verified OEM
 * sources adapter was selected for this exact device/build, UNKNOWN
 * otherwise — never inferred from brand, family or a resolved intent.
 */
class PlatformDeviceCapabilityProvider(
    private val discovery: () -> TvDiscoveryResult,
    private val settingsEntries: () -> List<OemSettingsEntry>,
) : DeviceCapabilityProvider {

    override suspend fun snapshot(): DeviceCapabilities {
        val entries = try {
            settingsEntries()
        } catch (e: RuntimeException) {
            emptyList() // settings unknown; discovery state still reported
        }
        val kinds = entries.map { it.kind }.distinct()
        val selections = kinds.associateWith { selectSettings(entries, it) }
        val offeredSettings: Set<SettingsKind> = selections.values
            .filter {
                it is OemSettingsSelection.Specific ||
                    it is OemSettingsSelection.GenericFallback
            }
            .map { it.kind }
            .toSet()
        val sourcesSelection = selections[SettingsKind.SOURCES]
        val manufacturerFallback =
            if (sourcesSelection is OemSettingsSelection.Specific &&
                sourcesSelection.verified
            ) {
                CapabilityStatus.AVAILABLE
            } else {
                CapabilityStatus.UNKNOWN
            }
        val result = try {
            discovery()
        } catch (e: RuntimeException) {
            TvDiscoveryResult.Unavailable(
                "discovery failed: ${e.message ?: e.javaClass.simpleName}")
        }
        return result.toDeviceCapabilities(
            settings = offeredSettings,
            manufacturerFallback = manufacturerFallback,
        )
    }
}
