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
                contractFingerprint = "a".repeat(64),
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
            contractFingerprint = "a".repeat(64),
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

/** NUV-AMA-004 : OEM, diagnostics génération/rejets, provisionnement. */
class AdaptiveSettingsAma004Test {

    private fun manufacturer(
        id: String,
        kind: SettingsKind,
        quality: ManufacturerSettingsQuality,
        offerable: Boolean = true,
    ) = ManufacturerSettingsUi(id, kind, quality, offerable)

    @Test
    fun oemSelectionOnePerKindBestQualityWins() {
        val selected = selectManufacturerSettings(
            listOf(
                manufacturer(
                    "generic-display", SettingsKind.DISPLAY,
                    ManufacturerSettingsQuality.GENERIC_FALLBACK,
                ),
                manufacturer(
                    "specific-display", SettingsKind.DISPLAY,
                    ManufacturerSettingsQuality.SPECIFIC,
                ),
                manufacturer(
                    "specific-sound", SettingsKind.SOUND,
                    ManufacturerSettingsQuality.SPECIFIC,
                ),
                manufacturer(
                    "hidden-sound", SettingsKind.SOUND,
                    ManufacturerSettingsQuality.SPECIFIC,
                    offerable = false,
                ),
            ),
        )
        assertEquals(
            listOf("specific-display", "specific-sound"),
            selected.map { it.id },
        )
    }

    @Test
    fun oemQualityComesFromSelectionAndTieBreaksById() {
        val entries = adaptiveSettingsEntries(
            DeviceCapabilities(),
            manufacturerEntries = listOf(
                manufacturer(
                    "b-display", SettingsKind.DISPLAY,
                    ManufacturerSettingsQuality.GENERIC_FALLBACK,
                ),
                manufacturer(
                    "a-display", SettingsKind.DISPLAY,
                    ManufacturerSettingsQuality.GENERIC_FALLBACK,
                ),
            ),
        ).filterIsInstance<AdaptiveSettingsEntry.Manufacturer>()
        assertEquals(1, entries.size)
        assertEquals("a-display", entries.single().entryId)
        // Qualité de la sélection (repli générique) : libellé honnête.
        assertEquals("Affichage système", entries.single().label)
    }

    @Test
    fun oemFallsBackToDeclaredKindsWhenNoneOfferable() {
        val entries = adaptiveSettingsEntries(
            DeviceCapabilities(
                settings = setOf(SettingsKind.SOURCES, SettingsKind.DISPLAY),
            ),
            manufacturerEntries = listOf(
                manufacturer(
                    "dead-display", SettingsKind.DISPLAY,
                    ManufacturerSettingsQuality.SPECIFIC,
                    offerable = false,
                ),
            ),
        ).filterIsInstance<AdaptiveSettingsEntry.Manufacturer>()
        assertEquals(
            listOf("manufacturer:display", "manufacturer:sources"),
            entries.map { it.id },
        )
        assertTrue(entries.all { it.entryId == null })
    }

    @Test
    fun oemLaunchFailureMappingAndLabels() {
        assertEquals(
            ManufacturerLaunchFailure.DENIED,
            manufacturerLaunchFailureFromContractName("Denied"),
        )
        assertEquals(
            ManufacturerLaunchFailure.VANISHED,
            manufacturerLaunchFailureFromContractName("VANISHED"),
        )
        assertEquals(
            ManufacturerLaunchFailure.NOT_OFFERABLE,
            manufacturerLaunchFailureFromContractName("NotOfferable"),
        )
        assertNull(manufacturerLaunchFailureFromContractName("Failed"))
        ManufacturerLaunchFailure.entries.forEach {
            assertTrue(manufacturerLaunchFailureLabel(it).isNotBlank())
        }
    }

    private fun readyPreview(
        generation: Long = 7,
        eventCount: Int = 3,
    ) = DiagnosticsUiState.ReadyToShare(
        DiagnosticsPreviewUi(
            eventCount = eventCount,
            errorCount = 0,
            previewGenerationId = generation,
            contractFingerprint = "a".repeat(64),
        ),
    )

