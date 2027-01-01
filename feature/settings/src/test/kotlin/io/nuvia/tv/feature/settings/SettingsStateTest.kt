package io.nuvia.tv.feature.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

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
}
