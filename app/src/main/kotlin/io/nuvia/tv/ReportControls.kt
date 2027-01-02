package io.nuvia.tv

import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import io.nuvia.design.core.EngineRenderProfile
import io.nuvia.design.ui.EngineDialog
import io.nuvia.design.ui.EngineDialogInitialFocus
import io.nuvia.design.ui.EngineText
import io.nuvia.tv.feature.settings.*
import kotlinx.coroutines.*
import java.io.IOException

internal enum class ReportLaunchResult { STARTED, REFUSED, UNAVAILABLE }

internal class ReportControls {
    var report by mutableStateOf<LocalReport?>(null)
    var pending by mutableStateOf<DiagnosticsExportRequest?>(null)
    var asking by mutableStateOf(false)
    var generation = 0L
    fun clear() {
        pending = null
        report = null
        asking = false
    }
    /** Does not start a picker unless an unexpired, confirmed snapshot is present. */
    fun requestSave(request: DiagnosticsExportRequest, now: Long, launch: (String) -> Unit): ReportLaunchResult {
        val bytes = report?.checkedBytes(request, now)
        if (pending != null || bytes == null) {
            bytes?.fill(0)
            clear()
            return ReportLaunchResult.REFUSED
        }
        bytes.fill(0)
        pending = request
        return try {
            launch("nuvia-diagnostics.txt")
            ReportLaunchResult.STARTED
        } catch (_: RuntimeException) {
            clear()
            ReportLaunchResult.UNAVAILABLE
        }
    }
    val state: DiagnosticsUiState get() =
        if (pending != null) DiagnosticsUiState.Sharing else report?.ui ?: DiagnosticsUiState.Idle
}

@Composable
internal fun LocalReportControls(
    profile: EngineRenderProfile,
    content: @Composable (ReportControls, (DiagnosticsExportRequest) -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val controls = remember { ReportControls() }
    DisposableEffect(controls) { onDispose { controls.clear() } }
    val current = controls.report
    LaunchedEffect(current?.scope?.expiresAtMillis) {
        val deadline = current?.scope?.expiresAtMillis ?: return@LaunchedEffect
        delay((deadline - System.currentTimeMillis()).coerceIn(0L, LocalReport.DURATION))
        controls.clear()
    }
    fun notifyUser(message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val request = controls.pending
        val report = controls.report
        controls.clear()
        if (uri == null) {
            notifyUser("Enregistrement annulé")
        } else if (uri.scheme != "content" || report == null || request == null) {
            notifyUser("Autorisation absente ou expirée")
        } else {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    val bytes = report.checkedBytes(request, System.currentTimeMillis())
                        ?: return@withContext false
                    try {
                        val out = context.contentResolver.openOutputStream(uri, "wt")
                            ?: return@withContext false
                        out.use {
                            ensureActive()
                            if (!report.valid(System.currentTimeMillis())) return@withContext false
                            it.write(bytes)
                        }
                        true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: IOException) {
                        false
                    } catch (_: RuntimeException) {
                        false
                    } finally {
                        bytes.fill(0)
                    }
                }
                notifyUser(if (ok) "Rapport enregistré" else "Enregistrement impossible ou autorisation expirée")
            }
        }
    }
    if (controls.asking) {
        EngineDialog(
            title = "Préparer un rapport local ?",
            primaryLabel = "Autoriser",
            secondaryLabel = "Annuler",
            initialFocus = EngineDialogInitialFocus.SECONDARY,
            onDismiss = controls::clear,
            onSecondary = controls::clear,
            onPrimary = {
                controls.asking = false
                controls.generation++
                controls.report = LocalReport.prepare(
                    Build.VERSION.SDK_INT, profile, System.currentTimeMillis(), controls.generation,
                )
            },
        ) {
            EngineText("Version Android et profil de rendu uniquement. Aucun journal ni identifiant. Accord valable cinq minutes, révocable. Après relecture, choisissez un emplacement. Un fournisseur en ligne peut synchroniser le fichier.")
        }
    }
    content(controls) { request ->
        when (controls.requestSave(request, System.currentTimeMillis()) { save.launch(it) }) {
            ReportLaunchResult.STARTED -> Unit
            ReportLaunchResult.REFUSED -> notifyUser("Enregistrement refusé")
            ReportLaunchResult.UNAVAILABLE -> notifyUser("Sélecteur de documents indisponible")
        }
    }
}