    @Test
    fun diagnosticsConfirmationBindsToGeneration() {
        val confirmed = confirmDiagnosticsPreview(readyPreview(), generationId = 7)
        assertTrue(confirmed.canShare())
        assertFalse(confirmed.canConfirmPreview())
        // Aperçu régénéré après confirmation : partage rebloqué.
        val regenerated = (confirmed as DiagnosticsUiState.ReadyToShare).copy(
            preview = confirmed.preview.copy(previewGenerationId = 8),
        )
        assertFalse(regenerated.canShare())
        assertTrue(regenerated.canConfirmPreview())
    }

    @Test
    fun diagnosticsStaleConfirmationIsIgnored() {
        val state = readyPreview(generation = 8)
        val stale = confirmDiagnosticsPreview(state, generationId = 7)
        assertEquals(state, stale)
        assertFalse(stale.canShare())
        assertFalse(state.canConfirmPreview(generationId = 7))
        assertTrue(state.canConfirmPreview(generationId = 8))
    }

    @Test
    fun diagnosticsShareRequiresConfirmedGeneration() {
        // Confirmation héritée sans génération : jamais suffisante.
        val legacy = readyPreview().copy(previewConfirmed = true)
        assertFalse(legacy.canShare())
        assertTrue(confirmDiagnosticsPreview(legacy).canShare())
    }

    @Test
    fun diagnosticsExportBlockOrderUserInitiatedFirst() {
        assertEquals(
            DiagnosticsExportRejection.NOT_USER_INITIATED,
            diagnosticsExportBlock(
                DiagnosticsUiState.Idle,
                userInitiated = false,
            ),
        )
        assertEquals(
            DiagnosticsExportRejection.PREVIEW_NOT_CONFIRMED,
            diagnosticsExportBlock(
                DiagnosticsUiState.Idle,
                userInitiated = true,
            ),
        )
    }

    @Test
    fun diagnosticsExportBlockGenerationMismatchAndEmpty() {
        val confirmed = confirmDiagnosticsPreview(readyPreview())
        val regenerated = (confirmed as DiagnosticsUiState.ReadyToShare).copy(
            preview = confirmed.preview.copy(previewGenerationId = 9),
        )
        assertEquals(
            DiagnosticsExportRejection.PREVIEW_NOT_CONFIRMED,
            diagnosticsExportBlock(regenerated, userInitiated = true),
        )
        val empty = confirmDiagnosticsPreview(readyPreview(eventCount = 0))
        assertEquals(
            DiagnosticsExportRejection.EMPTY_BUNDLE,
            diagnosticsExportBlock(empty, userInitiated = true),
        )
    }

    @Test
    fun diagnosticsExportBlockInvalidFilename() {
        val confirmed = confirmDiagnosticsPreview(readyPreview())
        assertEquals(
            DiagnosticsExportRejection.INVALID_FILENAME,
            diagnosticsExportBlock(
                confirmed,
                userInitiated = true,
                requestedFileName = "../secret",
            ),
        )
        assertNull(
            diagnosticsExportBlock(
                confirmed,
                userInitiated = true,
                requestedFileName = "nuvia-diagnostics.json",
            ),
        )
        assertFalse(isValidDiagnosticsFileName(".hidden"))
        assertFalse(isValidDiagnosticsFileName("a/b.json"))
        assertTrue(isValidDiagnosticsFileName("rapport 1.json"))
    }

    @Test
    fun diagnosticsRejectionMappingAndLabels() {
        DiagnosticsExportRejection.entries.forEach { rejection ->
            assertEquals(
                rejection,
                diagnosticsExportRejectionFromContractName(rejection.name),
            )
            assertTrue(diagnosticsExportRejectionLabel(rejection).isNotBlank())
        }
        assertNull(diagnosticsExportRejectionFromContractName("AUTRE"))
    }

    @Test
    fun diagnosticsPreviewLinesBoundedWithCounter() {
        val lines = (1..120).map { "ligne $it" }
        val (shown, hidden) = boundedDiagnosticsPreviewLines(lines)
        assertEquals(DIAGNOSTICS_PREVIEW_MAX_LINES, shown.size)
        assertEquals(70, hidden)
        val (all, noneHidden) = boundedDiagnosticsPreviewLines(lines.take(3))
        assertEquals(3, all.size)
        assertEquals(0, noneHidden)
    }

