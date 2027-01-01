package io.nuvia.tv.feature.diagnostics

import io.nuvia.tv.diagnostics.DiagnosticRedactor
import io.nuvia.tv.diagnostics.ExportPreview

/** Façade de compatibilité NUV-LUM-007 : aucune politique concurrente,
 *  tout délègue aux définitions canoniques uniques. */
object DiagnosticHardening {
    fun filter(line: String): String = DiagnosticRedactor.redactText(line)
    fun utf8Bytes(lines: List<String>): Int = DiagnosticRedactor.utf8Bytes(lines)
    fun exportMatchesPreview(preview: ExportPreview, exportLines: List<String>): Boolean =
        preview.matchesExport(exportLines)
    /** Vérification effective à chaque appel, jamais un booléen en cache. */
    fun logcatAccess(verifyReadLogs: () -> Boolean,
                     isSystemApp: Boolean = false): LogcatAccess =
        LogcatPlanner.planForCollect(verifyReadLogs, isSystemApp).access
}
