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
    GRANTED, DENIED, REVOKED, NOT_REQUESTED, NOT_DECLARED, UNAVAILABLE, UNKNOWN,
}

/** Provisioning channel, kept distinct from the access class (NOI-007). */
enum class OemCapabilityChannel { STANDARD, ADB_ASSISTED, OEM_PRIVILEGED }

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
    /** Functional domain (storage, display, audio, ...). */
    val domain: String = "core",
    /** Standard APK, optional ADB-assisted, or OEM-privileged path. */
    val channel: OemCapabilityChannel = when (access) {
        OemAccessClass.ADB_OPTIONAL_EXTERNAL -> OemCapabilityChannel.ADB_ASSISTED
        OemAccessClass.PRIVILEGED_REFUSED -> OemCapabilityChannel.OEM_PRIVILEGED
        else -> OemCapabilityChannel.STANDARD
    },
    /** Legitimate permission refused by launcher policy (mic/camera/...). */
    val policyRefused: Boolean = false,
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
        get() = !policyRefused && access in setOf(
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
        get() = !capability.policyRefused &&
            capability.access != OemAccessClass.PRIVILEGED_REFUSED &&
            state == OemGrantState.GRANTED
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

/**
 * Service presence is not functional capability (NOI-007 correction):
 * a TvInputManager proves no video input, a DisplayManager proves no
 * HDR, an AudioManager proves no surround format. GRANTED requires
 * positive functional evidence ([evidenceCount] > 0, e.g. passthrough
 * inputs, HDR types, output encodings). No information (null) is
 * UNKNOWN, an observed empty set is UNAVAILABLE, an absent service is
 * UNAVAILABLE. [emptyIsFunctional] is only for discovery-style rows
 * where reading an empty inventory is itself the working function;
 * it never proves the discovered thing exists.
 */
fun functionalProbeState(
    servicePresent: Boolean,
    evidenceCount: Int?,
    emptyIsFunctional: Boolean = false,
): OemGrantState = when {
    !servicePresent -> OemGrantState.UNAVAILABLE
    evidenceCount == null -> OemGrantState.UNKNOWN
    evidenceCount > 0 -> OemGrantState.GRANTED
    emptyIsFunctional -> OemGrantState.GRANTED
    else -> OemGrantState.UNAVAILABLE
}

/** Effective capability ids from the latest snapshot only. */
fun effectiveCapabilityIds(states: List<OemCapabilityState>): Set<String> =
    states.filter { it.effective }.map { it.capability.id }.toSet()

/**
 * Pure permission classification with history (NOI-007). Android alone
 * cannot tell "never requested" from "revoked" after the fact, so the
 * previous observed state is an explicit input, never guessed:
 * not declared in the manifest is NOT_DECLARED; granted is GRANTED;
 * previously granted and now denied is REVOKED; no prior request on
 * record is NOT_REQUESTED; otherwise DENIED.
 */
fun classifyPermissionState(
    declared: Boolean,
    granted: Boolean,
    previous: OemGrantState?,
): OemGrantState = classifyPermissionState(
    declared as Boolean?, granted as Boolean?, previous)

/**
 * Observation-aware variant (NUV-NOI-010): a probe that could not read
 * the manifest or the grant is UNKNOWN, never NOT_DECLARED/DENIED.
 * [declared]/[granted] are null exactly when that read failed.
 */
fun classifyPermissionState(
    declared: Boolean?,
    granted: Boolean?,
    previous: OemGrantState?,
): OemGrantState = when {
    granted == true && declared == false -> OemGrantState.UNKNOWN
    granted == true -> OemGrantState.GRANTED
    granted == null -> OemGrantState.UNKNOWN
    declared == null -> OemGrantState.UNKNOWN
    !declared -> OemGrantState.NOT_DECLARED
    previous == OemGrantState.GRANTED -> OemGrantState.REVOKED
    previous == null || previous == OemGrantState.NOT_REQUESTED ||
        previous == OemGrantState.NOT_DECLARED -> OemGrantState.NOT_REQUESTED
    else -> OemGrantState.DENIED
}

/** Boolean special-access probe: unreadable (null) is UNKNOWN. */
fun booleanProbeState(value: Boolean?): OemGrantState = when (value) {
    true -> OemGrantState.GRANTED
    false -> OemGrantState.DENIED
    null -> OemGrantState.UNKNOWN
}

/**
 * REQUEST_INSTALL_PACKAGES state (NUV-NOI-010). The per-app
 * unknown-sources gate and `canRequestPackageInstalls()` exist only
 * from API 26; minSdk is 24, so below 26 the row is UNAVAILABLE
 * (different install flow, never a crash, never a fake grant).
 * Undeclared is NOT_DECLARED, unreadable manifest/system answer is
 * UNKNOWN, only a declared permission the system currently allows
 * is GRANTED. Declaring the permission stays an architect/owner
 * decision; this only classifies.
 */
fun installRequestState(
    sdkInt: Int,
    declared: Boolean?,
    systemAllows: Boolean?,
): OemGrantState = when {
    sdkInt < 26 -> OemGrantState.UNAVAILABLE
    declared == null -> OemGrantState.UNKNOWN
    !declared -> OemGrantState.NOT_DECLARED
    systemAllows == null -> OemGrantState.UNKNOWN
    systemAllows -> OemGrantState.GRANTED
    else -> OemGrantState.DENIED
}

/**
 * Role state (NUV-NOI-010): available is not held. GRANTED only when
 * this app actually holds the role; available-but-not-held is
 * DENIED (user has not chosen us), unavailable role is
 * UNAVAILABLE, unreadable answers are UNKNOWN, and RoleManager
 * itself only exists from API 29.
 */
fun roleState(
    sdkInt: Int,
    servicePresent: Boolean,
    available: Boolean?,
    held: Boolean?,
): OemGrantState = when {
    sdkInt < 29 -> OemGrantState.UNKNOWN
    !servicePresent -> OemGrantState.UNAVAILABLE
    available == null -> OemGrantState.UNKNOWN
    !available -> OemGrantState.UNAVAILABLE
    held == null -> OemGrantState.UNKNOWN
    held -> OemGrantState.GRANTED
    else -> OemGrantState.DENIED
}

/** One non-HOME role observation; nulls are unreadable answers. */
data class RoleObservation(val available: Boolean?, val held: Boolean?)

/**
 * Aggregate non-HOME roles: GRANTED only if one is actually held,
 * DENIED if some are available but none held, UNKNOWN if nothing
 * could be read conclusively, UNAVAILABLE if none is available.
 */
fun otherRolesState(observations: List<RoleObservation>): OemGrantState = when {
    observations.any { it.available == true && it.held == true } ->
        OemGrantState.GRANTED
    observations.any { it.available == true && it.held == false } ->
        OemGrantState.DENIED
    observations.any {
        it.available == null || (it.available == true && it.held == null)
    } -> OemGrantState.UNKNOWN
    else -> OemGrantState.UNAVAILABLE
}

/**
 * Notification-listener state (NUV-NOI-010): a failed settings read
 * is UNKNOWN, never DENIED. A readable setting that is absent/empty
 * or does not name this exact package is DENIED. Component entries
 * are matched on the exact package before '/', never a prefix.
 */
fun notificationListenerState(
    enabledSetting: String?,
    readFailed: Boolean,
    packageName: String,
): OemGrantState {
    if (readFailed) return OemGrantState.UNKNOWN
    val held = enabledSetting?.split(':')?.any { entry ->
        entry.substringBefore('/') == packageName && '/' in entry
    } == true
    return if (held) OemGrantState.GRANTED else OemGrantState.DENIED
}

/** Snapshot handed to Lumo (provisioning) and Amande (presentation). */
data class OemCapabilitySnapshot(
    val states: List<OemCapabilityState>,
    val changes: List<OemCapabilityChange>,
) {
    val effectiveIds: Set<String> get() = effectiveCapabilityIds(states)
    fun stateOf(id: String): OemCapabilityState? =
        states.firstOrNull { it.capability.id == id }
}

fun capabilitySnapshot(
    previous: List<OemCapabilityState>,
    current: List<OemCapabilityState>,
): OemCapabilitySnapshot =
    OemCapabilitySnapshot(current, diffCapabilityStates(previous, current))

/** Pure presentation row for Amande: no Android types, no Compose. */
data class OemCapabilityUiRow(
    val id: String,
    val title: String,
    val domain: String,
    val channel: OemCapabilityChannel,
    val state: OemGrantState,
    val effective: Boolean,
    val fallback: String,
)

fun capabilityUiRows(states: List<OemCapabilityState>): List<OemCapabilityUiRow> =
    states.map {
        OemCapabilityUiRow(it.capability.id, it.capability.title,
            it.capability.domain, it.capability.channel, it.state,
            it.effective, it.capability.fallback)
    }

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
        owner = "Refused", domain = "accessibility"),
    // ---- NUV-NOI-007 advanced capabilities, same single matrix ----
    OemCapability("apps.installed-info", "Installed version/signature read",
        OemAccessClass.NONE,
        fallback = "Version unknown; update check deferred.",
        owner = "Noisette/Lumo", domain = "applications"),
    OemCapability("device.identity", "Device/build identity (public Build fields)",
        OemAccessClass.NONE,
        fallback = "Profile UNKNOWN; no OEM adapter offered.",
        owner = "Noisette", domain = "hardware"),
    OemCapability("hardware.features", "System feature inventory (hasSystemFeature)",
        OemAccessClass.NONE,
        fallback = "Feature treated as absent, never assumed present.",
        owner = "Noisette", domain = "hardware"),
    OemCapability("storage.saf", "User-picked files via Storage Access Framework",
        OemAccessClass.SESSION_CONSENT,
        fallback = "No file access; app-private storage only.",
        owner = "Noisette/Lumo", domain = "storage"),
    OemCapability("storage.manage-all", "All-files access (MANAGE_EXTERNAL_STORAGE)",
        OemAccessClass.PRIVILEGED_REFUSED,
        "android.permission.MANAGE_EXTERNAL_STORAGE",
        fallback = "SAF per-file consent only. Refused by policy.",
        owner = "Refused", domain = "storage", policyRefused = true),
    OemCapability("display.modes", "Display modes: resolution and refresh rates",
        OemAccessClass.NONE,
        fallback = "Current mode only; no mode switch offered.",
        owner = "Noisette/Pistache", domain = "display"),
    OemCapability("display.hdr", "HDR types reported by the display",
        OemAccessClass.NONE,
        fallback = "SDR assumed; HDR never announced without proof.",
        owner = "Noisette/Pistache", domain = "display"),
    OemCapability("audio.output", "Audio output devices and routing state",
        OemAccessClass.NONE,
        fallback = "System default output; no routing claim.",
        owner = "Noisette", domain = "audio"),
    OemCapability("audio.formats", "Surround/audio formats reported by AudioManager",
        OemAccessClass.NONE,
        fallback = "Stereo assumed; formats never invented.",
        owner = "Noisette", domain = "audio"),
    OemCapability("energy.state", "Power state: interactive, saver, thermal hint",
        OemAccessClass.NONE,
        fallback = "Assume mains powered; no energy claim.",
        owner = "Noisette", domain = "energy"),
    OemCapability("energy.wakelock", "Wake lock (only if a feature needs it)",
        OemAccessClass.NORMAL, "android.permission.WAKE_LOCK",
        fallback = "No wake lock held; system sleep preserved.",
        owner = "Architect decision required", domain = "energy"),
    OemCapability("peripherals.input", "Input devices: remote, keyboard, gamepad",
        OemAccessClass.NONE,
        fallback = "D-pad assumed; extra devices simply unused.",
        owner = "Noisette/Amande", domain = "peripherals"),
    OemCapability("peripherals.bluetooth", "Bluetooth connect (paired remotes/accessories)",
        OemAccessClass.RUNTIME, "android.permission.BLUETOOTH_CONNECT",
        fallback = "System Bluetooth settings intent only.",
        owner = "Architect decision required", domain = "peripherals"),
    OemCapability("peripherals.usb", "USB device access (per-device consent)",
        OemAccessClass.SESSION_CONSENT,
        fallback = "No USB access; storage via SAF only.",
        owner = "Noisette", domain = "peripherals"),
    OemCapability("accessibility.state", "Accessibility state and font scale (read)",
        OemAccessClass.NONE,
        fallback = "Default scale; UI stays readable at distance.",
        owner = "Noisette/Amande", domain = "accessibility"),
    OemCapability("accessibility.captions", "Captioning preferences (read)",
        OemAccessClass.NONE,
        fallback = "Captions left to each app/system default.",
        owner = "Noisette/Amande", domain = "accessibility"),
    OemCapability("roles.other", "Non-HOME system roles (availability read)",
        OemAccessClass.SPECIAL_ACCESS,
        fallback = "Role not offered; HOME remains user-chosen.",
        owner = "Noisette", domain = "roles"),
    OemCapability("settings.write", "Modify system settings (WRITE_SETTINGS)",
        OemAccessClass.SPECIAL_ACCESS,
        "android.permission.WRITE_SETTINGS",
        fallback = "User changes settings in system UI. Not requested.",
        owner = "Architect decision required", domain = "settings"),
    OemCapability("notifications.listener", "Notification listener access",
        OemAccessClass.SPECIAL_ACCESS,
        fallback = "No notification mirroring; in-app notices only.",
        owner = "Architect decision required", domain = "notifications"),
    OemCapability("alarm.exact", "Exact alarms (SCHEDULE_EXACT_ALARM)",
        OemAccessClass.SPECIAL_ACCESS,
        "android.permission.SCHEDULE_EXACT_ALARM",
        fallback = "Inexact scheduling; no timed wake-up promised.",
        owner = "Lumo", domain = "energy"),
    OemCapability("runtime.microphone", "Microphone (voice search is the system's)",
        OemAccessClass.RUNTIME, "android.permission.RECORD_AUDIO",
        fallback = "System voice UI only. Refused by policy.",
        owner = "Refused", domain = "privacy", policyRefused = true),
    OemCapability("runtime.camera", "Camera",
        OemAccessClass.RUNTIME, "android.permission.CAMERA",
        fallback = "No camera use in a launcher. Refused by policy.",
        owner = "Refused", domain = "privacy", policyRefused = true),
    OemCapability("runtime.location", "Location",
        OemAccessClass.RUNTIME, "android.permission.ACCESS_FINE_LOCATION",
        fallback = "No location use in a launcher. Refused by policy.",
        owner = "Refused", domain = "privacy", policyRefused = true),
)
