package io.nuvia.tv.feature.diagnostics

import io.nuvia.tv.diagnostics.ExportPreview

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DiagnosticHardeningTest {
    @Test fun secretsAndEmailsFiltered() {
        val out = DiagnosticHardening.filter("token=abc123 mail imad@example.com")
        assertFalse(out.contains("abc123")); assertFalse(out.contains("imad@example.com"))
    }
    @Test fun utf8RealBytes() {
        assertEquals(3, DiagnosticHardening.utf8Bytes(listOf("é")))
    }
    @Test fun exportMatchesPreview() {
        val lines = listOf("a", "b")
        val p = ExportPreview(lines, emptyList(), DiagnosticHardening.utf8Bytes(lines))
        assertTrue(DiagnosticHardening.exportMatchesPreview(p, lines))
        assertFalse(DiagnosticHardening.exportMatchesPreview(p, listOf("a")))
    }
    @Test fun readLogsNeverFromSystemStatus() {
        assertEquals(LogcatAccess.OWN_PROCESS, DiagnosticHardening.logcatAccess({ false }))
        assertEquals(LogcatAccess.FULL_WITH_PERMISSION, DiagnosticHardening.logcatAccess({ true }))
    }
}
