package io.nuvia.tv.platform.oem

import io.nuvia.tv.model.CapabilityStatus
import io.nuvia.tv.model.SettingsKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OemSettingsIntentsTest {

    @Test fun everyKindHasPublicCandidates() {
        for (kind in SettingsKind.entries) {
            assertTrue(publicSettingsCandidates(kind).isNotEmpty(), "$kind")
        }
    }

    @Test fun mostSpecificResolvedCandidateWins() {
        val candidates = publicSettingsCandidates(SettingsKind.DISPLAY)
        val resolved = candidates.associateWith { "com.example.settings" }
        val selection = selectSettingsAction(SettingsKind.DISPLAY, resolved)
        assertEquals(
            SettingsResolution.Resolved(candidates.first(), "com.example.settings"),
            selection,
        )
    }

    @Test fun unresolvedKindStaysHiddenNeverGuessed() {
        assertEquals(
            SettingsResolution.Unresolved,
            selectSettingsAction(SettingsKind.SOURCES, emptyMap()),
        )
    }

    @Test fun blankPackageIsNotAResolution() {
        val action = publicSettingsCandidates(SettingsKind.SOUND).first()
        assertEquals(
            SettingsResolution.Unresolved,
            selectSettingsAction(SettingsKind.SOUND, mapOf(action to " ")),
        )
    }

    @Test fun oemRegistryEmptySoFallbackStaysUnknown() {
        assertTrue(OemAdapterRegistry.adapters.isEmpty())
        for (kind in SettingsKind.entries) {
            assertEquals(
                CapabilityStatus.UNKNOWN,
                OemAdapterRegistry.fallbackStatus(kind),
            )
        }
    }
}