    @Test
    fun adbPermissionRowsDefaultUnverified() {
        val state = AdbIntegrationUiState.ConsentedVerified(
            setOf("android.permission.READ_LOGS", "android.permission.DUMP"),
        )
        val rows = state.permissionRows()
        assertEquals(2, rows.size)
        assertTrue(
            rows.all {
                it.accessibility == AdbPermissionAccessibility.UNVERIFIED
            },
        )
    }

    @Test
    fun adbPermissionRowsUseProjectedStates() {
        val state = AdbIntegrationUiState.ConsentedVerified(
            consentedPermissions = setOf("a.READ", "b.DUMP", "c.OTHER"),
            permissions = listOf(
                AdbPermissionUi(
                    "a.READ",
                    AdbPermissionAccessibility.VERIFIED_ON_DEVICE,
                ),
                AdbPermissionUi(
                    "b.DUMP",
                    AdbPermissionAccessibility.NOT_ACCESSIBLE,
                ),
            ),
        )
        val rows = state.permissionRows().associateBy { it.name }
        assertEquals(
            AdbPermissionAccessibility.VERIFIED_ON_DEVICE,
            rows.getValue("a.READ").accessibility,
        )
        assertEquals(
            AdbPermissionAccessibility.NOT_ACCESSIBLE,
            rows.getValue("b.DUMP").accessibility,
        )
        assertEquals(
            AdbPermissionAccessibility.UNVERIFIED,
            rows.getValue("c.OTHER").accessibility,
        )
        AdbPermissionAccessibility.entries.forEach {
            assertTrue(adbPermissionAccessibilityLabel(it).isNotBlank())
        }
    }

    @Test
    fun adbExpiredConsentBecomesExplicitExpiredState() {
        val state = AdbIntegrationUiState.ConsentedVerified(
            setOf("android.permission.READ_LOGS"),
            grantedAtMillis = 0,
            expiresAtMillis = 1_000,
        )
        assertFalse(state.isConsentExpiredAt(999))
        assertTrue(state.isConsentExpiredAt(1_000))
        assertEquals(state, state.effectiveAt(999))
        assertEquals(
            AdbIntegrationUiState.ConsentExpired,
            state.effectiveAt(1_500),
        )
        assertTrue(AdbIntegrationUiState.ConsentExpired.canRequestConsent())
        assertTrue(AdbIntegrationUiState.ConsentExpired.canReturnToClassic())
    }

    @Test
    fun adbConsentWithoutValidBoundsIsNeverVerified() {
        val day = 86_400_000L
        val noBounds = AdbIntegrationUiState.ConsentedVerified(
            setOf("android.permission.READ_LOGS"),
        )
        assertTrue(noBounds.isConsentExpiredAt(1_000))
        assertEquals(
            AdbIntegrationUiState.ConsentExpired,
            noBounds.effectiveAt(1_000),
        )
        val overlong = AdbIntegrationUiState.ConsentedVerified(
            setOf("android.permission.READ_LOGS"),
            grantedAtMillis = 0,
            expiresAtMillis = 31 * day,
        )
        assertTrue(overlong.isConsentExpiredAt(day))
        val exact = AdbIntegrationUiState.ConsentedVerified(
            setOf("android.permission.READ_LOGS"),
            grantedAtMillis = 0,
            expiresAtMillis = 30 * day,
        )
        assertFalse(exact.isConsentExpiredAt(day))
    }

    @Test
    fun adbExpiryLabelShowsDateOrNull() {
        assertNull(adbConsentExpiryLabel(null))
        val label = adbConsentExpiryLabel(1_767_225_600_000)
        assertTrue(label != null && label.contains("/"))
    }

    @Test
    fun adbRevokedRequiresClassicBeforeNewRequest() {
        // Décision UI documentée : pas de demande directe depuis
        // Revoked (le contrat rejetterait l'accord), classique d'abord.
        assertFalse(AdbIntegrationUiState.Revoked.canRequestConsent())
        assertTrue(AdbIntegrationUiState.Revoked.canReturnToClassic())
        assertTrue(
            AdbIntegrationUiState.ReturnedToClassic.canRequestConsent(),
        )
    }

    @Test
    fun settingsRemoteKeyGuardSuppressesRepeat() {
        val guard = RemoteKeyRepeatGuard()
        assertTrue(guard.onKeyDown("back"))
        assertFalse(guard.onKeyDown("back"))
        guard.onKeyUp("back")
        assertTrue(guard.onKeyDown("back"))
    }
}
