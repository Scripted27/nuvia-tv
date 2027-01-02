package io.nuvia.tv.model

import java.text.Normalizer
import java.util.Locale

/** Stateless local search; no network, storage or telemetry. */
object LocalAppSearch {
    private val marks = Regex("\\p{M}+")
    private val separators = Regex("[^\\p{L}\\p{N}]+")
    private fun normalize(value: String): String =
        separators.replace(
            marks.replace(Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFKD), ""),
            " "
        ).trim()

    fun hasTerms(query: String): Boolean = normalize(query).isNotEmpty()

    fun find(apps: List<LauncherApp>, query: String, limit: Int = 50): List<LauncherApp> {
        require(limit >= 0)
        val normalized = normalize(query)
        val tokens = normalized.split(' ').filter { it.isNotEmpty() }
        return apps.asSequence().mapNotNull { app ->
            val label = normalize(app.label)
            val pkg = normalize(app.id.packageName)
            val activity = normalize(app.id.activityName)
            if (!tokens.all { it in label || it in pkg || it in activity }) return@mapNotNull null
            val rank = when {
                normalized.isEmpty() -> 0
                label == normalized -> 0
                label.startsWith(normalized) -> 1
                tokens.all { token -> label.split(' ').any { it.startsWith(token) } } -> 2
                tokens.all { it in label } -> 3
                else -> 4
            }
            Triple(app, rank, label)
        }.sortedWith(compareBy<Triple<LauncherApp, Int, String>> { it.second }
            .thenBy { it.third }.thenBy { it.first.id.packageName }.thenBy { it.first.id.activityName }
            .thenBy { it.first.label })
            .map { it.first }.distinctBy { it.id }.take(limit).toList()
    }
}
