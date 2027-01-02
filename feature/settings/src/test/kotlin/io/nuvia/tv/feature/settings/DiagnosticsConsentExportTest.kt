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
    @Test fun changingAValidScopeRequiresNewArming() {
        val confirmed = confirmDiagnosticsPreview(ready())
        val scopes = grantedScopes.toMutableList()
        val armed = requireNotNull(armDiagnosticsExport(
            confirmed, DiagnosticsExportMethod.SAF_CREATE_DOCUMENT, scopes, nowMillis,
        ))
        scopes[0] = scopes[0].copy(id = "different")
        assertTrue(diagnosticsConsentComplete(scopes, nowMillis))
        assertNull(confirmArmedDiagnosticsExport(confirmed, armed, scopes, nowMillis))
        val renewed = listOf(grantedScopes.first().copy(grantedAtMillis = nowMillis))
        assertTrue(diagnosticsConsentComplete(renewed, nowMillis))
        assertNull(confirmArmedDiagnosticsExport(confirmed, armed, renewed, nowMillis))
        assertTrue(confirmArmedDiagnosticsExport(confirmed, armed, grantedScopes, nowMillis) != null)
    }

    @Test fun changingLinesInvalidatesTheProjectedFingerprint() {
        val confirmed = confirmDiagnosticsPreview(ready()) as DiagnosticsUiState.ReadyToShare
        val changed = confirmed.copy(preview = confirmed.preview.copy(previewLines = listOf("modified")))
        assertNull(changed.preview.contractFingerprint)
        assertFalse(changed.canShare())
        assertTrue(changed.canConfirmPreview())
        assertFalse(confirmDiagnosticsPreview(changed).canShare())
    }

    @Test fun listsWithMultipleLinesCannotBeMutatedThroughACast() {
        val preview = ready(lines = listOf("one", "two")).preview
        kotlin.test.assertFailsWith<UnsupportedOperationException> {
            (preview.previewLines as MutableList<String>)[0] = "changed"
        }
        assertEquals(listOf("one", "two"), preview.previewLines)
    }

    @Test fun invalidStartDoesNotOverflowTheDurationCheck() {
        assertFalse(grantedScopes.first().copy(
            grantedAtMillis = Long.MIN_VALUE, expiresAtMillis = Long.MAX_VALUE,
        ).isValidAt(nowMillis))
    }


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
            // Projection hôte simulée : empreinte canonique Diagnostics,
            // jamais recalculée par l'interface.
            totalBytes = lines.sumOf {
                it.toByteArray(Charsets.UTF_8).size + 1
            },
            contractFingerprint = if (
                lines == listOf("événement anonymisé")
            ) {
                "a".repeat(64)
            } else {
                "b".repeat(64)
            },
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
                .preview.contractFingerprint,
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
                contractFingerprint = "b".repeat(64),
            ),
        )
        assertNotEquals(
            confirmed.preview.contractFingerprint,
            modified.preview.contractFingerprint,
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

    @Test fun canonicalFingerprintIsProjectedNotRecomputed() {
        assertEquals("a".repeat(64), ready().preview.contractFingerprint)
        // Contenu différent = empreinte différente ; la génération
        // est liée séparément (génération + empreinte).
        assertNotEquals(
            ready().preview.contractFingerprint,
            ready(lines = listOf("autre")).preview.contractFingerprint,
        )
        assertEquals(
            ready().preview.contractFingerprint,
            ready(generation = 8).preview.contractFingerprint,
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

    @Test fun projectionIsImmutableAndFingerprintIsCanonicalHostValue() {
        val lines = mutableListOf("événement anonymisé")
        val confirmed = confirmDiagnosticsPreview(ready(lines = lines))
        val armed = armDiagnosticsExport(
            confirmed,
            DiagnosticsExportMethod.FILE_PROVIDER_SHARE,
            grantedScopes,
            nowMillis,
        )
        assertTrue(armed != null)
        // Mutation de la source après projection/armement : la
        // projection défensive et l'identité armée sont intactes.
        lines += "ajout après coup"
        val readyState = confirmed as DiagnosticsUiState.ReadyToShare
        assertEquals(listOf("événement anonymisé"), readyState.preview.previewLines)
        assertEquals("a".repeat(64), armed.snapshot.fingerprint)
        assertEquals(1, armed.snapshot.lineCount)
        assertTrue(
            confirmArmedDiagnosticsExport(
                confirmed,
                armed,
                grantedScopes,
                nowMillis,
            ) != null,
        )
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
                .preview.snapshot(),
            request?.snapshot,
        )
    }

    @Test fun contractProjectionMismatchRefusesExport() {
        // Empreinte canonique absente : refus, jamais recalculée
        // par l'interface ni autorisation autonome.
        val absent = DiagnosticsUiState.ReadyToShare(
            ready().preview.copy(contractFingerprint = null),
        )
        assertFalse(absent.preview.isContractConsistent())
        assertNull(
            armDiagnosticsExport(
                confirmDiagnosticsPreview(absent),
                DiagnosticsExportMethod.SAF_CREATE_DOCUMENT,
                grantedScopes,
                nowMillis,
            ),
        )
        // Rejets Diagnostics projetés tels quels, noms exacts du contrat.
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
        // Requête hôte : champs ConfirmedPreview Diagnostics + nom demandé.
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

    @Test fun collectionErrorsProjectedWithExactContractNames() {
        // Erreurs typées Android PR21, noms exacts, libellés fermés.
        DiagnosticsCollectionError.entries.forEach { error ->
            assertEquals(
                error,
                diagnosticsCollectionErrorFromContractName(error.name),
            )
            assertTrue(diagnosticsCollectionErrorLabel(error).isNotBlank())
        }
        assertNull(diagnosticsCollectionErrorFromContractName("INCONNU"))
    }
}
