package io.nuvia.tv.feature.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * NUV-AMA-006 étape 5 : consentement/export interface. Critères
 * architecte : export sans confirmation = refus ; aperçu modifié
 * après consentement = nouvelle validation ; export autorisé
 * identique à l'aperçu validé (génération + empreinte).
 */
class DiagnosticsConsentExportTest {

    private fun ready(
        lines: List<String> = listOf("événement anonymisé"),
        generation: Long = 7,
    ) = DiagnosticsUiState.ReadyToShare(
        DiagnosticsPreviewUi(
            eventCount = 2,
            errorCount = 1,
            includedSections = listOf("appareil anonymisé"),
            previewLines = lines,
            previewGenerationId = generation,
        ),
    )

    private val grantedScopes = listOf(
        DiagnosticsConsentScopeUi(
            id = "diagnostics",
            label = "Rapport de diagnostic",
            description = "Événements anonymisés relus avant export.",
            required = true,
            granted = true,
        ),
    )

    @Test fun exportWithoutConfirmationIsRefused() {
        val unconfirmed = ready()
        assertNull(
            armDiagnosticsExport(
                unconfirmed,
                DiagnosticsExportMethod.SAF_CREATE_DOCUMENT,
                grantedScopes,
            ),
        )
        // Confirmation sans armement préalable : refus.
        val confirmed = confirmDiagnosticsPreview(unconfirmed)
        assertNull(
            confirmArmedDiagnosticsExport(confirmed, null, grantedScopes),
        )
        assertEquals(
            DiagnosticsExportRejection.PREVIEW_NOT_CONFIRMED,
            diagnosticsExportBlock(unconfirmed, userInitiated = true),
        )
    }

    @Test fun armedThenConfirmedExportMatchesValidatedPreview() {
        val confirmed = confirmDiagnosticsPreview(ready())
        val armed = armDiagnosticsExport(
            confirmed,
            DiagnosticsExportMethod.FILE_PROVIDER_SHARE,
            grantedScopes,
        )
        assertTrue(armed != null)
        val request = confirmArmedDiagnosticsExport(
            confirmed,
            armed,
            grantedScopes,
        )
        assertEquals(
            DiagnosticsExportMethod.FILE_PROVIDER_SHARE,
            request?.method,
        )
        assertEquals(7L, request?.previewGenerationId)
        assertEquals(
            (confirmed as DiagnosticsUiState.ReadyToShare)
                .preview.fingerprint(),
            request?.previewFingerprint,
        )
    }

    @Test fun previewModifiedAfterConsentNeedsNewValidation() {
        val confirmed = confirmDiagnosticsPreview(ready()) as
            DiagnosticsUiState.ReadyToShare
        // Même génération, contenu modifié : empreinte différente.
        val modified = confirmed.copy(
            preview = confirmed.preview.copy(
                previewLines = listOf("autre contenu"),
            ),
        )
        assertNotEquals(
            confirmed.preview.fingerprint(),
            modified.preview.fingerprint(),
        )
        assertFalse(modified.canShare())
        assertTrue(modified.canConfirmPreview())
        assertEquals(
            DiagnosticsExportRejection.PREVIEW_NOT_CONFIRMED,
            diagnosticsExportBlock(modified, userInitiated = true),
        )
        // Armé avant modification, confirmé après : refus.
        val armed = armDiagnosticsExport(
            confirmed,
            DiagnosticsExportMethod.SAF_CREATE_DOCUMENT,
            grantedScopes,
        )
        assertNull(
            confirmArmedDiagnosticsExport(modified, armed, grantedScopes),
        )
        // Nouvelle validation du contenu modifié : export de nouveau
        // possible, lié à la nouvelle empreinte.
        val revalidated = confirmDiagnosticsPreview(modified)
        assertTrue(revalidated.canShare())
    }

    @Test fun missingRequiredConsentRefusesExport() {
        val confirmed = confirmDiagnosticsPreview(ready())
        val missing = listOf(
            grantedScopes[0].copy(granted = false),
            DiagnosticsConsentScopeUi(
                id = "optionnel",
                label = "Statistiques optionnelles",
                description = "Non requis.",
                required = false,
                granted = false,
            ),
        )
        assertEquals(
            listOf("diagnostics"),
            missingDiagnosticsConsentScopes(missing).map { it.id },
        )
        assertNull(
            armDiagnosticsExport(
                confirmed,
                DiagnosticsExportMethod.SAF_CREATE_DOCUMENT,
                missing,
            ),
        )
        // Consentement retiré entre armement et confirmation : refus.
        val armed = armDiagnosticsExport(
            confirmed,
            DiagnosticsExportMethod.SAF_CREATE_DOCUMENT,
            grantedScopes,
        )
        assertNull(
            confirmArmedDiagnosticsExport(confirmed, armed, missing),
        )
    }

    @Test fun unavailableAndIdleNeverArmExport() {
        assertNull(
            armDiagnosticsExport(
                DiagnosticsUiState.Unavailable,
                DiagnosticsExportMethod.FILE_PROVIDER_SHARE,
                grantedScopes,
            ),
        )
        assertNull(
            armDiagnosticsExport(
                DiagnosticsUiState.Idle,
                DiagnosticsExportMethod.FILE_PROVIDER_SHARE,
                grantedScopes,
            ),
        )
    }

    @Test fun fingerprintIsDeterministicAndContentBound() {
        assertEquals(ready().preview.fingerprint(), ready().preview.fingerprint())
        // Contenu différent = empreinte différente ; la génération
        // est liée séparément (génération + empreinte).
        assertNotEquals(
            ready().preview.fingerprint(),
            ready(lines = listOf("autre")).preview.fingerprint(),
        )
        assertEquals(
            ready().preview.fingerprint(),
            ready(generation = 8).preview.fingerprint(),
        )
    }
}
