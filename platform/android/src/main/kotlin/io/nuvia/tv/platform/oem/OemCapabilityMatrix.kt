package io.nuvia.tv.platform.oem

/**
 * NUV-NOI-006 — exhaustive legitimate permissions/capabilities matrix.
 *
 * Every capability the launcher could want is classified by *how* it may
 * legitimately be obtained. Signature/privileged capabilities are listed
 * so they are explicitly refused, never requested. ADB is an optional,
 * external, consented provisioner (Lumo, NUV-LUM-004): this module only
 * records its state, it never opens a shell.
 *
 * State is dynamic: grant, refusal and revocation are re-observed and the
 * effective capability set is recomputed from the latest snapshot. A
 * revoked capability disappears from the effective set immediately;
 * nothing caches a grant.
 */
enum class OemAccessClass {
    /** No permission needed (public API / resolved intent). */
    NONE,
    /** Normal permission, granted at install, still declared explicitly. */
    NORMAL,
    /** Dangerous permission: runtime request with user consent. */
    RUNTIME,
    /** Special access: user toggles in system settings (overlay, etc.). */
    SPECIAL_ACCESS,
    /** Per-session user consent (e.g. MediaProjection capture). */
    SESSION_CONSENT,
    /** Optional external ADB provisioner, consented and reversible. */
    ADB_OPTIONAL_EXTERNAL,
    /** Signature/privileged/OEM-only: never requested, fallback only. */
    PRIVILEGED_REFUSED,
}

enum class OemGrantState {
    GRANTED, DENIED, REVOKED, NOT_REQUESTED, UNAVAILABLE, UNKNOWN,
}

data class OemCapability(
    val id: String,
    val title: String,
    val access: OemAccessClass,
    /** Android permission name when one exists, else null. */
    val permission: String? = null,
    /** What still works without it (mandatory fallback statement). */
    val fallback: String,
    /** Owner of the provisioning path, for coordination. */
    val owner: String,
) {
    init {
        require(id.isNotBlank() && fallback.isNotBlank())
        require(access != OemAccessClass.PRIVILEGED_REFUSED || permission == null ||
            permission.startsWith("android.permission.")) {
            "privileged capability $id is documented, never requested"
        }
    }

    /** May the standard APK ever ask the user for this? */
    val requestableByStandardApk: Boolean
        get() = access in setOf(
            OemAccessClass.RUNTIME,
            OemAccessClass.SPECIAL_ACCESS,
            OemAccessClass.SESSION_CONSENT,
        )
}

data class OemCapabilityState(
    val capability: OemCapability,
    val state: OemGrantState,
    /** Observed evidence (API used), never an assumption. */
    val evidence: String,
) {
    val effective: Boolean
        get() = when (capability.access) {
            OemAccessClass.NONE -> state != OemGrantState.UNAVAILABLE
            OemAccessClass.PRIVILEGED_REFUSED -> false
            else -> state == OemGrantState.GRANTED
        }
}

/** Diff between two observations: grants, refusals, revocations, loss. */
data class OemCapabilityChange(
    val id: String,
    val from: OemGrantState?,
    val to: OemGrantState,
    val kind: Kind,
) {
    enum class Kind { GRANTED, REFUSED, REVOKED, LOST, APPEARED, CHANGED }
}

fun diffCapabilityStates(
    previous: List<OemCapabilityState>,
    current: List<OemCapabilityState>,
): List<OemCapabilityChange> {
    val before = previous.associateBy { it.capability.id }
    return current.mapNotNull { now ->
        val old = before[now.capability.id]?.state
        if (old == now.state) return@mapNotNull null
        val kind = when {
            old == null -> OemCapabilityChange.Kind.APPEARED
            now.state == OemGrantState.GRANTED ->
                OemCapabilityChange.Kind.GRANTED
            old == OemGrantState.GRANTED &&
                now.state == OemGrantState.REVOKED ->
                OemCapabilityChange.Kind.REVOKED
            old == OemGrantState.GRANTED &&
                now.state == OemGrantState.DENIED ->
                OemCapabilityChange.Kind.REVOKED
            now.state == OemGrantState.DENIED ->
                OemCapabilityChange.Kind.REFUSED
            now.state == OemGrantState.UNAVAILABLE ->
                OemCapabilityChange.Kind.LOST
            else -> OemCapabilityChange.Kind.CHANGED
        }
        OemCapabilityChange(now.capability.id, old, now.state, kind)
    }
}

/** Effective capability ids from the latest snapshot only. */
fun effectiveCapabilityIds(states: List<OemCapabilityState>): Set<String> =
    states.filter { it.effective }.map { it.capability.id }.toSet()

/**
 * The matrix. Exhaustive for launcher scope: catalogue, sources, settings,
 * projection, updates hand-off, diagnostics. Anything not listed here is
 * not requested; adding a row requires architect review.
 */
