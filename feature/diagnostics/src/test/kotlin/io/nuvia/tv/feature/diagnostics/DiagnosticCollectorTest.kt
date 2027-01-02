package io.nuvia.tv.feature.diagnostics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DiagnosticCollectorTest {
    @Test fun splitKeyIsRemovedFromOwnFullAndExportPaths() {
        val input = listOf("-----BEGIN PRIVATE KEY-----", "fixture-only", "-----END PRIVATE KEY-----")
        for (granted in listOf(false, true)) {
            val result = LogcatPlanner.collectLogcat({ granted }, false, { input }, { input })
            assertFalse(result.lines.any { "fixture-only" in it })
        }
        val preview = DiagnosticExporter.preview(emptyMap(), input, emptyMap())
        assertFalse(preview.lines.any { "fixture-only" in it })
    }

    @Test fun ipAndMacExcluded() {
        val s = DiagnosticCollector.snapshot(RawDeviceInfo(null,null,null,null,null,
            null,null,null,null,null,null,null,null,null,null,"192.168.1.75","aa:bb:cc:dd:ee:ff",null,null))
        assertTrue(s.isEmpty())
    }
    @Test fun fingerprintExcluded() {
        val s = DiagnosticCollector.snapshot(RawDeviceInfo(null,null,null,null,
            "Xiaomi/brand/device:14/UKQ1/1234567:user/release-keys",
            null,null,null,null,null,null,null,null,null,null,null,null,null,null))
        assertTrue(s.isEmpty())
    }
    @Test fun nullsOmitted() {
        val s = DiagnosticCollector.snapshot(RawDeviceInfo("Xiaomi",null,null,34,null,
            null,null,null,null,1920,1080,320,60f,null,"wifi",null,null,null,null))
        assertEquals(mapOf("api" to "34", "displayBucket" to "1080p"), s)
        assertFalse(s.containsKey("model"))
    }
    @Test fun perfBoundedAndSummary() {
        val r = PerfRecorder(3)
        repeat(5) { r.record("cold", (it + 1) * 100L, it.toLong()) }
        assertEquals(3, r.all().size); assertEquals(2L, r.dropped)
        assertEquals(500L, r.summary()["max"])
    }
    @Test fun logcatOwnProcessWithoutPermission() {
        assertEquals(LogcatAccess.OWN_PROCESS,
            LogcatPlanner.planForCollect({ false }, false).access)
        assertEquals(LogcatAccess.FULL_WITH_PERMISSION,
            LogcatPlanner.planForCollect({ true }, false).access)
    }
    @Test fun exportNeedsGestureAndPreview() {
        val p = DiagnosticExportFlow.preview(mapOf("model" to "MiTV"), listOf("boot"), emptyMap())
        assertTrue(DiagnosticExportFlow.export(p, p.confirm(), false, "diag")
            is DiagnosticExportResult.Refused)
        assertTrue(DiagnosticExportFlow.export(p, null, true, "diag")
            is DiagnosticExportResult.Refused)
        assertTrue(DiagnosticExportFlow.export(p, p.confirm(), true, "diag")
            is DiagnosticExportResult.Exported)
    }
    @Test fun previewListsExclusions() {
        val p = DiagnosticExporter.preview(mapOf("model" to "MiTV"), listOf("boot"), mapOf("p50" to 10L))
        assertTrue(p.excluded.isNotEmpty()); assertTrue(p.lines.any { it.contains("MiTV") })
    }
}
