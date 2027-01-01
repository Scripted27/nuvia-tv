package io.nuvia.tv.platform.oem

import io.nuvia.tv.model.SettingsKind

/**
 * NUV-NOI-006 — extensible system-settings discovery.
 *
 * A settings entry is only ever *offered* after live resolution on the
 * device. Candidates are data (public intent actions, or adapter entries
 * verified on exact hardware); adding an OEM adapter means registering a
 * new candidate, never hardcoding a launch in UI code. Nothing here
 * launches anything: launching is a separate typed step so refusal,
 * disappearance and fallback stay observable.
 */
enum class OemVerification {
    /** Public AOSP action; still resolved live before offering. */
    PUBLIC_STANDARD,
    /** Adapter verified on an exact device/build (evidence required). */
    VERIFIED_ON_HARDWARE,
    /** Known candidate, not yet verified: inventory only, never offered. */
    UNVERIFIED_CANDIDATE,
}

/** Specific action for the kind vs generic fallback that may contain it. */
enum class OemCandidateRole { SPECIFIC, GENERIC_FALLBACK }

data class OemSettingsCandidate(
    /** Stable id, e.g. "public:sources" or "adapter:<vendor>:image". */
    val id: String,
    val kind: SettingsKind,
    /** Public intent action, or null for explicit-component adapters. */
    val action: String?,
    /** Explicit component "package/class" for verified adapters only. */
    val component: String? = null,
    val verification: OemVerification,
    val note: String,
    /** Families this candidate applies to; empty = all. */
    val families: Set<OemPlatformFamily> = emptySet(),
    val role: OemCandidateRole = OemCandidateRole.SPECIFIC,
    /** Hardware proof record; mandatory for VERIFIED_ON_HARDWARE. */
    val verifiedAdapter: VerifiedOemAdapter? = null,
) {
    init {
        require(id.isNotBlank())
        require(action != null || component != null) {
            "candidate $id needs an action or a component"
        }
        require(verification != OemVerification.VERIFIED_ON_HARDWARE ||
            component != null) {
            "verified adapter $id must name its exact component"
        }
        require(verification != OemVerification.VERIFIED_ON_HARDWARE ||
            verifiedAdapter != null) {
            "verified adapter $id must carry its device/build proof record"
        }
        require(verifiedAdapter == null ||
            (verifiedAdapter.id == id && verifiedAdapter.kind == kind &&
                verifiedAdapter.component == component)) {
            "verified adapter $id proof record must match id/kind/component"
        }
    }

    fun appliesTo(profile: OemProfile): Boolean =
        families.isEmpty() || profile.family in families ||
            profile.family == OemPlatformFamily.UNKNOWN
}

/** Resolution seam: Android implementation queries PackageManager. */
fun interface OemIntentResolver {
    /** Resolved activity components for [candidate]; empty = not offered. */
    fun resolve(candidate: OemSettingsCandidate): List<String>
}

enum class OemAvailability {
    /** Resolved live and allowed to be offered/launched. */
    AVAILABLE,
    /** Candidate exists but resolves to nothing on this device. */
    UNAVAILABLE,
    /** Resolves, but unverified on hardware: inventory only. */
    UNVERIFIED,
    /** Not applicable to this platform family. */
    NOT_APPLICABLE,
    /** Resolution itself failed (exception): unknown, never "absent". */
    UNKNOWN,
}

data class OemSettingsEntry(
    val candidate: OemSettingsCandidate,
    val availability: OemAvailability,
    val resolvedActivities: List<String>,
) {
    val offerable: Boolean get() = availability == OemAvailability.AVAILABLE
    val kind: SettingsKind get() = candidate.kind
}

