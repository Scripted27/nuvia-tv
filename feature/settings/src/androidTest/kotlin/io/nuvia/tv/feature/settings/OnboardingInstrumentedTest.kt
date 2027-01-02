package io.nuvia.tv.feature.settings

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import io.nuvia.design.core.DesignTokens
import io.nuvia.design.ui.EngineTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/**
 * MUSE-DEV-007 qualification instrumentée : parcours D-pad de
 * l'assistant (focus initial sur Continuer, avance, Retour
 * recule, Passer émet Skipped, Terminer émet Completed).
 * À exécuter en CI intégrée (ADR-004) ; aucune exécution locale
 * revendiquée sans émulateur.
 */
class OnboardingInstrumentedTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun dpadWalkBackSkipAndComplete() {
        var outcome: OnboardingOutcome? = null
        composeRule.setContent {
            EngineTheme(tokens = DesignTokens()) {
                OnboardingScreen(
                    initialState = OnboardingState(showLive = false),
                    onOutcome = { outcome = it },
                )
            }
        }
        composeRule.onNodeWithText("Bienvenue sur Nuvia").assertIsDisplayed()
        composeRule.onNodeWithText("Continuer").assertIsFocused()

        // Retour sur la première étape : non consommé, pas de sortie.
        composeRule.onRoot().performKeyInput { pressKey(Key.Back) }
        composeRule.runOnIdle { assertNull(outcome) }
        composeRule.onNodeWithText("Bienvenue sur Nuvia").assertIsDisplayed()

        // Avance D-pad vers Favoris, puis Retour recule.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.onNodeWithText("Vos favoris").assertIsDisplayed()
        composeRule.onRoot().performKeyInput { pressKey(Key.Back) }
        composeRule.onNodeWithText("Bienvenue sur Nuvia").assertIsDisplayed()

        // Passer depuis Bienvenue : Skipped explicite.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.runOnIdle {
            assertEquals(
                OnboardingOutcome.Skipped(OnboardingStep.BIENVENUE),
                outcome,
            )
        }
    }

    @Test
    fun resumeAtSavedStepAndComplete() {
        var outcome: OnboardingOutcome? = null
        composeRule.setContent {
            EngineTheme(tokens = DesignTokens()) {
                OnboardingScreen(
                    initialState = onboardingStateFromSaved(
                        showLive = false,
                        savedStepIndex = 3,
                    ),
                    onOutcome = { outcome = it },
                )
            }
        }
        composeRule.onNodeWithText("Configuration terminée")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Terminer").assertIsFocused()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.runOnIdle {
            assertEquals(OnboardingOutcome.Completed, outcome)
        }
    }
}
