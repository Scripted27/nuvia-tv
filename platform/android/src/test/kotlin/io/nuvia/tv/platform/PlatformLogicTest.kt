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

class LauncherAppAdapterTest {
    private fun app(pkg: String, act: String, label: String, tv: Boolean) =
        DiscoveredApp(AppId(pkg, act), label, tv)

    @Test fun adapterRoundTripsWithoutLoss() {
        val discovered = listOf(
            app("a.app", "a.Main", "Alpha", tv = true),
            app("b.app", "b.Main", "Beta", tv = false),
        )
        val entries = discovered.toCatalogEntries(LauncherPreferences())
        // The common contract alone would drop isTvApp; the entry keeps it.
        assertEquals(discovered, entries.map { it.toDiscoveredApp() })
        assertEquals(listOf(true, false), entries.map { it.isTvApp })
        assertEquals(discovered.map { it.toLauncherApp() }, entries.map { it.app })
    }

    @Test fun favouritesKeepStableIdentityAndOrder() {
        val alpha = app("a.app", "a.Main", "Alpha", tv = true)
        val beta = app("b.app", "b.Main", "Beta", tv = true)
        val gamma = app("c.app", "c.Main", "Gamma", tv = false)
        val prefs = LauncherPreferences(
            favourites = setOf(alpha.id, gamma.id),
            favouriteOrder = listOf(gamma.id, alpha.id),
        )
        val entries = listOf(alpha, beta, gamma).toCatalogEntries(prefs)
        assertEquals(listOf(gamma.id, alpha.id, beta.id), entries.map { it.app.id })
        assertEquals(listOf(0, 1, null), entries.map { it.favouriteRank })

        // Same package+activity, new label after an update: still favourite.
        val renamed = alpha.copy(label = "Alpha 2")
        val after = listOf(renamed, beta, gamma).toCatalogEntries(prefs)
        assertTrue(after.first { it.app.id == alpha.id }.isFavourite)

        // Renamed activity = different identity, never silently merged.
        val moved = app("a.app", "a.NewMain", "Alpha", tv = true)
        val movedEntries = listOf(moved, beta, gamma).toCatalogEntries(prefs)
        assertTrue(!movedEntries.first { it.app.id == moved.id }.isFavourite)
    }
}

class RefreshGateTest {

    @Test fun onlyLatestRefreshMayApply() {
        val gate = RefreshGate()
        val first = gate.begin()
        assertTrue(gate.isCurrent(first))
        val second = gate.begin()
        // The slow stale refresh must apply nothing: no show/store/prune.
        assertTrue(!gate.isCurrent(first))
        assertTrue(gate.isCurrent(second))
    }

    @Test fun burstLeavesExactlyOneCurrentToken() {
        val gate = RefreshGate()
        val tokens = (1..100).map { gate.begin() }
        assertEquals(listOf(tokens.last()), tokens.filter { gate.isCurrent(it) })
    }

    @Test fun invalidateStalesEveryOutstandingToken() {
        val gate = RefreshGate()
        val token = gate.begin()
        gate.invalidate()
        assertTrue(!gate.isCurrent(token))
        // A refresh started after invalidation works normally again.
        assertTrue(gate.isCurrent(gate.begin()))
    }

    @Test fun zeroTokenIsNeverCurrent() {
        assertTrue(!RefreshGate().isCurrent(0L))
    }

    @Test fun concurrentBeginsLeaveExactlyTheMaxTokenCurrent() {
        val gate = RefreshGate()
        val tokens = java.util.Collections.synchronizedList(mutableListOf<Long>())
        val threads = (1..8).map {
            Thread { repeat(50) { tokens.add(gate.begin()) } }
        }
        threads.forEach { it.start() }
        threads.forEach { it.join() }
        assertEquals(400, tokens.size)
        assertEquals(listOf(tokens.max()), tokens.filter { gate.isCurrent(it) })
    }
}
