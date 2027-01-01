package io.nuvia.tv.feature.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.keyDown
import androidx.compose.ui.test.keyUp
import androidx.compose.ui.test.pressKey
import io.nuvia.design.core.DesignTokens
import io.nuvia.design.core.EngineRenderProfile
import io.nuvia.design.core.EngineRenderProfileTokens
import io.nuvia.design.core.EngineTransitionTokens
import io.nuvia.design.core.RenderCapabilities
import io.nuvia.design.core.ThemeAppearanceTokens
import io.nuvia.design.ui.EngineTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * NUV-AMA-006, preuve instrumentée ciblée (revue PR #18) : tuile
 * profil, appui long sans double action, KeyUp perdu + perte de
 * focus puis retour avec appui effectif unique. À exécuter en CI
 * intégrée ; séquence garde couverte en JVM par
 * RenderProfileTileGuardTest.
 */
class RenderProfileTileInstrumentedTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun longPressAndReturnAfterLostKeyUpSelectOnceEach() {
        var selections = 0
        var profile by mutableStateOf(EngineRenderProfileTokens())
        val caps = RenderCapabilities(
            supportsBlur = true,
            supportsTransparency = true,
        )
        val firstTile = FocusRequester()
        composeRule.setContent {
            EngineTheme(tokens = DesignTokens()) {
                PremiumPersonalizationSection(
                    rawProfile = profile,
                    resolvedProfile = resolvePremiumProfile(profile, caps),
                    effectiveMaterial = premiumEffectiveMaterial(
                        resolvePremiumProfile(profile, caps),
                        ThemeAppearanceTokens(),
                    ),
                    capabilities = caps,
                    appearance = ThemeAppearanceTokens(),
                    transitionTokens = EngineTransitionTokens(),
                    onProfileChange = {
                        selections++
                        profile = it
                    },
                    firstTileFocusRequester = firstTile,
                )
            }
        }
        composeRule.runOnIdle { firstTile.requestFocus() }
        val firstLabel = renderProfileLabel(EngineRenderProfile.entries.first())
        composeRule.onNodeWithContentDescription(
            premiumTileContentDescription(firstLabel, selected = true),
        ).assertIsFocused()

        // Appui long : KeyDown répétés, une seule sélection.
        composeRule.onRoot().performKeyInput {
            keyDown(Key.DirectionCenter)
            keyDown(Key.DirectionCenter)
            keyDown(Key.DirectionCenter)
        }
        composeRule.runOnIdle { assertEquals(1, selections) }

        // KeyUp perdu : focus parti touche maintenue, puis retour.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onNodeWithContentDescription(
            premiumTileContentDescription(firstLabel, selected = true),
        ).assertIsFocused()

        // Retour : appui effectif, toujours unique en appui long.
        composeRule.onRoot().performKeyInput {
            keyDown(Key.DirectionCenter)
            keyDown(Key.DirectionCenter)
            keyUp(Key.DirectionCenter)
        }
        composeRule.runOnIdle { assertEquals(2, selections) }
    }
}
