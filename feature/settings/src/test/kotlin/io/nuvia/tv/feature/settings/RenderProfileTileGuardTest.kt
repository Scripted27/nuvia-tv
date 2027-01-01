package io.nuvia.tv.feature.settings

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * NUV-AMA-006 (revue architecte PR #18) : séquence garde de la tuile
 * profil — appui long sans double action, KeyUp perdu puis perte de
 * focus (réarmement), retour avec appui effectif unique.
 * Le câblage focus/KeyUp réel est couvert par le test instrumenté
 * RenderProfileTileInstrumentedTest.
 */
class RenderProfileTileGuardTest {

    @Test fun longPressSelectsOnceUntilKeyUp() {
        val guard = RemoteKeyRepeatGuard()
        assertTrue(guard.onKeyDown("center"))
        repeat(10) { assertFalse(guard.onKeyDown("center")) }
        guard.onKeyUp("center")
        assertTrue(guard.onKeyDown("center"))
    }

    @Test fun lostKeyUpRearmedByFocusLossAllowsReturnPress() {
        val guard = RemoteKeyRepeatGuard()
        assertTrue(guard.onKeyDown("center"))
        // KeyUp jamais reçu (focus parti touche maintenue) : sans
        // réarmement, l'appui au retour serait mort.
        assertFalse(guard.onKeyDown("center"))
        guard.reset() // perte de focus de la tuile
        assertTrue(guard.onKeyDown("center"))
        // Appui long au retour : toujours une seule sélection.
        repeat(5) { assertFalse(guard.onKeyDown("center")) }
        guard.onKeyUp("center")
        assertTrue(guard.onKeyDown("center"))
    }
}
