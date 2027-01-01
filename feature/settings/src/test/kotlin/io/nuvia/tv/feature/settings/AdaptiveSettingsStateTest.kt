package io.nuvia.tv.feature.settings

import io.nuvia.tv.model.CapabilityStatus
import io.nuvia.tv.model.ConnectionStatus
import io.nuvia.tv.model.DeviceCapabilities
import io.nuvia.tv.model.InputDiscovery
import io.nuvia.tv.model.InputKind
import io.nuvia.tv.model.LiveInput
import io.nuvia.tv.model.SettingsKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AdaptiveSettingsStateTest {
    private val hdmi = LiveInput(
        "hdmi1", InputKind.HDMI, ConnectionStatus.CONNECTED,
        CapabilityStatus.AVAILABLE, CapabilityStatus.UNKNOWN,
    )

    @Test
    fun miboxEntriesHaveNoLiveManufacturerDiagnosticsOrAdb() {
        val entries = adaptiveSettingsEntries(DeviceCapabilities())
        assertEquals(
            listOf("appearance", "favorites", "update", "about"),
            entries.map { it.id },
        )
    }

    @Test
    fun liveEntryOnlyWhenSourceProven() {
        val withLive = adaptiveSettingsEntries(
            DeviceCapabilities(InputDiscovery.Ready(listOf(hdmi))),
        )
        assertTrue(withLive.any { it is AdaptiveSettingsEntry.Live })
        val dead = hdmi.copy(
            preview = CapabilityStatus.UNSUPPORTED,
            manufacturerFallback = CapabilityStatus.UNSUPPORTED,
        )
        val without = adaptiveSettingsEntries(
            DeviceCapabilities(InputDiscovery.Ready(listOf(dead))),
        )
        assertFalse(without.any { it is AdaptiveSettingsEntry.Live })
    }

    @Test
    fun manufacturerEntriesOnlyDeclaredKinds() {
        val entries = adaptiveSettingsEntries(
            DeviceCapabilities(
                settings = setOf(SettingsKind.SOURCES, SettingsKind.OEM_IMAGE),
            ),
        )
        assertEquals(
            listOf("manufacturer:sources", "manufacturer:oem_image"),
            entries.filterIsInstance<AdaptiveSettingsEntry.Manufacturer>()
                .map { it.id },
        )
    }

    @Test
    fun diagnosticsAndAdbEntriesConditional() {
        val entries = adaptiveSettingsEntries(
            DeviceCapabilities(
                extendedDiagnostics = CapabilityStatus.AVAILABLE,
            ),
            diagnostics = DiagnosticsUiState.Idle,
            adb = AdbIntegrationUiState.OfferedOptional,
        )
        assertTrue(entries.any { it is AdaptiveSettingsEntry.Diagnostics })
        assertTrue(entries.any { it is AdaptiveSettingsEntry.AdbIntegration })
    }

    @Test
    fun adaptiveFocusRestoreExactOrFirst() {
        val entries = adaptiveSettingsEntries(
            DeviceCapabilities(InputDiscovery.Ready(listOf(hdmi))),
        )
        assertEquals(
            entries.indexOfFirst { it.id == "live" },
            restoreAdaptiveSettingsFocusIndex(entries, "live"),
        )
        assertEquals(0, restoreAdaptiveSettingsFocusIndex(entries, "gone"))
        assertNull(restoreAdaptiveSettingsFocusIndex(emptyList(), "live"))
    }

    @Test
    fun diagnosticsShareOnlyAfterPreparation() {
        assertFalse(DiagnosticsUiState.Idle.canShare())
        assertFalse(DiagnosticsUiState.Preparing.canShare())
        assertFalse(DiagnosticsUiState.Unavailable.canShare())
        assertTrue(
            DiagnosticsUiState.ReadyToShare(listOf("expurgé"), 3).canShare(),
        )
        assertTrue(DiagnosticsUiState.Idle.canPrepare())
        assertTrue(DiagnosticsUiState.Error("x").canPrepare())
        assertFalse(DiagnosticsUiState.Sharing.canPrepare())
    }

    @Test
    fun adbOptionalConsentAndRevocation() {
        assertFalse(AdbIntegrationUiState.NotOffered.canRequestConsent())
        assertTrue(AdbIntegrationUiState.OfferedOptional.canRequestConsent())
        assertTrue(AdbIntegrationUiState.Revoked.canRequestConsent())
        assertFalse(AdbIntegrationUiState.ConsentRequired.canRequestConsent())
        assertTrue(AdbIntegrationUiState.EnabledVerified.canRevoke())
        assertFalse(AdbIntegrationUiState.OfferedOptional.canRevoke())
    }

    @Test
    fun installConfirmationOnlyWhenReadyAndDialogAvailable() {
        assertEquals(
            InstallConfirmationState.Open("1.2"),
            requestInstallConfirmation(
                UpdateUiState.ReadyToInstall("1.2"),
                dialogAvailable = true,
            ),
        )
        assertEquals(
            InstallConfirmationState.Closed,
            requestInstallConfirmation(
                UpdateUiState.ReadyToInstall("1.2"),
                dialogAvailable = false,
            ),
        )
        assertEquals(
            InstallConfirmationState.Closed,
            requestInstallConfirmation(UpdateUiState.Idle, dialogAvailable = true),
        )
    }

    @Test
    fun installConfirmationCancelNeverInstallsConfirmInstallsOnce() {
        val open = InstallConfirmationState.Open("1.2")
        assertEquals(
            InstallConfirmationState.Closed to false,
            resolveInstallConfirmation(open, confirmed = false),
        )
        assertEquals(
            InstallConfirmationState.Closed to true,
            resolveInstallConfirmation(open, confirmed = true),
        )
        assertEquals(
            InstallConfirmationState.Closed to false,
            resolveInstallConfirmation(
                InstallConfirmationState.Closed,
                confirmed = true,
            ),
        )
    }
}