class OemSettingsRegistry(
    candidates: List<OemSettingsCandidate> = publicSettingsCandidates,
) {
    private val byId = LinkedHashMap<String, OemSettingsCandidate>()

    init { candidates.forEach { register(it) } }

    /** Extensible: adapters register at runtime; duplicate ids rejected. */
    fun register(candidate: OemSettingsCandidate) {
        require(candidate.id !in byId) { "duplicate candidate ${candidate.id}" }
        byId[candidate.id] = candidate
    }

    fun candidates(): List<OemSettingsCandidate> = byId.values.toList()

    /**
     * Resolve every candidate against the live device. A resolver failure
     * is UNKNOWN (never silently UNAVAILABLE), an unverified candidate is
     * never AVAILABLE even when it resolves.
     */
    fun discover(
        profile: OemProfile,
        resolver: OemIntentResolver,
        identity: OemDeviceIdentity? = null,
    ): List<OemSettingsEntry> = byId.values.map { candidate ->
        when {
            !candidate.appliesTo(profile) -> OemSettingsEntry(
                candidate, OemAvailability.NOT_APPLICABLE, emptyList())
            // Verified adapter: exact device+build only, no fallback to a
            // sibling model/build. Mismatch or unknown identity = absent.
            candidate.verification == OemVerification.VERIFIED_ON_HARDWARE &&
                candidate.verifiedAdapter?.matches(identity) != true ->
                OemSettingsEntry(
                    candidate, OemAvailability.NOT_APPLICABLE, emptyList())
            else -> {
                val resolved = try {
                    resolver.resolve(candidate).distinct()
                } catch (e: RuntimeException) {
                    return@map OemSettingsEntry(
                        candidate, OemAvailability.UNKNOWN, emptyList())
                }
                val availability = when {
                    resolved.isEmpty() -> OemAvailability.UNAVAILABLE
                    candidate.verification ==
                        OemVerification.UNVERIFIED_CANDIDATE ->
                        OemAvailability.UNVERIFIED
                    else -> OemAvailability.AVAILABLE
                }
                OemSettingsEntry(candidate, availability, resolved)
            }
        }
    }

    /**
     * Best offerable entry per kind: verified specific first, then public
     * specific action, then generic fallback. See [selectSettings].
     */
    fun bestOfferable(entries: List<OemSettingsEntry>): Map<SettingsKind, OemSettingsEntry> =
        entries.map { it.kind }.distinct().mapNotNull { kind ->
            when (val selection = selectSettings(entries, kind)) {
                is OemSettingsSelection.Specific -> kind to selection.entry
                is OemSettingsSelection.GenericFallback -> kind to selection.entry
                else -> null
            }
        }.toMap()
}

/**
 * Public AOSP candidates. Action strings are the documented public
 * constants (Settings.ACTION_* / TvInputManager.ACTION_SETUP_INPUTS);
 * they are kept as literals here so this file stays pure JVM testable.
 * The Android resolver builds real intents from them.
 */
val publicSettingsCandidates: List<OemSettingsCandidate> = listOf(
    OemSettingsCandidate(
        "public:sources", SettingsKind.SOURCES,
        "android.media.tv.action.SETUP_INPUTS",
        verification = OemVerification.PUBLIC_STANDARD,
        note = "System TV input setup; primary public sources entry."),
    OemSettingsCandidate(
        "public:system", SettingsKind.SYSTEM,
        "android.settings.SETTINGS",
        verification = OemVerification.PUBLIC_STANDARD,
        note = "Top-level system settings."),
    OemSettingsCandidate(
        "public:display", SettingsKind.DISPLAY,
        "android.settings.DISPLAY_SETTINGS",
        verification = OemVerification.PUBLIC_STANDARD,
        note = "Display settings; picture menus often live under it."),
    OemSettingsCandidate(
        "public:image-via-display", SettingsKind.OEM_IMAGE,
        "android.settings.DISPLAY_SETTINGS",
        verification = OemVerification.UNVERIFIED_CANDIDATE,
        role = OemCandidateRole.GENERIC_FALLBACK,
        note = "No public standard image-menu action; display settings is " +
            "only a generic fallback candidate until verified per OEM."),
    OemSettingsCandidate(
        "public:sound", SettingsKind.SOUND,
        "android.settings.SOUND_SETTINGS",
        verification = OemVerification.PUBLIC_STANDARD,
        note = "Sound settings."),
    OemSettingsCandidate(
        "public:projection-cast", SettingsKind.PROJECTION,
        "android.settings.CAST_SETTINGS",
        verification = OemVerification.PUBLIC_STANDARD,
        note = "Cast/projection settings where the OEM exposes them. " +
            "Receiving a cast is distinct from MediaProjection capture."),
    OemSettingsCandidate(
        "public:developer", SettingsKind.DEVELOPER,
        "android.settings.APPLICATION_DEVELOPMENT_SETTINGS",
        verification = OemVerification.PUBLIC_STANDARD,
        note = "Developer settings; inventory only, never required."),
)
