package io.nuvia.tv.platform

import android.content.Intent
import io.nuvia.tv.model.AppId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlatformLogicTest {

    private fun app(pkg: String, act: String, label: String, tv: Boolean) =
        DiscoveredApp(AppId(pkg, act), label, tv)

    @Test fun tvEntriesSortBeforePhoneEntries() {
        val sorted = sortDiscovered(
            listOf(
                app("b.app", "b.Main", "Alpha", tv = false),
                app("a.app", "a.Main", "Zulu", tv = true),
            ),
        )
        assertEquals("Zulu", sorted.first().label)
    }

    @Test fun dedupeKeepsTvEntryPointForSameActivity() {
        val deduped = dedupeDiscovered(
            listOf(
                app("a.app", "a.Main", "A", tv = false),
                app("a.app", "a.Main", "A", tv = true),
                app("a.app", "a.Other", "A other", tv = false),
            ),
        )
        assertEquals(2, deduped.size)
        assertTrue(deduped.first { it.id.activityName == "a.Main" }.isTvApp)
    }

    @Test fun appIdEncodingRoundTrips() {
        val id = AppId("com.example.tv", "com.example.tv.MainActivity")
        assertEquals(id, decodeAppId(encodeAppId(id)))
    }

    @Test fun malformedAppIdsAreRejectedNotInvented() {
        assertNull(decodeAppId(""))
        assertNull(decodeAppId("no-separator"))
        assertNull(decodeAppId("/activity"))
        assertNull(decodeAppId("package/"))
        assertNull(decodeAppId(" / "))
    }

    @Test fun catalogCacheEncodingRoundTripsAndSkipsGarbage() {
        val apps = listOf(
            app("a.app", "a.Main", "Alpha", tv = true),
            app("b.app", "b.Main", "Beta", tv = false),
        )
        val encoded = apps.joinToString("\n") {
            listOf(encodeAppId(it.id), it.label, if (it.isTvApp) "tv" else "app").joinToString("\t")
        } + "\ngarbage-line\nbad\tonly-two"
        assertEquals(apps, decodeCatalog(encoded))
    }

    @Test fun sha256HexMatchesKnownVectors() {
        // FIPS 180-4 examples.
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            sha256Hex(ByteArray(0)),
        )
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            sha256Hex("abc".toByteArray(Charsets.UTF_8)),
        )
    }

    @Test fun packageChangeKinds() {
        assertEquals(PackageChangeKind.ADDED, packageChangeKind(Intent.ACTION_PACKAGE_ADDED, false))
        assertEquals(PackageChangeKind.REPLACED, packageChangeKind(Intent.ACTION_PACKAGE_ADDED, true))
        assertEquals(PackageChangeKind.REMOVED, packageChangeKind(Intent.ACTION_PACKAGE_REMOVED, false))
        assertEquals(PackageChangeKind.REPLACED, packageChangeKind(Intent.ACTION_PACKAGE_REMOVED, true))
        assertEquals(PackageChangeKind.CHANGED, packageChangeKind(Intent.ACTION_PACKAGE_CHANGED, false))
        assertEquals(PackageChangeKind.REPLACED, packageChangeKind(Intent.ACTION_PACKAGE_REPLACED, false))
        assertNull(packageChangeKind(Intent.ACTION_BOOT_COMPLETED, false))
        assertNull(packageChangeKind(null, false))
    }
}
