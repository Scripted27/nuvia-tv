package io.nuvia.tv.platform.oem

import io.nuvia.tv.model.SettingsKind

/**
 * NUV-NOI-006 — verified OEM adapters, indexed by exact device + build.
 *
 * A manufacturer fallback is offered ONLY when every identity field
 * matches a hardware-verified record: manufacturer, model, product,
 * build fingerprint and build type, plus the exact component, a proof
 * reference and the verification date. There is no fuzzy matching and
 * no fallback to a sibling model or a newer build: any mismatch means
 * the adapter does not exist for this device.
 */
data class OemDeviceIdentity(
    val manufacturer: String,
    val model: String,
    val product: String,
    val fingerprint: String,
    /** Build.TYPE: "user", "userdebug" or "eng". */
    val buildType: String,
) {
    init {
        require(manufacturer.isNotBlank()) { "manufacturer must not be blank" }
        require(model.isNotBlank()) { "model must not be blank" }
        require(product.isNotBlank()) { "product must not be blank" }
        require(fingerprint.isNotBlank()) { "fingerprint must not be blank" }
        require(buildType.isNotBlank()) { "buildType must not be blank" }
    }

    /** Exact index key; manufacturer compared case-insensitively only. */
    internal fun key(): List<String> = listOf(
        manufacturer.lowercase(), model, product, fingerprint, buildType)
}

data class VerifiedOemAdapter(
    val id: String,
    val kind: SettingsKind,
    val manufacturer: String,
    val model: String,
    val product: String,
    val fingerprint: String,
    val buildType: String,
    /** Exact explicit component "package/class" proven on hardware. */
    val component: String,
    /** Proof reference: capture/journal/report identifier, never a claim. */
    val proof: String,
    /** ISO date (yyyy-MM-dd) of the hardware verification. */
    val verifiedOn: String,
    val note: String,
) {
    init {
        require(id.isNotBlank())
        require(manufacturer.isNotBlank()) { "adapter $id: manufacturer required" }
        require(model.isNotBlank()) { "adapter $id: model required" }
        require(product.isNotBlank()) { "adapter $id: product required" }
        require(fingerprint.isNotBlank()) { "adapter $id: fingerprint required" }
        require(buildType.isNotBlank()) { "adapter $id: buildType required" }
        require(component.contains('/') &&
            component.substringBefore('/').isNotBlank() &&
            component.substringAfter('/').isNotBlank()) {
            "adapter $id: exact component package/class required"
        }
        require(proof.isNotBlank()) { "adapter $id: proof reference required" }
        require(verifiedOn.matches(Regex("""\d{4}-\d{2}-\d{2}"""))) {
            "adapter $id: verifiedOn must be an ISO date yyyy-MM-dd"
        }
    }

    val identity: OemDeviceIdentity
        get() = OemDeviceIdentity(manufacturer, model, product, fingerprint, buildType)

    fun matches(identity: OemDeviceIdentity?): Boolean =
        identity != null && identity.key() == this.identity.key()

    fun toCandidate(): OemSettingsCandidate = OemSettingsCandidate(
        id = id,
        kind = kind,
        action = null,
        component = component,
        verification = OemVerification.VERIFIED_ON_HARDWARE,
        note = note,
        role = OemCandidateRole.SPECIFIC,
        verifiedAdapter = this,
    )
}

/**
 * Index of verified adapters by exact device+build identity.
 * Lookup is exact-match only: no manufacturer-only, model-family or
 * build-prefix fallback exists anywhere in this registry.
 */
class VerifiedOemAdapterRegistry(
    adapters: List<VerifiedOemAdapter> = emptyList(),
) {
    private val byIdentity = LinkedHashMap<List<String>, MutableList<VerifiedOemAdapter>>()
    private val ids = HashSet<String>()

    init { adapters.forEach { register(it) } }

    fun register(adapter: VerifiedOemAdapter) {
        require(adapter.id !in ids) { "duplicate verified adapter ${adapter.id}" }
        ids += adapter.id
        byIdentity.getOrPut(adapter.identity.key()) { mutableListOf() } += adapter
    }

    /** Exact identity only; empty for any other device or build. */
    fun adaptersFor(identity: OemDeviceIdentity?): List<VerifiedOemAdapter> =
        identity?.let { byIdentity[it.key()]?.toList() } ?: emptyList()

    fun adapterFor(
        identity: OemDeviceIdentity?,
        kind: SettingsKind,
    ): VerifiedOemAdapter? = adaptersFor(identity).firstOrNull { it.kind == kind }

    fun all(): List<VerifiedOemAdapter> = byIdentity.values.flatten()

    val size: Int get() = ids.size
}
