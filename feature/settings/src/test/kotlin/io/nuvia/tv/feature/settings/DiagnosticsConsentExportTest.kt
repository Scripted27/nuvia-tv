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

    private val nowMillis = System.currentTimeMillis()

    private val grantedScopes = listOf(
        DiagnosticsConsentScopeUi(
            id = "diagnostics",
            label = "Rapport de diagnostic",
            description = "Événements anonymisés relus avant export.",
            required = true,
            granted = true,
            status = DiagnosticsConsentStatus.GRANTED,
            grantedAtMillis = nowMillis - 1_000,
            expiresAtMillis = nowMillis + 86_400_000,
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

    @Test fun absentConsentScopesRefuseExport() {
        val confirmed = confirmDiagnosticsPreview(ready())
        assertFalse(diagnosticsConsentComplete(emptyList(), nowMillis))
        assertNull(
            armDiagnosticsExport(
                confirmed,
                DiagnosticsExportMethod.SAF_CREATE_DOCUMENT,
                emptyList(),
                nowMillis,
            ),
        )
    }

    @Test fun everyNonGrantedStatusRefusesExport() {
        val confirmed = confirmDiagnosticsPreview(ready())
        DiagnosticsConsentStatus.entries
            .filter { it != DiagnosticsConsentStatus.GRANTED }
            .forEach { status ->
                val scopes = listOf(
                    grantedScopes[0].copy(status = status),
                )
                assertFalse(
                    diagnosticsConsentComplete(scopes, nowMillis),
                    status.name,
                )
                assertNull(
                    armDiagnosticsExport(
                        confirmed,
                        DiagnosticsExportMethod.SAF_CREATE_DOCUMENT,
                        scopes,
                        nowMillis,
                    ),
                    status.name,
                )
            }
    }

    @Test fun expiredCorruptAndOverlongConsentRefuseExport() {
        val confirmed = confirmDiagnosticsPreview(ready())
        val day = 86_400_000L
        val invalid = listOf(
            grantedScopes[0].copy(expiresAtMillis = nowMillis),
            grantedScopes[0].copy(grantedAtMillis = null),
            grantedScopes[0].copy(expiresAtMillis = null),
            grantedScopes[0].copy(
                grantedAtMillis = nowMillis + 1_000,
                expiresAtMillis = nowMillis + day,
            ),
            grantedScopes[0].copy(
                grantedAtMillis = nowMillis - 31 * day,
                expiresAtMillis = nowMillis + day,
            ),
            grantedScopes[0].copy(
                grantedAtMillis = nowMillis - 1_000,
                expiresAtMillis = nowMillis - 2_000,
            ),
        )
        invalid.forEach { scope ->
            assertFalse(scope.isValidAt(nowMillis))
            assertNull(
                armDiagnosticsExport(
                    confirmed,
                    DiagnosticsExportMethod.SAF_CREATE_DOCUMENT,
                    listOf(scope),
                    nowMillis,
                ),
            )
        }
        // Exactement 30 jours : valide.
        val exact = grantedScopes[0].copy(
            grantedAtMillis = nowMillis - 30 * day + 1_000,
            expiresAtMillis = nowMillis + 1_000,
        )
        assertTrue(exact.isValidAt(nowMillis))
        // Consentement expiré entre armement et confirmation : refus.
        val armed = armDiagnosticsExport(
            confirmed,
            DiagnosticsExportMethod.SAF_CREATE_DOCUMENT,
            grantedScopes,
            nowMillis,
        )
        assertNull(
            confirmArmedDiagnosticsExport(
                confirmed,
                armed,
                grantedScopes,
                nowMillis + 2 * day,
            ),
        )
    }

    @Test fun snapshotIsImmutableAndFingerprintCoversUtf8Bytes() {
        val lines = mutableListOf("événement anonymisé")
        val confirmed = confirmDiagnosticsPreview(ready(lines = lines))
        val armed = armDiagnosticsExport(
            confirmed,
            DiagnosticsExportMethod.FILE_PROVIDER_SHARE,
            grantedScopes,
            nowMillis,
        )
        assertTrue(armed != null)
        val frozen = armed.snapshot.contentUtf8()
        // Mutation de la source après armement : instantané intact,
        // confirmation refusée car l'aperçu courant a changé.
        lines += "ajout après coup"
        assertTrue(frozen.contentEquals(armed.snapshot.contentUtf8()))
        assertNull(
            confirmArmedDiagnosticsExport(
                confirmed,
                armed,
                grantedScopes,
                nowMillis,
            ),
        )
        // Mutation de la copie retournée : instantané intact.
        frozen[0] = 0
        assertFalse(frozen.contentEquals(armed.snapshot.contentUtf8()))
        // Empreinte = algorithme exact ExportPreview.fingerprint()
        // Lumo : totalBytes décimal, 0, chaque ligne UTF-8 puis 0.
        // Octets définitifs = lignes exactes, fin de ligne par ligne.
        assertEquals(
            "événement anonymisé\n".toByteArray(Charsets.UTF_8).toList(),
            armed.snapshot.contentUtf8().toList(),
        )
        assertEquals(armed.snapshot.contentUtf8().size, armed.snapshot.totalBytes)
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        digest.update(
            armed.snapshot.totalBytes.toString().toByteArray(Charsets.UTF_8),
        )
        digest.update(0)
        armed.snapshot.lines.forEach { line ->
            digest.update(line.toByteArray(Charsets.UTF_8))
            digest.update(0)
        }
        val expected = digest.digest()
            .joinToString("") { "%02x".format(it) }
        assertEquals(expected, armed.snapshot.fingerprint)
        assertTrue(armed.snapshot.verifyFingerprint(expected))
        assertFalse(armed.snapshot.verifyFingerprint("0".repeat(64)))
        // Aucun contenu dans la représentation textuelle.
        assertFalse(armed.snapshot.toString().contains("événement"))
    }

    @Test fun confirmationCannotBeReusedForAnotherPreview() {
        val confirmed = confirmDiagnosticsPreview(ready())
        val armed = armDiagnosticsExport(
            confirmed,
            DiagnosticsExportMethod.SAF_CREATE_DOCUMENT,
            grantedScopes,
            nowMillis,
        )
        val other = confirmDiagnosticsPreview(
            ready(lines = listOf("autre aperçu"), generation = 8),
        )
        assertNull(
            confirmArmedDiagnosticsExport(
                other,
                armed,
                grantedScopes,
                nowMillis,
            ),
        )
        val request = confirmArmedDiagnosticsExport(
            confirmed,
            armed,
            grantedScopes,
            nowMillis,
        )
        assertEquals(armed?.snapshot, request?.snapshot)
        assertEquals(
            (confirmed as DiagnosticsUiState.ReadyToShare)
                .preview.snapshot().contentUtf8().toList(),
            request?.snapshot?.contentUtf8()?.toList(),
        )
    }

    @Test fun contractProjectionMismatchRefusesExport() {
        // totalBytes projeté incohérent avec les lignes Lumo : refus.
        val wrongBytes = DiagnosticsUiState.ReadyToShare(
            ready().preview.copy(totalBytes = 999),
        )
        assertFalse(wrongBytes.preview.isContractConsistent())
        assertNull(
            armDiagnosticsExport(
                confirmDiagnosticsPreview(wrongBytes),
                DiagnosticsExportMethod.SAF_CREATE_DOCUMENT,
                grantedScopes,
                nowMillis,
            ),
        )
        // Empreinte contrat projetée différente : refus, jamais
        // d'autorisation autonome par l'empreinte d'interface.
        val wrongFingerprint = DiagnosticsUiState.ReadyToShare(
            ready().preview.copy(contractFingerprint = "0".repeat(64)),
        )
        assertFalse(wrongFingerprint.preview.isContractConsistent())
        assertNull(
            armDiagnosticsExport(
                confirmDiagnosticsPreview(wrongFingerprint),
                DiagnosticsExportMethod.SAF_CREATE_DOCUMENT,
                grantedScopes,
                nowMillis,
            ),
        )
        // Rejets Lumo projetés tels quels, noms exacts du contrat.
        assertEquals(
            DiagnosticsExportRejection.PREVIEW_CHANGED_AFTER_CONSENT,
            diagnosticsExportRejectionFromContractName(
                "PREVIEW_CHANGED_AFTER_CONSENT",
            ),
        )
        assertEquals(
            DiagnosticsExportRejection.EXPORT_DIFFERS_FROM_PREVIEW,
            diagnosticsExportRejectionFromContractName(
                "EXPORT_DIFFERS_FROM_PREVIEW",
            ),
        )
        // Requête hôte : champs ConfirmedPreview Lumo + nom demandé.
        val confirmed = confirmDiagnosticsPreview(ready())
        val request = confirmArmedDiagnosticsExport(
            confirmed,
            armDiagnosticsExport(
                confirmed,
                DiagnosticsExportMethod.SAF_CREATE_DOCUMENT,
                grantedScopes,
                nowMillis,
            ),
            grantedScopes,
            nowMillis,
        )
        assertEquals(request?.snapshot?.totalBytes, request?.confirmedTotalBytes)
        assertEquals(request?.snapshot?.lineCount, request?.confirmedLineCount)
        assertEquals("nuvia-diagnostics", request?.requestedFileName)
    }
}
