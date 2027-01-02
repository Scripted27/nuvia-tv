package io.nuvia.tv

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.nuvia.design.core.EngineRenderProfile
import io.nuvia.tv.feature.settings.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Real Android contract, isolated picker seam: no external provider or user data touched. */
@RunWith(AndroidJUnit4::class)
class LocalReportExportInstrumentedTest {
    @Test fun consentPreviewExpiryRevocationAndAbsentPickerFailClosed() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val now = 1000L
            val initial = LocalReport.prepare(36, EngineRenderProfile.REDUCED, now, 1)
            val confirmed = requireNotNull(initial.confirm(now + 1))
            val scopes = listOf(confirmed.scope)
            val armed = armDiagnosticsExport(confirmed.ui, DiagnosticsExportMethod.SAF_CREATE_DOCUMENT, scopes, now + 2)
            val request = requireNotNull(confirmArmedDiagnosticsExport(confirmed.ui, armed, scopes, now + 3))
            val controls = ReportControls()
            var launches = 0
            val picker: (String) -> Unit = { name ->
                assertEquals("nuvia-diagnostics.txt", name)
                launches++
            }
            controls.report = initial
            assertEquals(ReportLaunchResult.REFUSED, controls.requestSave(request, now + 4, picker))
            assertEquals(0, launches)
            controls.report = confirmed
            assertEquals(ReportLaunchResult.STARTED, controls.requestSave(request, now + 4, picker))
            assertEquals(1, launches)
            assertNotNull(controls.pending)
            assertEquals("Android API : 36\nProfil sélectionné : REDUCED\n",
                confirmed.checkedBytes(request, now + 4)?.decodeToString())
            controls.clear()
            assertEquals(ReportLaunchResult.REFUSED, controls.requestSave(request, now + 5, picker))
            controls.report = confirmed
            assertEquals(ReportLaunchResult.REFUSED, controls.requestSave(request, now + LocalReport.DURATION, picker))
            controls.report = confirmed
            assertEquals(ReportLaunchResult.UNAVAILABLE, controls.requestSave(request, now + 4) {
                throw ActivityNotFoundException("synthetic absent picker")
            })
            assertNull(controls.pending)
            assertNull(controls.report)
            assertEquals(1, launches)
        }
    }

    @Test fun platformContractRequestsOnlyTextCreateDocument() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = ActivityResultContracts.CreateDocument("text/plain").createIntent(context, "nuvia-diagnostics.txt")
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, intent.action)
        assertEquals("text/plain", intent.type)
        assertEquals("nuvia-diagnostics.txt", intent.getStringExtra(Intent.EXTRA_TITLE))
    }
}
