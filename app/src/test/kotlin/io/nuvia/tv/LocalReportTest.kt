package io.nuvia.tv

import io.nuvia.design.core.EngineRenderProfile
import io.nuvia.tv.feature.settings.*
import kotlin.test.*

class LocalReportTest {
    private fun report(generation: Long) =
        LocalReport.prepare(36, EngineRenderProfile.REDUCED, 1_000L, generation)

    @Test fun onlyConfirmedCurrentReportCanBeSaved() {
        val initial = report(1)
        val approved = assertNotNull(initial.confirm(1_001L))
        val scopes = listOf(approved.scope)
        val armed = armDiagnosticsExport(approved.ui, DiagnosticsExportMethod.SAF_CREATE_DOCUMENT, scopes, 1_002L)
        val request = assertNotNull(confirmArmedDiagnosticsExport(approved.ui, armed, scopes, 1_003L))
        assertNull(initial.checkedBytes(request, 1_004L))
        assertNull(report(2).confirm(1_001L)?.checkedBytes(request, 1_004L))
        assertNull(approved.checkedBytes(request.copy(method = DiagnosticsExportMethod.FILE_PROVIDER_SHARE), 1_004L))
        assertNull(approved.checkedBytes(request, 1_000L + LocalReport.DURATION))
        assertNull(approved.checkedBytes(request, 999L))
        val bytes = assertNotNull(approved.checkedBytes(request, 1_004L))
        assertEquals(approved.ui.preview.totalBytes, bytes.size)
        assertEquals("Android API : 36\nProfil sélectionné : REDUCED\n", bytes.decodeToString())
    }
}
