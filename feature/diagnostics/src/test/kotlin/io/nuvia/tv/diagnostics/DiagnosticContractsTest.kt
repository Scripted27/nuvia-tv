package io.nuvia.tv.diagnostics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DiagnosticContractsTest {
    @Test fun splitPrivateBlocksAreMaskedBeforeTruncation() {
        for (kind in listOf("RSA PRIVATE KEY", "PGP PRIVATE KEY BLOCK", "OPENSSH PRIVATE KEY")) {
            val start = "E/demo: -----BEGIN $kind-----"
            val end = "E/demo: -----END $kind-----"
            val lines = listOf(start, "E/demo: fixture-only", end, "healthy")
            val redacted = DiagnosticRedactor.redactLines(lines)
            assertEquals(List(3) { DiagnosticRedactor.MASK } + "healthy", redacted)
            assertEquals(List(2) { DiagnosticRedactor.MASK }, DiagnosticRedactor.redactLines(lines.take(2)))
            assertFalse(bundle(lines.map { event(it) }).events.any { "fixture-only" in it.message })
            val preview = bundle(emptyList()).copy(logcatLines = lines).preview()
            assertFalse(preview.lines.any { "fixture-only" in it })
        }
    }

    @Test fun retentionAndSnapshotsDoNotDependOnSubsequentWrites() {
        var now = 1000L
        val buffer = StructuredLogBuffer(3, RetentionPolicy(maxAgeMillis = 10L)) { now }
        val fields = mutableMapOf("count" to "1", "other" to "2")
        buffer.add(event("first", fields))
        fields["count"] = "changed"
        assertEquals("1", buffer.snapshot().single().attributes["count"])
        now += 11L
        assertEquals(0, buffer.size)
    }

    @Test fun truncationCountsNewlinesAndRealUtf8Bytes() {
        val lines = List(4000) { "old" } + listOf("é", "ok")
        assertEquals(listOf("é", "ok") to true, LogcatPolicy(maxBytes = 6).truncate(lines))
        assertEquals(listOf("ok") to true, LogcatPolicy(maxBytes = 5).truncate(lines))
        assertEquals(emptyList<String>() to true, LogcatPolicy(maxBytes = 2).truncate(lines))
    }

    @Test fun exportedTextUsesTheCorrectMimeAndSuffix() {
        assertEquals("text/plain", ExportPolicy.MIME_TYPE)
        assertEquals("report.txt", ExportPolicy.sanitizeFileName("report.json"))
        assertEquals("report.txt", ExportPolicy.sanitizeFileName("report.txt"))
    }

    @Test fun compressedAddressesAreRemovedFromFreeText() {
        for (address in listOf("2001:db8::1", "::1", "fe80::a%wlan0", "2001:db8:0:1::42")) {
            assertEquals("peer " + DiagnosticRedactor.MASK, DiagnosticRedactor.redactText("peer " + address))
        }
    }

    @Test fun sensitiveFieldsWithSpacesAreRemovedBeforePreview() {
        val value = DiagnosticRedactor.redactText("wifi SSID=Private Network\nserial: X-123")
        assertFalse(value.contains("Private"))
        assertFalse(value.contains("Network"))
        assertFalse(value.contains("X-123"))
    }


    private fun event(message: String, attributes: Map<String, String> = emptyMap()) =
        DiagnosticEvent(1_000L, DiagnosticLevel.WARN, DiagnosticCategory.CATALOG, "catalog.test", message, attributes)

    private fun device() = DeviceDiagnosticSnapshot(
        appVersionCode = 1, appVersionName = "0.1", androidSdk = 34,
        formFactor = FormFactor.BOX_OR_STICK, ramBucket = SizeBucket.MEDIUM,
        storageBucket = SizeBucket.MEDIUM, displayBucket = "1080p",
        capabilities = setOf("live.hdmi=UNAVAILABLE"),
    )

    private fun bundle(events: List<DiagnosticEvent>) = DiagnosticBundle.build(
        generatedAtMillis = 2_000L, device = device(), events = events,
        errors = emptyList(), droppedEventCount = 0,
    )

    @Test fun emailIsRedacted() {
        val out = DiagnosticRedactor.redactText("échec pour imad.exemple@gmail.com")
        assertFalse(out.contains("@"))
        assertTrue(out.contains(DiagnosticRedactor.MASK))
    }

    @Test fun ipAndMacAreRedacted() {
        val out = DiagnosticRedactor.redactText("box 192.168.1.75 mac AA:BB:CC:DD:EE:FF")
        assertFalse(out.contains("192.168"))
        assertFalse(out.contains("AA:BB"))
    }

    @Test fun tokenAndBearerAreRedacted() {
        val out = DiagnosticRedactor.redactText("Authorization Bearer abcdef123456 token=xyz")
        assertFalse(out.contains("abcdef123456"))
        assertFalse(out.contains("xyz"))
    }

    @Test fun sensitiveAttributeKeysAreMasked() {
        val out = DiagnosticRedactor.redactAttributes(
            mapOf("serial" to "XYZ123", "android_id" to "abc", "count" to "42"),
        )
        assertEquals(DiagnosticRedactor.MASK, out["serial"])
        assertEquals(DiagnosticRedactor.MASK, out["android_id"])
        assertEquals("42", out["count"])
    }

    @Test fun compoundCredentialKeysAreRedactedInTextAndAttributes() {
        val sentinel = "fixture-sensitive-value"
        val names = listOf("access_token", "refreshToken", "client-secret", "X-API-Key",
            "session.id", "DEVICE_SERIAL", "set cookie", "idToken", "private_key")
        for (name in names) {
            assertFalse(sentinel in DiagnosticRedactor.redactText("\"$name\": \"$sentinel\""), name)
            assertEquals(DiagnosticRedactor.MASK, DiagnosticRedactor.redactAttributes(mapOf(name to sentinel))[name], name)
            val built = bundle(listOf(event("$name=$sentinel", mapOf(name to sentinel))))
            assertFalse(built.preview().lines.any { sentinel in it }, name)
        }
        assertEquals("event_count=42", DiagnosticRedactor.redactText("event_count=42"))
        assertEquals("42", DiagnosticRedactor.redactAttributes(mapOf("event_count" to "42"))["event_count"])
    }

    @Test fun personalPathAndUrlQueryAreRedacted() {
        val out = DiagnosticRedactor.redactText(
            "fichier /storage/emulated/0/Download/secret.txt via https://exemple.fr/a?token=1",
        )
        assertFalse(out.contains("secret.txt"))
        assertFalse(out.contains("token=1"))
        assertTrue(out.contains("https://exemple.fr/a"))
    }

    @Test fun bundleBuildRedactsEverything() {
        val b = bundle(listOf(event("contact a@b.fr", mapOf("ssid" to "Maison"))))
        assertFalse(b.events.single().message.contains("@"))
        assertEquals(DiagnosticRedactor.MASK, b.events.single().attributes["ssid"])
    }

    @Test fun bufferIsBoundedAndCountsDrops() {
        val buffer = StructuredLogBuffer(capacity = 3)
        repeat(5) { buffer.add(event("m$it")) }
        assertEquals(3, buffer.size)
        assertEquals(2L, buffer.droppedCount)
        assertEquals("m2", buffer.snapshot().first().message)
    }

    @Test fun retentionExpiresOldEvents() {
        val policy = RetentionPolicy(maxEvents = 10, maxAgeMillis = 1_000L)
        assertTrue(policy.isExpired(event("x").copy(timestampMillis = 0L), nowMillis = 2_000L))
        assertFalse(policy.isExpired(event("x").copy(timestampMillis = 1_500L), nowMillis = 2_000L))
    }

    @Test fun logcatTruncationKeepsRecentAndFlags() {
        val policy = LogcatPolicy(maxLines = 2, maxBytes = 10_000)
        val (kept, truncated) = policy.truncate(listOf("a", "b", "c"))
        assertEquals(listOf("b", "c"), kept)
        assertTrue(truncated)
    }

    @Test fun logcatByteLimitIsEnforced() {
        val policy = LogcatPolicy(maxLines = 100, maxBytes = 5)
        val (kept, truncated) = policy.truncate(listOf("12345", "67890"))
        assertTrue(kept.sumOf { it.length + 1 } <= 5)
        assertTrue(truncated)
    }

    @Test fun previewListsExclusions() {
        val preview = bundle(listOf(event("ok"))).preview()
        assertEquals(1, preview.eventCount)
        assertTrue(preview.excludedByDesign.any { it.contains("jetons") })
        assertTrue(preview.includedSections.contains("appareil anonymisé"))
    }

    @Test fun exportRefusedWithoutUserGesture() {
        val preview = bundle(listOf(event("ok"))).preview()
        val decision = ExportPolicy.evaluateConfirmed(
            preview, preview.confirm(), preview.lines,
            ExportMethod.SAF_CREATE_DOCUMENT,
            userInitiated = false, requestedFileName = "diag",
        )
        assertEquals(ExportDecision.Rejected(ExportRejection.NOT_USER_INITIATED), decision)
    }

    @Test fun exportRefusedWithoutPreview() {
        val preview = bundle(listOf(event("ok"))).preview()
        val decision = ExportPolicy.evaluateConfirmed(
            preview, null, preview.lines, ExportMethod.FILE_PROVIDER_SHARE,
            userInitiated = true, requestedFileName = "diag",
        )
        assertEquals(ExportDecision.Rejected(ExportRejection.PREVIEW_NOT_CONFIRMED), decision)
    }

    @Test fun exportRefusedWhenEmpty() {
        val preview = ExportPreview(lines = emptyList())
        val decision = ExportPolicy.evaluateConfirmed(
            preview, preview.confirm(), preview.lines,
            ExportMethod.SAF_CREATE_DOCUMENT,
            userInitiated = true, requestedFileName = "diag",
        )
        assertEquals(ExportDecision.Rejected(ExportRejection.EMPTY_BUNDLE), decision)
    }

    @Test fun exportAllowedWithGestureAndPreview() {
        val preview = bundle(listOf(event("ok"))).preview()
        val decision = ExportPolicy.evaluateConfirmed(
            preview, preview.confirm(), preview.lines,
            ExportMethod.SAF_CREATE_DOCUMENT,
            userInitiated = true, requestedFileName = "nuvia-diag",
        )
        assertEquals(
            ExportDecision.Allowed(ExportMethod.SAF_CREATE_DOCUMENT, "nuvia-diag.txt"),
            decision,
        )
    }

    @Test fun fileNameSanitizationBlocksPaths() {
        assertEquals("evil.txt", ExportPolicy.sanitizeFileName("../../evil"))
        assertEquals(null, ExportPolicy.sanitizeFileName(".hidden"))
        assertEquals(null, ExportPolicy.sanitizeFileName("   "))
    }
}
