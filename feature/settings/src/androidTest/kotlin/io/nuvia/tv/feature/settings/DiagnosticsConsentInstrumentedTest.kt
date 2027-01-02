package io.nuvia.tv.feature.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.nuvia.design.core.DesignTokens
import io.nuvia.design.ui.EngineTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * NUV-AMA-006 étape 5, preuve instrumentée du parcours
 * consentement/export : aperçu anonymisé, périmètre présenté,
 * armement sans export, confirmation explicite seule déclenchante,
 * aperçu modifié après consentement = nouvelle validation.
 * À exécuter en CI intégrée ; machine à états couverte en JVM par
 * DiagnosticsConsentExportTest.
 */
class DiagnosticsConsentInstrumentedTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun exportOnlyAfterExplicitConfirmationOfValidatedPreview() {
        var state: DiagnosticsUiState by mutableStateOf(
            DiagnosticsUiState.ReadyToShare(
                DiagnosticsPreviewUi(
                    eventCount = 2,
                    errorCount = 0,
                    includedSections = listOf("appareil anonymisé"),
                    previewLines = listOf("événement anonymisé"),
                    previewGenerationId = 7,
                    contractFingerprint = "a".repeat(64),
                ),
            ),
        )
        var scopes by mutableStateOf(
            listOf(
                DiagnosticsConsentScopeUi(
                    id = "diagnostics",
                    label = "Rapport de diagnostic",
                    description = "Événements anonymisés relus avant export.",
                    required = true,
                    granted = false,
                ),
            ),
        )
        val requests = mutableListOf<DiagnosticsExportRequest>()
        composeRule.setContent {
            EngineTheme(tokens = DesignTokens()) {
                DiagnosticsSection(
                    tokens = DesignTokens(),
                    state = state,
                    onPrepare = {},
                    onConfirmPreview = {
                        state = confirmDiagnosticsPreview(state)
                    },
                    consentScopes = scopes,
                    onConsentScopeChange = { id, granted ->
                        scopes = scopes.map {
                            if (it.id == id) {
                            it.copy(
                                granted = granted,
                                status = if (granted) {
                                    DiagnosticsConsentStatus.GRANTED
                                } else {
                                    DiagnosticsConsentStatus.REVOKED
                                },
                                grantedAtMillis =
                                    System.currentTimeMillis() - 1_000,
                                expiresAtMillis =
                                    System.currentTimeMillis() + 86_400_000,
                            )
                        } else {
                            it
                        }
                        }
                    },
                    onExportRequest = { requests += it },
                )
            }
        }

        // Aperçu + périmètre présentés, refus tant que non consenti.
        composeRule.onNodeWithText("événement anonymisé").assertIsDisplayed()
        composeRule.onNodeWithText(
            "Export refusé : consentement requis manquant " +
                "(Rapport de diagnostic).",
        ).assertIsDisplayed()

        composeRule.onNodeWithText("J'ai relu l'aperçu").performClick()
        composeRule.onNodeWithText(
            "Consentir : Rapport de diagnostic",
        ).performClick()

        // Armement seul : aucun export.
        composeRule.onNodeWithText("Enregistrer le rapport").performClick()
        composeRule.runOnIdle { assertTrue(requests.isEmpty()) }

        // Confirmation explicite : export identique à l'aperçu validé.
        composeRule.onNodeWithText(
            "Confirmer l'enregistrement",
        ).performClick()
        composeRule.runOnIdle {
            assertEquals(1, requests.size)
            assertEquals(7L, requests[0].previewGenerationId)
            assertEquals(
                (state as DiagnosticsUiState.ReadyToShare)
                    .preview.contractFingerprint,
                requests[0].previewFingerprint,
            )
        }

        // Aperçu modifié après consentement : nouvelle validation
        // exigée, export non proposé.
        val confirmed = state as DiagnosticsUiState.ReadyToShare
        composeRule.runOnIdle {
            state = confirmed.copy(
                preview = confirmed.preview.copy(
                    previewLines = listOf("contenu modifié"),
                ),
            )
        }
        composeRule.onNodeWithText("J'ai relu l'aperçu").assertIsDisplayed()
        composeRule.onNodeWithText("Enregistrer le rapport")
            .assertDoesNotExist()
    }

    @Test fun hiddenLinesMustBePresentedBeforeConfirmation() {
        var generation by mutableStateOf(1L)
        composeRule.setContent {
            EngineTheme(tokens = DesignTokens()) {
                DiagnosticsSection(
                    tokens = DesignTokens(),
                    state = DiagnosticsUiState.ReadyToShare(
                        DiagnosticsPreviewUi(
                            eventCount = 51, errorCount = 0,
                            previewLines = (1..51).map { "Ligne $it" },
                            previewGenerationId = generation,
                            contractFingerprint = "b".repeat(64),
                        ),
                    ),
                    onPrepare = {},
                    onConfirmPreview = {},
                )
            }
        }
        composeRule.onNodeWithText("J'ai relu l'aperçu").assertDoesNotExist()
        composeRule.onNodeWithText("Page suivante").performClick()
        composeRule.onNodeWithText("Ligne 51").assertExists()
        composeRule.onNodeWithText("J'ai relu l'aperçu").assertExists()
        composeRule.runOnIdle { generation++ }
        composeRule.onNodeWithText("J'ai relu l'aperçu").assertDoesNotExist()
    }

    @Test
    fun unavailableStateIsDisplayed() {
        composeRule.setContent {
            EngineTheme(tokens = DesignTokens()) {
                DiagnosticsSection(
                    tokens = DesignTokens(),
                    state = DiagnosticsUiState.Unavailable,
                    onPrepare = {},
                )
            }
        }
        composeRule.onNodeWithText(
            "Diagnostics indisponibles sur cet appareil.",
        ).assertIsDisplayed()
    }
}
