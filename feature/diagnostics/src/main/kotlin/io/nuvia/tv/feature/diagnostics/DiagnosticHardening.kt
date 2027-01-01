package io.nuvia.tv.feature.diagnostics

/** Corrections audit architecte 2027-01-01 : filtrage avant aperçu et export,
 *  taille UTF-8 réelle, export identique à l'aperçu validé, READ_LOGS jamais
 *  déduit du statut système. */
object DiagnosticHardening {
    private val sensitive = Regex("(?i)(token|password|secret|api[_-]?key|bearer)\\s*[:=]\\s*\\S+")
    private val email = Regex("[\\w.+-]+@[\\w-]+\\.[\\w.]+")
    fun filter(line: String): String =
        email.replace(sensitive.replace(line, "$1=•••"), "•••@•••")
    fun utf8Bytes(lines: List<String>): Int =
        lines.sumOf { it.toByteArray(Charsets.UTF_8).size + 1 }
    fun exportMatchesPreview(preview: ExportPreview, exportLines: List<String>): Boolean =
        preview.lines == exportLines && preview.totalBytes == utf8Bytes(exportLines)
    fun logcatAccess(hasReadLogsGranted: Boolean): LogcatAccess =
        if (hasReadLogsGranted) LogcatAccess.FULL_WITH_PERMISSION else LogcatAccess.OWN_PROCESS
}
