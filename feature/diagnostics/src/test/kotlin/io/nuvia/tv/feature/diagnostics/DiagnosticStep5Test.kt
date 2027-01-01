package io.nuvia.tv.feature.diagnostics

import io.nuvia.tv.diagnostics.ExportDecision
import io.nuvia.tv.diagnostics.ExportMethod
import io.nuvia.tv.diagnostics.ExportPolicy
import io.nuvia.tv.diagnostics.ExportRejection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** NUV-LUM-007 étape 5 : empreinte confirmée, appel produit unique,
 *  vérification READ_LOGS revérifiée à chaque collecte. */
class DiagnosticStep5Test {
    @Test fun exportWithoutConfirmationRefused() {
        val p = DiagnosticExportFlow.preview(mapOf("model" to "MiTV"), listOf("boot"), emptyMap())
        val r = DiagnosticExportFlow.export(p, null, true, "diag")
        assertTrue(r is DiagnosticExportResult.Refused)
        assertEquals(ExportRejection.PREVIEW_NOT_CONFIRMED,
            (r as DiagnosticExportResult.Refused).decision.reason)
        val noGesture = DiagnosticExportFlow.export(p, DiagnosticExportFlow.confirm(p), false, "diag")
        assertTrue(noGesture is DiagnosticExportResult.Refused)
    }
    @Test fun previewChangedAfterConsentRequiresNewValidation() {
        val p = DiagnosticExportFlow.preview(mapOf("model" to "MiTV"), listOf("boot"), emptyMap())
        val confirmed = DiagnosticExportFlow.confirm(p)
        val changed = DiagnosticExportFlow.preview(
            mapOf("model" to "MiTV"), listOf("boot", "ligne ajoutée après consentement"), emptyMap())
        val r = DiagnosticExportFlow.export(changed, confirmed, true, "diag")
        assertTrue(r is DiagnosticExportResult.Refused)
        assertEquals(ExportRejection.PREVIEW_CHANGED_AFTER_CONSENT,
            (r as DiagnosticExportResult.Refused).decision.reason)
    }
    @Test fun authorizedExportStrictlyIdenticalWithFingerprintVerified() {
        val p = DiagnosticExportFlow.preview(mapOf("model" to "MiTV"), listOf("boot é 📺"), emptyMap())
        val confirmed = DiagnosticExportFlow.confirm(p)
        assertEquals(64, confirmed.fingerprint.length)
        assertTrue(p.matchesConfirmed(confirmed))
        val r = DiagnosticExportFlow.export(p, confirmed, true, "diag")
        assertTrue(r is DiagnosticExportResult.Exported)
        assertEquals(p.lines, (r as DiagnosticExportResult.Exported).lines)
        val divergent = ExportPolicy.evaluateConfirmed(
            p, confirmed, p.lines + "autre", ExportMethod.SAF_CREATE_DOCUMENT, true, "diag")
        assertTrue(divergent is ExportDecision.Rejected)
        assertEquals(ExportRejection.EXPORT_DIFFERS_FROM_PREVIEW,
            (divergent as ExportDecision.Rejected).reason)
    }
    @Test fun systemWithoutReadLogsOwnProcessAtCollectContract() {
        var calls = 0
        val plan = LogcatPlanner.planForCollect({ calls++; false }, isSystemApp = true)
        assertEquals(LogcatAccess.OWN_PROCESS, plan.access)
        assertEquals(1, calls)
    }
    @Test fun withdrawnPermissionInterruptsFullAccessNextCollect() {
        var granted = true
        var calls = 0
        val verify = { calls++; granted }
        assertEquals(LogcatAccess.FULL_WITH_PERMISSION,
            LogcatPlanner.planForCollect(verify, isSystemApp = false).access)
        granted = false
        assertEquals(LogcatAccess.OWN_PROCESS,
            LogcatPlanner.planForCollect(verify, isSystemApp = false).access)
        assertEquals(2, calls)
    }
}
