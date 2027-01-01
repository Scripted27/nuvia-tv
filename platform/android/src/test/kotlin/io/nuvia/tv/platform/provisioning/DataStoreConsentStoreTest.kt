package io.nuvia.tv.platform.provisioning

import io.nuvia.tv.feature.provisioning.ConsentRevocationSignal
import io.nuvia.tv.provisioning.ConsentLoadResult
import io.nuvia.tv.provisioning.StoredConsent
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * NUV-LUM-007 negative tests for the DataStore consent store: absent,
 * corrupt and unreadable stay distinct and never become a consent;
 * round-trip and clear are exact.
 */
class DataStoreConsentStoreTest {

    private class FakeRaw : RawConsentStorage {
        var stored: String? = null
        var readError: Exception? = null
        override fun read(): String? {
            readError?.let { throw it }
            return stored
        }
        override fun write(encoded: String) { stored = encoded }
        override fun clear() { stored = null }
    }

    private val consent = StoredConsent(
        deviceId = "mibox-salon",
        operationName = "INSTALL_ASSISTED",
        scope = listOf("INSTALL_ASSISTED", "io.nuvia.tv"),
        grantedAtMillis = 1_700_000_000_000L,
        expiresAtMillis = 1_700_000_000_000L + 7L * 24 * 3600 * 1000,
        revoked = false,
        userAccepted = true,
    )

    @Test
    fun absentWhenNothingStored() {
        val store = DataStoreConsentStore.fromRaw(FakeRaw())
        assertEquals(ConsentLoadResult.Absent, store.load())
    }

    @Test
    fun roundTripPreservesEveryField() {
        val raw = FakeRaw()
        val store = DataStoreConsentStore.fromRaw(raw)
        store.save(consent)
        assertEquals(ConsentLoadResult.Loaded(consent), store.load())
    }

    @Test
    fun clearReturnsToAbsent() {
        val store = DataStoreConsentStore.fromRaw(FakeRaw())
        store.save(consent)
        store.clear()
        assertEquals(ConsentLoadResult.Absent, store.load())
    }

    @Test
    fun revokeAndClearRaisesSignalAndRefusesFollowingLoads() {
        val store = DataStoreConsentStore.fromRaw(FakeRaw())
        val signal = ConsentRevocationSignal()
        store.save(consent)
        store.revokeAndClear(signal)
        assertEquals(true, signal.isRevoked)
        assertEquals(ConsentLoadResult.Absent, store.load())
    }

    @Test
    fun corruptRecordIsCorruptNotAbsent() {
        val raw = FakeRaw().apply { stored = "not-a-consent" }
        val store = DataStoreConsentStore.fromRaw(raw)
        assertEquals(ConsentLoadResult.Corrupt, store.load())
    }

    @Test
    fun truncatedRecordIsCorrupt() {
        val raw = FakeRaw()
        val store = DataStoreConsentStore.fromRaw(raw)
        store.save(consent)
        raw.stored = raw.stored!!.dropLast(3)
        assertEquals(ConsentLoadResult.Corrupt, store.load())
    }

    @Test
    fun trailingBytesAreCorrupt() {
        val raw = FakeRaw()
        val store = DataStoreConsentStore.fromRaw(raw)
        store.save(consent)
        raw.stored = raw.stored + "1:x"
        assertEquals(ConsentLoadResult.Corrupt, store.load())
    }

    @Test
    fun storageCorruptionSignalIsCorrupt() {
        val raw = FakeRaw().apply { readError = ConsentStorageCorruptException() }
        val store = DataStoreConsentStore.fromRaw(raw)
        assertEquals(ConsentLoadResult.Corrupt, store.load())
    }

    @Test
    fun ioFailureIsUnreadableNotCorrupt() {
        val raw = FakeRaw().apply { readError = IOException("disk gone") }
        val store = DataStoreConsentStore.fromRaw(raw)
        assertEquals(ConsentLoadResult.Unreadable, store.load())
    }

    @Test
    fun codecRejectsUnknownVersionAndBadNumbers() {
        assertNull(ConsentCodec.decode("1:2"))
        assertNull(ConsentCodec.decode("x:1"))
        assertNull(ConsentCodec.decode(""))
    }

    @Test
    fun separatorLikeValuesRoundTrip() {
        val tricky = consent.copy(
            deviceId = "a:b/c|d",
            scope = listOf("x:y", "", "  spaced  "),
        )
        assertEquals(tricky, ConsentCodec.decode(ConsentCodec.encode(tricky)))
    }
}
