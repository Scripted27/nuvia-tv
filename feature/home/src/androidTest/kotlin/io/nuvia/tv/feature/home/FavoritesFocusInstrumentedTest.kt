package io.nuvia.tv.feature.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import io.nuvia.design.core.DesignTokens
import io.nuvia.design.core.HeroContentState
import io.nuvia.design.ui.EngineTheme
import io.nuvia.tv.model.AppId
import io.nuvia.tv.model.LauncherApp
import org.junit.Rule
import org.junit.Test

/**
 * NUV-AMA-006, preuves instrumentées ciblées (revue PR #18) :
 * suppression d'un ancien favori focalisé pendant navigation
 * ailleurs sans vol de focus, voisin après suppression sous le
 * focus, dernier favori avec repli en-tête. À exécuter en CI
 * intégrée (moteur épinglé + émulateur/appareil) ; la logique pure
 * correspondante est couverte par HomeFocusRemovalTest (JVM).
 */
class FavoritesFocusInstrumentedTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun app(name: String) =
        LauncherApp(AppId("test.$name", ".Main"), name)

    private var focusedFavorite: String? = null

    private fun setHome(initial: List<LauncherApp>): (List<LauncherApp>) -> Unit {
        var favorites by mutableStateOf(initial)
        composeRule.setContent {
            EngineTheme(tokens = DesignTokens()) {
                HomeScreen(
                    state = HomeUiState.Ready(
                        favorites = favorites,
                        appCount = favorites.size,
                    ),
                    heroState = HeroContentState.Empty,
                    onFavoriteFocused = { focusedFavorite = it },
                    onAppClick = {},
                    onOpenApps = {},
                    onOpenSettings = {},
                    artworkContent = { _, _ -> },
                )
            }
        }
        return { favorites = it }
    }

    @Test
    fun removingFormerlyFocusedFavoriteWhileInHeaderKeepsHeaderFocus() {
        val update = setHome(listOf(app("Alpha"), app("Beta")))
        composeRule.onNodeWithText("Alpha").assertIsFocused()
        // Navigation ailleurs : en-tête.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onNodeWithText("Applications").assertIsFocused()
        // Suppression de l'ancien favori focalisé : aucun vol.
        composeRule.runOnIdle { update(listOf(app("Beta"))) }
        composeRule.onNodeWithText("Applications").assertIsFocused()
    }

    @Test
    fun removingFocusedFavoriteRestoresNeighbor() {
        val update = setHome(listOf(app("Alpha"), app("Beta"), app("Gamma")))
        composeRule.onNodeWithText("Alpha").assertIsFocused()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onNodeWithText("Beta").assertIsFocused()
        composeRule.runOnIdle { check(focusedFavorite == app("Beta").stableKey()) }
        composeRule.runOnIdle { update(listOf(app("Alpha"), app("Gamma"))) }
        composeRule.onNodeWithText("Gamma").assertIsFocused()
    }

    @Test
    fun removingLastFavoriteFallsBackToHeader() {
        val update = setHome(listOf(app("Alpha")))
        composeRule.onNodeWithText("Alpha").assertIsFocused()
        composeRule.runOnIdle { update(emptyList()) }
        composeRule.onNodeWithText("Applications").assertIsFocused()
    }

    @Test
    fun removingLastFavoriteWhileInHeaderDoesNotMoveFocus() {
        val update = setHome(listOf(app("Alpha")))
        composeRule.onNodeWithText("Alpha").assertIsFocused()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onNodeWithText("Applications").assertIsFocused()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onNodeWithText("Réglages").assertIsFocused()
        composeRule.runOnIdle { update(emptyList()) }
        composeRule.onNodeWithText("Réglages").assertIsFocused()
    }
}
