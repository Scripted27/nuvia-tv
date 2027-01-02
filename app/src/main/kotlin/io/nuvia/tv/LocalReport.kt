package io.nuvia.tv

import io.nuvia.design.core.EngineRenderProfile
import io.nuvia.tv.diagnostics.ConfirmedPreview
import io.nuvia.tv.diagnostics.ExportPreview
import io.nuvia.tv.feature.diagnostics.DiagnosticExportFlow
import io.nuvia.tv.feature.diagnostics.DiagnosticExportResult
import io.nuvia.tv.feature.settings.*

/** Session-only projection. Neither the report nor its permission is saved in a Bundle. */
internal class LocalReport private constructor(
    private val source: ExportPreview,
    val ui: DiagnosticsUiState.ReadyToShare,
    val scope: DiagnosticsConsentScopeUi,
    private val confirmed: ConfirmedPreview? = null,
) {
    companion object {
        const val DURATION = 5 * 60 * 1000L

        fun prepare(api: Int, profile: EngineRenderProfile, now: Long, generation: Long): LocalReport {
            val lines = listOf("Profil sélectionné : ${profile.name}")
            val source = ExportPreview(
                lines = listOf("Android API : $api") + lines,
                eventCount = 1,
                includedSections = listOf("Version Android et profil de rendu"),
            )
            val preview = DiagnosticsPreviewUi(
                eventCount = source.eventCount, errorCount = 0,
                previewLines = source.lines, includedSections = source.includedSections,
                totalBytes = source.totalBytes, contractFingerprint = source.fingerprint(),
                previewGenerationId = generation,
            )
            return LocalReport(
                source, DiagnosticsUiState.ReadyToShare(preview),
                DiagnosticsConsentScopeUi(
                    id = "render-report", label = "Rapport local",
                    description = "Autorisation de cinq minutes, limitée à cet aperçu. Le retrait efface le rapport en mémoire.",
                    granted = true, grantedAtMillis = now, expiresAtMillis = now + DURATION,
                ),
            )
        }
    }

    fun valid(now: Long) = diagnosticsConsentComplete(listOf(scope), now)

    fun confirm(now: Long): LocalReport? {
        if (!valid(now)) return null
        val snapshot = DiagnosticExportFlow.confirm(source)
        val ready = confirmDiagnosticsPreview(ui, ui.preview.previewGenerationId)
            as? DiagnosticsUiState.ReadyToShare ?: return null
        if (!ready.canShare() || snapshot.fingerprint != ready.confirmedFingerprint) return null
        return LocalReport(source, ready, scope, snapshot)
    }

    fun checkedBytes(request: DiagnosticsExportRequest, now: Long): ByteArray? {
        val token = confirmed ?: return null
        if (!valid(now) || !ui.canShare() || request.method != DiagnosticsExportMethod.SAF_CREATE_DOCUMENT ||
            request.snapshot != ui.preview.snapshot() || !source.matchesConfirmed(token)
        ) return null
        val result = DiagnosticExportFlow.exportSnapshot(token, true, request.requestedFileName)
            as? DiagnosticExportResult.Exported ?: return null
        if (result.lines != source.lines) return null
        return source.canonicalBytes()
    }
}
