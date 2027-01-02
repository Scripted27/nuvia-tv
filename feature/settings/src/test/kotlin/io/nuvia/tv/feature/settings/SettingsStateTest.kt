package io.nuvia.tv.feature.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SettingsStateTest {
    @Test fun focusRestoreExactOrFirst() {
        assertEquals(2, restoreSettingsFocusIndex(SettingsEntry.entries, "update"))
        assertEquals(0, restoreSettingsFocusIndex(SettingsEntry.entries, "missing"))
        assertNull(restoreSettingsFocusIndex(emptyList(), "update"))
    }

    @Test fun updateProgressIsBounded() {
        assertEquals(0.5f, UpdateUiState.Downloading(0.5f).progressFraction)
        assertEquals(null, UpdateUiState.Downloading(null).progressFraction)
        assertFailsWith<IllegalArgumentException> { UpdateUiState.Downloading(1.5f) }
    }

    @Test fun columnsAdaptToWidth() {
        assertEquals(1, settingsColumnsForWidthDp(853))
        assertEquals(2, settingsColumnsForWidthDp(1280))
        assertEquals(2, settingsColumnsForWidthDp(1920))
    }

    @Test fun updateErrorAndUnavailableAreDistinctStates() {
        assertTrue(UpdateUiState.Error("réseau") != UpdateUiState.Unavailable("réseau"))
        assertTrue(UpdateUiState.Checking != UpdateUiState.Idle)
        assertTrue(UpdateUiState.UpToDate != UpdateUiState.Idle)
    }

    @Test fun appearanceAndUpdateEntriesNavigateInternally() {
        // NUV-AMA-008 (M1) : jamais d'entrée morte else -> Unit.
        assertEquals(
            SettingsEntryTarget.APPEARANCE,
            settingsEntryTarget(SettingsEntry.APPEARANCE),
        )
        assertEquals(
            SettingsEntryTarget.UPDATE,
            settingsEntryTarget(SettingsEntry.UPDATE),
        )
        assertEquals(
            SettingsEntryTarget.HOST,
            settingsEntryTarget(SettingsEntry.FAVORITES),
        )
        assertEquals(
            SettingsEntryTarget.HOST,
            settingsEntryTarget(SettingsEntry.ABOUT),
        )
    }

    @Test fun diagnosticsFocusNeverStolenFromElsewhere() {
        // NUV-AMA-008 (m1) : transition dans la section seulement.
        assertTrue(
            shouldRequestDiagnosticsPrimaryFocus(
                sectionHasFocus = true,
                previousActionKey = "confirm-preview",
                actionKey = "arm-export",
            ),
        )
        assertFalse(
            shouldRequestDiagnosticsPrimaryFocus(
                sectionHasFocus = false,
                previousActionKey = "confirm-preview",
                actionKey = "arm-export",
            ),
        )
        assertFalse(
            shouldRequestDiagnosticsPrimaryFocus(
                sectionHasFocus = true,
                previousActionKey = null,
                actionKey = "confirm-preview",
            ),
        )
        assertFalse(
            shouldRequestDiagnosticsPrimaryFocus(
                sectionHasFocus = true,
                previousActionKey = "arm-export",
                actionKey = "arm-export",
            ),
        )
    }

    @Test fun focusRestoreAfterEntryRemovalFallsBackToFirst() {
        val remaining = SettingsEntry.entries.filter { it != SettingsEntry.UPDATE }
        assertEquals(0, restoreSettingsFocusIndex(remaining, "update"))
        assertEquals(
            remaining.indexOf(SettingsEntry.ABOUT),
            restoreSettingsFocusIndex(remaining, "about"),
        )
    }

    @Test fun backAndEscapeHeldTogetherTriggerOnce() {
        val guard = BackKeyGuard()
        assertTrue(guard.onKeyDown("Back"))
        assertFalse(guard.onKeyDown("Escape"))
        guard.onKeyUp("Back")
        assertFalse(guard.onKeyDown("Escape"))
        guard.onKeyUp("Escape")
        assertTrue(guard.onKeyDown("Back"))
        guard.reset()
        assertTrue(guard.onKeyDown("Back"))
    }
}
