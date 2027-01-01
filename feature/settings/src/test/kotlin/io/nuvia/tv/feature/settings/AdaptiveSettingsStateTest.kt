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
        val ready = DiagnosticsUiState.ReadyToShare(
            DiagnosticsPreviewUi(
                eventCount = 3,
                errorCount = 0,
                previewLines = listOf("expurgé"),
            ),
        )
        assertFalse(ready.canShare())
        assertTrue(confirmDiagnosticsPreview(ready).canShare())
        assertTrue(DiagnosticsUiState.Idle.canPrepare())
        assertTrue(
            DiagnosticsUiState.Error(
                DiagnosticsErrorReason.PREPARATION_FAILED,
            ).canPrepare(),
        )
        assertFalse(DiagnosticsUiState.Sharing.canPrepare())
    }

    @Test
    fun adbOptionalConsentAndRevocation() {
        assertFalse(AdbIntegrationUiState.NotOffered.canRequestConsent())
        assertTrue(AdbIntegrationUiState.OfferedOptional.canRequestConsent())
        assertFalse(AdbIntegrationUiState.Revoked.canRequestConsent())
        assertTrue(AdbIntegrationUiState.Revoked.canReturnToClassic())
        assertFalse(AdbIntegrationUiState.PairingPending.canRequestConsent())
        assertTrue(
            AdbIntegrationUiState.ConsentedVerified(
                setOf("android.permission.READ_LOGS"),
            ).canRevoke(),
        )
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

class AdaptiveSettingsAlignmentTest {
    @Test
    fun manufacturerProjectionOfferableOnlyWithHonestLabels() {
        val entries = adaptiveSettingsEntries(
            DeviceCapabilities(),
            manufacturerEntries = listOf(
                ManufacturerSettingsUi(
                    "public:sources", SettingsKind.SOURCES,
                    ManufacturerSettingsQuality.SPECIFIC, offerable = true,
                ),
                ManufacturerSettingsUi(
                    "generic:image", SettingsKind.OEM_IMAGE,
                    ManufacturerSettingsQuality.GENERIC_FALLBACK,
                    offerable = true,
                ),
                ManufacturerSettingsUi(
                    "unverified:image", SettingsKind.DISPLAY,
                    ManufacturerSettingsQuality.SPECIFIC, offerable = false,
                ),
            ),
        ).filterIsInstance<AdaptiveSettingsEntry.Manufacturer>()
        assertEquals(
            listOf("manufacturer:public:sources", "manufacturer:generic:image"),
            entries.map { it.id },
        )
        assertEquals("Sources du constructeur", entries[0].label)
        // Repli générique jamais présenté comme menu constructeur.
        assertEquals("Affichage système", entries[1].label)
    }

    @Test
    fun manufacturerKindsWithoutQualityUseNeutralLabels() {
        val entries = adaptiveSettingsEntries(
            DeviceCapabilities(
                settings = setOf(SettingsKind.OEM_IMAGE, SettingsKind.SOURCES),
            ),
        ).filterIsInstance<AdaptiveSettingsEntry.Manufacturer>()
        assertEquals(
            listOf("Réglages système", "Affichage système"),
            entries.map { it.label },
        )
    }

    @Test
    fun discoveryObservationDoesNotEraseSettingsOrDiagnostics() {
        val previous = DeviceCapabilities(
            settings = setOf(SettingsKind.SOURCES),
            extendedDiagnostics = CapabilityStatus.AVAILABLE,
        )
        val observed = DeviceCapabilities(
            discovery = InputDiscovery.Ready(emptyList()),
        )
        val merged = mergeDiscoveryObservation(previous, observed)
        assertEquals(setOf(SettingsKind.SOURCES), merged.settings)
        assertEquals(CapabilityStatus.AVAILABLE, merged.extendedDiagnostics)
        // Une observation complète reste la source de vérité.
        val complete = DeviceCapabilities(
            settings = setOf(SettingsKind.SOUND),
            extendedDiagnostics = CapabilityStatus.UNSUPPORTED,
        )
        assertEquals(complete, mergeDiscoveryObservation(previous, complete))
    }

    @Test
    fun diagnosticsShareNeedsConfirmedNonEmptyPreview() {
        val preview = DiagnosticsPreviewUi(
            eventCount = 3,
            errorCount = 1,
            logcatLineCount = 10,
            logcatTruncated = true,
            droppedEventCount = 2,
            includedSections = listOf("appareil anonymisé"),
            previewLines = listOf("expurgé"),
        )
        val ready = DiagnosticsUiState.ReadyToShare(preview)
        assertFalse(ready.canShare())
        assertTrue(ready.canConfirmPreview())
        val confirmed = confirmDiagnosticsPreview(ready)
        assertTrue(confirmed.canShare())
        assertFalse(confirmed.canConfirmPreview())
        val empty = DiagnosticsUiState.ReadyToShare(
            DiagnosticsPreviewUi(eventCount = 0, errorCount = 0),
            previewConfirmed = true,
        )
        assertFalse(empty.canShare())
        assertEquals(
            DiagnosticsUiState.Idle,
            confirmDiagnosticsPreview(DiagnosticsUiState.Idle),
        )
    }

    @Test
    fun diagnosticsErrorIsClosedReason() {
        val error = DiagnosticsUiState.Error(
            DiagnosticsErrorReason.EMPTY_BUNDLE,
        )
        assertTrue(error.canPrepare())
        assertEquals(
            "Aucun événement à exporter.",
            diagnosticsErrorLabel(error.reason),
        )
    }

    @Test
    fun adbConsentLifecycleAlignsProvisioningContract() {
        assertTrue(AdbIntegrationUiState.OfferedOptional.canRequestConsent())
        assertTrue(AdbIntegrationUiState.ReturnedToClassic.canRequestConsent())
        // Après révocation : retour au classique d'abord, pas de nouvel
        // accord direct.
        assertFalse(AdbIntegrationUiState.Revoked.canRequestConsent())
        assertTrue(AdbIntegrationUiState.Revoked.canReturnToClassic())
        assertFalse(AdbIntegrationUiState.PairingPending.canRequestConsent())
        assertTrue(AdbIntegrationUiState.PairingPending.canRevoke())
        val consented = AdbIntegrationUiState.ConsentedVerified(
            consentedPermissions = setOf("android.permission.READ_LOGS"),
            expiresAtMillis = 123L,
        )
        assertTrue(consented.canRevoke())
        assertTrue(consented.canReturnToClassic())
        assertFalse(consented.canRequestConsent())
    }

    @Test
    fun adbUnavailableReasonIsClosedAndLabelled() {
        val state = AdbIntegrationUiState.Unavailable(
            AdbUnavailableReason.CONSENT_EXPIRED,
        )
        assertFalse(state.canRequestConsent())
        assertTrue(adbUnavailableLabel(state.reason).isNotBlank())
    }
}
