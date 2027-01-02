package io.nuvia.tv.platform.provisioning

import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.nuvia.tv.feature.provisioning.ConsentRevocationSignal
import io.nuvia.tv.provisioning.ConsentLoadResult
import io.nuvia.tv.provisioning.ConsentStore
import io.nuvia.tv.provisioning.StoredConsent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/**
 * NUV-LUM-007, INT-V34 step 03: Android/DataStore implementation of the
 * consent storage contract owned by Diagnostics ([ConsentStore]). Validity rules
 * (device, operation, scope, 30-day bound, revocation) stay in the
 * provisioning contract; this class only persists and reloads faithfully.
 *
 * Absent, corrupt and unreadable are distinguished and all lead to refusal
 * in the contract: no consent is ever invented here. The record is stored
 * as one length-prefixed string in a dedicated DataStore file, written in a
 * single atomic edit, so a crash cannot leave a half-written consent.
 * Nothing sensitive is logged; the stored record holds no secret.
 */
class DataStoreConsentStore private constructor(
    private val raw: RawConsentStorage,
) : ConsentStore {

    override fun load(): ConsentLoadResult {
        val encoded = try {
            raw.read()
        } catch (e: ConsentStorageCorruptException) {
            return ConsentLoadResult.Corrupt
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return ConsentLoadResult.Unreadable
        } ?: return ConsentLoadResult.Absent
        val consent = ConsentCodec.decode(encoded)
            ?: return ConsentLoadResult.Corrupt
        return ConsentLoadResult.Loaded(consent)
    }

    override fun save(consent: StoredConsent) {
        raw.write(ConsentCodec.encode(consent))
    }

    override fun clear() {
        raw.clear()
    }

    /**
     * Revocation wiring for the host callbacks (`onRevokeAdb`,
     * `onDiagnosticsConsentScopeChange`): the shared signal is raised
     * first so an operation still revocable in flight stops, then the
     * stored record is erased so every following
     * `ProvisioningFlow.executeStoredOnce` loads `Absent` and refuses
     * without calling its action. Revocation never undoes an operation
     * already finished; the provisioning contract journals that.
     */
    fun revokeAndClear(signal: ConsentRevocationSignal) {
        signal.revoke()
        raw.clear()
    }

    companion object {
        /** Production store backed by a dedicated DataStore file. */
        fun fromContext(context: Context): DataStoreConsentStore =
            DataStoreConsentStore(
                DataStoreRawConsentStorage(context.applicationContext.consentDataStore),
            )

        internal fun fromRaw(raw: RawConsentStorage): DataStoreConsentStore =
            DataStoreConsentStore(raw)
    }
}

/** Dedicated file: consent never mixes with launcher preferences. */
private val Context.consentDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "provisioning_consent")

/** Raw single-record storage seam, faked in JVM tests. */
internal interface RawConsentStorage {
    /** Encoded record, or null when absent. Throws on unreadable/corrupt. */
    fun read(): String?
    fun write(encoded: String)
    fun clear()
}

/** The stored bytes exist but cannot be parsed as a consent record. */
internal class ConsentStorageCorruptException : Exception()

private class DataStoreRawConsentStorage(
    private val dataStore: DataStore<Preferences>,
) : RawConsentStorage {
    override fun read(): String? = try {
        runBlocking { dataStore.data.first()[KEY_CONSENT] }
    } catch (e: CorruptionException) {
        throw ConsentStorageCorruptException()
    }

    override fun write(encoded: String) {
        runBlocking {
            dataStore.edit { prefs -> prefs[KEY_CONSENT] = encoded }
        }
    }

    override fun clear() {
        runBlocking {
            dataStore.edit { prefs -> prefs.remove(KEY_CONSENT) }
        }
    }

    private companion object {
        val KEY_CONSENT = stringPreferencesKey("stored_consent_v1")
    }
}

/**
 * Strict length-prefixed encoding: every field is `length:value`, so any
 * device id, operation name or scope entry round-trips without separator
 * escaping. Decoding rejects truncation, trailing bytes, bad numbers and
 * unknown versions as corrupt instead of guessing.
 */
internal object ConsentCodec {
    private const val VERSION = "1"
    private const val MAX_SCOPE_ENTRIES = 64
    private const val MAX_FIELD_LENGTH = 4_096

    fun encode(consent: StoredConsent): String {
        val fields = mutableListOf(
            VERSION,
            consent.deviceId,
            consent.operationName,
            consent.scope.size.toString(),
        )
        fields += consent.scope
        fields += consent.grantedAtMillis.toString()
        fields += consent.expiresAtMillis.toString()
        fields += consent.revoked.toString()
        fields += consent.userAccepted.toString()
        return fields.joinToString(separator = "") { "${it.length}:$it" }
    }

    fun decode(encoded: String): StoredConsent? {
        val reader = FieldReader(encoded)
        if (reader.next() != VERSION) return null
        val deviceId = reader.next() ?: return null
        val operationName = reader.next() ?: return null
        val scopeCount = reader.next()?.toIntOrNull() ?: return null
        if (scopeCount !in 0..MAX_SCOPE_ENTRIES) return null
        val scope = ArrayList<String>(scopeCount)
        repeat(scopeCount) { scope += reader.next() ?: return null }
        val grantedAt = reader.next()?.toLongOrNull() ?: return null
        val expiresAt = reader.next()?.toLongOrNull() ?: return null
        val revoked = reader.next()?.toBooleanStrictOrNull() ?: return null
        val userAccepted = reader.next()?.toBooleanStrictOrNull() ?: return null
        if (!reader.exhausted()) return null
        return StoredConsent(
            deviceId = deviceId,
            operationName = operationName,
            scope = scope,
            grantedAtMillis = grantedAt,
            expiresAtMillis = expiresAt,
            revoked = revoked,
            userAccepted = userAccepted,
        )
    }

    private class FieldReader(private val input: String) {
        private var index = 0

        fun next(): String? {
            val colon = input.indexOf(':', index)
            if (colon <= index) return null
            val length = input.substring(index, colon).toIntOrNull() ?: return null
            if (length !in 0..MAX_FIELD_LENGTH) return null
            val start = colon + 1
            val end = start + length
            if (end > input.length) return null
            index = end
            return input.substring(start, end)
        }

        fun exhausted(): Boolean = index == input.length
    }
}
