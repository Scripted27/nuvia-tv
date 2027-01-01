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
    ): List<OemSettingsEntry> = byId.values.map { candidate ->
        when {
            !candidate.appliesTo(profile) -> OemSettingsEntry(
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

    /** Best offerable entry per kind, public standard preferred. */
    fun bestOfferable(entries: List<OemSettingsEntry>): Map<SettingsKind, OemSettingsEntry> =
        entries.filter { it.offerable }
            .groupBy { it.kind }
            .mapValues { (_, list) ->
                list.sortedBy {
                    if (it.candidate.verification ==
                        OemVerification.PUBLIC_STANDARD) 0 else 1
                }.first()
            }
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
        note = "No public standard image-menu action; display settings is " +
            "only a candidate until verified per OEM on hardware."),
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