val oemCapabilityMatrix: List<OemCapability> = listOf(
    OemCapability("catalogue.discover", "Discover launcher apps (targeted queries)",
        OemAccessClass.NONE,
        fallback = "Catalogue shows Unavailable, never an empty fake list.",
        owner = "Noisette"),
    OemCapability("catalogue.launch", "Launch explicit exported activity",
        OemAccessClass.NONE,
        fallback = "Typed Denied/NotFound, catalogue refresh.",
        owner = "Noisette"),
    OemCapability("sources.discover", "TIF TvInputManager discovery/callbacks",
        OemAccessClass.NONE,
        fallback = "Live hidden; OEM sources intent if resolved.",
        owner = "Noisette"),
    OemCapability("sources.preview", "TvView passthrough preview",
        OemAccessClass.NONE,
        fallback = "No preview; source list only, OEM TV app preserved.",
        owner = "Noisette/Pistache/Amande"),
    OemCapability("settings.open-public", "Open resolved public settings intents",
        OemAccessClass.NONE,
        fallback = "Entry hidden when unresolved; system settings fallback.",
        owner = "Noisette/Amande"),
    OemCapability("projection.cast-settings", "Open cast/projection settings",
        OemAccessClass.NONE,
        fallback = "Projection entry hidden when unresolved.",
        owner = "Noisette/Amande"),
    OemCapability("projection.capture", "MediaProjection screen capture",
        OemAccessClass.SESSION_CONSENT,
        fallback = "No capture; never required by the launcher.",
        owner = "Noisette"),
    OemCapability("network.state", "Read network connectivity state",
        OemAccessClass.NORMAL, "android.permission.ACCESS_NETWORK_STATE",
        fallback = "Assume offline; catalogue/cache keep working.",
        owner = "Noisette/Lumo"),
    OemCapability("updates.download", "Download update APK over network",
        OemAccessClass.NORMAL, "android.permission.INTERNET",
        fallback = "Launcher fully usable offline; update deferred.",
        owner = "Lumo"),
    OemCapability("updates.install-request", "Request package install (user confirms)",
        OemAccessClass.SPECIAL_ACCESS,
        "android.permission.REQUEST_INSTALL_PACKAGES",
        fallback = "No self-update; manual install path documented. " +
            "Not authorised until architect/owner decision.",
        owner = "Lumo"),
    OemCapability("overlay.draw", "Draw over other apps",
        OemAccessClass.SPECIAL_ACCESS,
        "android.permission.SYSTEM_ALERT_WINDOW",
        fallback = "No overlay; in-app UI only. Not requested by default.",
        owner = "Architect decision required"),
    OemCapability("usage.stats", "Usage stats (recent apps)",
        OemAccessClass.SPECIAL_ACCESS,
        "android.permission.PACKAGE_USAGE_STATS",
        fallback = "Continue row from own launch history only.",
        owner = "Architect decision required"),
    OemCapability("notifications.post", "Post notifications",
        OemAccessClass.RUNTIME, "android.permission.POST_NOTIFICATIONS",
        fallback = "In-app update notice only.",
        owner = "Lumo/Amande"),
    OemCapability("diagnostics.export", "Export diagnostics via SAF/FileProvider",
        OemAccessClass.SESSION_CONSENT,
        fallback = "Local preview only, nothing leaves the device.",
        owner = "Lumo"),
    OemCapability("diagnostics.extended", "Extended diagnostics via optional ADB",
        OemAccessClass.ADB_OPTIONAL_EXTERNAL,
        fallback = "Standard diagnostics only; ADB absence never blocks.",
        owner = "Lumo (NUV-LUM-004)"),
    OemCapability("home.role", "Become HOME launcher (user chooses in system UI)",
        OemAccessClass.SPECIAL_ACCESS,
        fallback = "Runs as a normal app; OEM launcher preserved.",
        owner = "Noisette/Imad"),
    OemCapability("packages.query-all", "QUERY_ALL_PACKAGES",
        OemAccessClass.PRIVILEGED_REFUSED,
        "android.permission.QUERY_ALL_PACKAGES",
        fallback = "Targeted <queries> visibility only. Never requested.",
        owner = "Refused"),
    OemCapability("tvinput.privileged", "Privileged TV input / OEM source switching",
        OemAccessClass.PRIVILEGED_REFUSED,
        fallback = "Public TIF + verified OEM fallback intent only.",
        owner = "Refused"),
    OemCapability("settings.write-secure", "WRITE_SECURE_SETTINGS / global source",
        OemAccessClass.PRIVILEGED_REFUSED,
        "android.permission.WRITE_SECURE_SETTINGS",
        fallback = "User changes settings in system UI. Never requested.",
        owner = "Refused"),
    OemCapability("accessibility.service", "Accessibility service control",
        OemAccessClass.PRIVILEGED_REFUSED,
        fallback = "D-pad focus only; no accessibility control.",
        owner = "Refused"),
)
