package io.nuvia.tv.feature.diagnostics

import io.nuvia.tv.diagnostics.ExportRejection
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** NUV-LUM-007, contrat de sécurité :
 *  instantané immuable, empreinte sur octets définitifs, erreurs
 *  typées et repli sécurisé, aucun contournement. */
class DiagnosticArbitrationTest {
    @Test fun fingerprintIsSha256OfDefinitiveUtf8Bytes() {
        val p = DiagnosticExportFlow.preview(
            mapOf("model" to "MiTV"), listOf("boot é"), emptyMap())
        val expected = MessageDigest.getInstance("SHA-256")
            .digest(p.lines.joinToString("") { it + "\n" }
                .toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        assertEquals(expected, p.fingerprint())
        assertEquals(p.canonicalBytes().size, p.totalBytes)
    }
    @Test fun snapshotImmutableAndExportUsesSnapshotNotNewCollect() {
        val events = mutableListOf("boot")
        val p = DiagnosticExportFlow.preview(mapOf("model" to "MiTV"), events, emptyMap())
        val confirmed = DiagnosticExportFlow.confirm(p)
        events += "ligne après consentement"
        val r = DiagnosticExportFlow.exportSnapshot(confirmed, true, "diag")
        assertTrue(r is DiagnosticExportResult.Exported)
        val lines = (r as DiagnosticExportResult.Exported).lines
        assertEquals(p.lines, lines)
        assertTrue(lines.none { it.contains("après consentement") })
        assertFailsWith<UnsupportedOperationException> {
            (lines as MutableList<String>).add("x")
        }
        assertFailsWith<UnsupportedOperationException> {
            (confirmed.snapshotLines as MutableList<String>).add("x")
        }
    }
    @Test fun shaAloneNeverConsentGestureAlwaysRequired() {
        val p = DiagnosticExportFlow.preview(mapOf("model" to "MiTV"), listOf("boot"), emptyMap())
        val r = DiagnosticExportFlow.exportSnapshot(p.confirm(), false, "diag")
        assertTrue(r is DiagnosticExportResult.Refused)
        assertEquals(ExportRejection.NOT_USER_INITIATED,
            (r as DiagnosticExportResult.Refused).decision.reason)
    }
    @Test fun confirmationReusedForOtherPreviewRefused() {
        val p = DiagnosticExportFlow.preview(mapOf("model" to "MiTV"), listOf("boot"), emptyMap())
        val other = DiagnosticExportFlow.preview(
            mapOf("model" to "Autre"), listOf("boot"), emptyMap())
        val r = DiagnosticExportFlow.export(other, p.confirm(), true, "diag")
        assertTrue(r is DiagnosticExportResult.Refused)
        assertEquals(ExportRejection.PREVIEW_CHANGED_AFTER_CONSENT,
            (r as DiagnosticExportResult.Refused).decision.reason)
    }
    @Test fun permissionCheckErrorTypedFallbackOwnProcess() {
        val plan = LogcatPlanner.planForCollect(
            { throw IllegalStateException("secret-detail") }, isSystemApp = true)
        assertEquals(LogcatAccess.OWN_PROCESS, plan.access)
        assertEquals(LogcatCollectionError.PERMISSION_CHECK_FAILED, plan.error)
        assertTrue(!plan.note.contains("secret-detail"))
    }
    @Test fun revocationDuringCollectionDiscardsFullLines() {
        var granted = true
        val verify = { granted }
        val result = LogcatPlanner.collectLogcat(
            verify, isSystemApp = false,
            collectFull = { granted = false; listOf("ligne complète sensible") },
            collectOwn = { listOf("propre Nuvia") },
        )
        assertEquals(LogcatAccess.OWN_PROCESS, result.access)
        assertEquals(LogcatCollectionError.PERMISSION_REVOKED_DURING_COLLECTION, result.error)
        assertEquals(listOf("propre Nuvia"), result.lines)
    }
    @Test fun collectionErrorTypedFallbackAndFullLinesFiltered() {
        val failed = LogcatPlanner.collectLogcat(
            { true }, isSystemApp = false,
            collectFull = { throw RuntimeException("boom") },
            collectOwn = { listOf("propre") },
        )
        assertEquals(LogcatCollectionError.COLLECTION_FAILED, failed.error)
        assertEquals(listOf("propre"), failed.lines)
        val ok = LogcatPlanner.collectLogcat(
            { true }, isSystemApp = false,
            collectFull = { listOf("ip 10.0.0.9") },
            collectOwn = { listOf("propre") },
        )
        assertEquals(LogcatAccess.FULL_WITH_PERMISSION, ok.access)
        assertTrue(ok.lines.none { it.contains("10.0.0.9") })
    }
    @Test fun ownCollectionFailureIsNotReportedAsEmptySuccess() {
        val result = LogcatPlanner.collectLogcat(
            { false }, isSystemApp = false,
            collectFull = { error("Full access must not be used") },
            collectOwn = { throw IllegalStateException("private detail") },
        )
        assertEquals(LogcatAccess.UNAVAILABLE, result.access)
        assertEquals(LogcatCollectionError.COLLECTION_FAILED, result.error)
        assertTrue(result.lines.isEmpty())
    }
}
