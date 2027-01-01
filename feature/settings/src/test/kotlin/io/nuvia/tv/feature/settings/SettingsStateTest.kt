package io.nuvia.tv.feature.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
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

    @Test fun focusRestoreAfterEntryRemovalFallsBackToFirst() {
        val remaining = SettingsEntry.entries.filter { it != SettingsEntry.UPDATE }
        assertEquals(0, restoreSettingsFocusIndex(remaining, "update"))
        assertEquals(
            remaining.indexOf(SettingsEntry.ABOUT),
            restoreSettingsFocusIndex(remaining, "about"),
        )
    }
}
