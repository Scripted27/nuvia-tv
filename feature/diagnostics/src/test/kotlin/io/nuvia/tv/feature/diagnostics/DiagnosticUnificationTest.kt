package io.nuvia.tv.feature.diagnostics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** NUV-LUM-007 : tests négatifs d'unification, chemins réels. */
class DiagnosticUnificationTest {
    @Test fun systemAppWithoutReadLogsRefusedFullLogcat() {
        assertEquals(LogcatAccess.OWN_PROCESS, LogcatPlanner.planForCollect({ false }, true).access)
    }
    @Test fun readLogsGrantedThenWithdrawnClosesFullLogcat() {
        assertEquals(LogcatAccess.FULL_WITH_PERMISSION, LogcatPlanner.planForCollect({ true }, false).access)
        assertEquals(LogcatAccess.OWN_PROCESS, LogcatPlanner.planForCollect({ false }, false).access)
        assertEquals(LogcatAccess.OWN_PROCESS, DiagnosticHardening.logcatAccess({ false }))
    }
    @Test fun previewFiltersSecretsEmailIpMacTokenPathAndUrlParams() {
        val p = DiagnosticExporter.preview(
            mapOf("model" to "MiTV"),
            listOf(
                "token=abc123secret user imad@example.com ip 192.168.1.75",
                "mac aa:bb:cc:dd:ee:ff chemin /storage/emulated/0/Download/x.txt",
                "url https://example.com/a?session=xyz&u=imad bearer xyz789",
                "ipv6 2001:db8:85a3:8d3:1319:8a2e:370:7348",
            ),
            emptyMap(),
        )
        val all = p.lines.joinToString("\n")
        listOf("abc123secret", "imad@example.com", "192.168.1.75",
            "aa:bb:cc:dd:ee:ff", "/storage/emulated", "session=xyz",
            "2001:db8").forEach { assertFalse(all.contains(it), it) }
    }
    @Test fun previewSizeIsRealUtf8BytesWithAccentsAndEmoji() {
        val p = DiagnosticExporter.preview(emptyMap(), listOf("éé 📺"), emptyMap())
        val expected = p.lines.sumOf { it.toByteArray(Charsets.UTF_8).size + 1 }
        assertEquals(expected, p.totalBytes)
        assertTrue(p.totalBytes > p.lines.sumOf { it.length + 1 })
    }
    @Test fun exportIdenticalToValidatedPreviewOnly() {
        val p = DiagnosticExporter.preview(mapOf("model" to "MiTV"), listOf("boot"), emptyMap())
        val exported = DiagnosticExportFlow.export(p, p.confirm(), true, "diag")
        assertEquals(p.lines, (exported as DiagnosticExportResult.Exported).lines)
        assertTrue(DiagnosticExportFlow.export(p, p.confirm(), false, "diag")
            is DiagnosticExportResult.Refused)
        assertTrue(DiagnosticExportFlow.export(p, null, true, "diag")
            is DiagnosticExportResult.Refused)
        assertFalse(p.matchesExport(p.lines + "ligne ajoutée"))
        assertFalse(DiagnosticHardening.exportMatchesPreview(p, p.lines.drop(1)))
    }
    @Test fun snapshotValuesFilteredInPreview() {
        val p = DiagnosticExporter.preview(
            mapOf("note" to "password=hunter2 mail a@b.example"), emptyList(), emptyMap())
        val all = p.lines.joinToString("\n")
        assertFalse(all.contains("hunter2")); assertFalse(all.contains("a@b.example"))
    }
    @Test fun hardeningFilterUsesCanonicalRedactor() {
        val out = DiagnosticHardening.filter("ip 10.0.0.9 mac AA-BB-CC-DD-EE-FF")
        assertFalse(out.contains("10.0.0.9")); assertFalse(out.contains("AA-BB-CC-DD-EE-FF"))
    }
    @Test fun previewExclusionsAndCountsStayExplicit() {
        val p = DiagnosticExporter.preview(mapOf("model" to "MiTV"), listOf("boot"), mapOf("p50" to 1L))
        assertTrue(p.excluded.isNotEmpty())
        assertEquals(p.totalBytes, DiagnosticHardening.utf8Bytes(p.lines))
    }
}
