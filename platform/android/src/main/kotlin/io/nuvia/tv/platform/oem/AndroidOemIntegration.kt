package io.nuvia.tv.platform.oem

import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.tv.TvInputManager
import android.os.Build
import android.provider.Settings
import android.app.AlarmManager
import android.app.AppOpsManager
import android.content.pm.PackageInfo
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.hardware.usb.UsbManager
import android.media.AudioManager
import android.os.PowerManager
import android.os.Process
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.CaptioningManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * NUV-NOI-006 — Android implementation of the OEM integration seams.
 *
 * Public APIs only: PackageManager targeted resolution, hasSystemFeature,
 * checkSelfPermission, Settings.canDrawOverlays / isExternalStorageManager
 * style special-access *reads*. Nothing is requested, granted, written or
 * launched from discovery; launching a settings entry is explicit and
 * typed. No hidden API, no reflection, no shell, no privileged permission.
 */
class AndroidOemIntegration(
    private val context: Context,
    private val registry: OemSettingsRegistry = OemSettingsRegistry(),
    private val classifier: OemProfileClassifier = OemProfileClassifier(),
) {
    fun signals(): OemDeviceSignals {
        val pm = context.packageManager
        // A failed probe is unknown, never "absent" (NUV-NOI-010):
        // errored features/packages are recorded separately so
        // classification cannot claim their absence.
        val unknownFeatures = mutableSetOf<String>()
        val features = KNOWN_FEATURES.filter { feature ->
            try {
                pm.hasSystemFeature(feature)
            } catch (e: RuntimeException) {
                unknownFeatures += feature
                false
            }
        }.toSet()
        val unknownPackages = mutableSetOf<String>()
        val resolvedPackages = PROBED_PACKAGES.filter { pkg ->
            try {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, 0)
                true
            } catch (e: PackageManager.NameNotFoundException) {
                false
            } catch (e: RuntimeException) {
                unknownPackages += pkg
                false
            }
        }.toSet()
        return OemDeviceSignals(
            manufacturer = Build.MANUFACTURER,
            brand = Build.BRAND,
            model = Build.MODEL,
            device = Build.DEVICE,
            systemFeatures = features,
            unknownFeatures = unknownFeatures,
            resolvedPackages = resolvedPackages,
            unknownPackages = unknownPackages,
            // A failed service lookup is unknown (null), never
            // "absent" (NUV-NOI-011): classification must not claim
            // a box without Live from a probe error.
            hasTvInputService = try {
                context.getSystemService(Context.TV_INPUT_SERVICE) != null
            } catch (e: RuntimeException) {
                null
            },
            sdkInt = Build.VERSION.SDK_INT,
            product = Build.PRODUCT,
            fingerprint = Build.FINGERPRINT,
            buildType = Build.TYPE,
        )
    }

    fun profile(): OemProfile = classifier.classify(signals())

    fun resolver(): OemIntentResolver = OemIntentResolver { candidate ->
        val pm = context.packageManager
        val intent = intentFor(candidate)
        // A resolver failure propagates to the registry, which
        // records UNKNOWN — never a silent "absent" (NOI-006/011).
        val resolved = if (Build.VERSION.SDK_INT >= 33) {
            pm.queryIntentActivities(
                intent,
                PackageManager.ResolveInfoFlags.of(
                    PackageManager.MATCH_DEFAULT_ONLY.toLong()),
            )
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        }
        resolved
            .mapNotNull { it.activityInfo?.let { info -> "${info.packageName}/${info.name}" } }
            .distinct()
    }

    fun identity(): OemDeviceIdentity? = signals().identity()

    /** Live entries gated by exact device+build identity for verified adapters. */
    fun discoverEntries(
        profile: OemProfile = profile(),
        identity: OemDeviceIdentity? = identity(),
    ): List<OemSettingsEntry> = registry.discover(profile, resolver(), identity)

    fun inventory(): OemSettingsInventory {
        val signals = signals()
        val profile = classifier.classify(signals)
        return inventoryOf(
            profile, registry.discover(profile, resolver(), signals.identity()))
    }

    fun launcher(): OemSettingsLauncher = OemSettingsLauncher { entry ->
        val id = entry.candidate.id
        try {
            val intent = intentFor(entry.candidate)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            OemLaunchResult.Started(id, entry.resolvedActivities.firstOrNull())
        } catch (e: ActivityNotFoundException) {
            OemLaunchResult.Vanished(id)
        } catch (e: SecurityException) {
            OemLaunchResult.Denied(id)
        } catch (e: RuntimeException) {
            OemLaunchResult.Failed(id, e.javaClass.simpleName)
        }
    }

    fun launch(id: String): OemLaunchResult {
        val signals = signals()
        return launchSettings(
            id, registry, classifier.classify(signals), resolver(), launcher(),
            signals.identity())
    }

    /**
     * Observe the capability matrix live. Reads only: a permission the
     * app does not hold is DENIED/NOT_REQUESTED as observed, special
     * access reflects the current system toggle, privileged rows are
     * always refused, ADB state is UNKNOWN here (Diagnostics owns that probe;
     * absence of ADB never blocks the standard APK).
     */
    fun capabilityStates(
        previous: List<OemCapabilityState> = emptyList(),
    ): List<OemCapabilityState> {
        val before = previous.associateBy { it.capability.id }
        return oemCapabilityMatrix.map { capability ->
            if (capability.policyRefused) {
                // Policy refusal wins over any observed/artificial grant:
                // never requestable, never effective, never shown granted.
                return@map OemCapabilityState(
                    capability, OemGrantState.DENIED,
                    "refused by launcher policy, never requested or effective")
            }
            // API gate first (NUV-NOI-011 lot A): a surface that
            // does not exist on this Android version is UNAVAILABLE
            // (or unrestricted, exact alarms before API 31), never
            // DENIED/NOT_REQUESTED from a meaningless probe.
            val gate = capabilityApiGateState(
                Build.VERSION.SDK_INT, capability)
            if (gate != null) {
                return@map OemCapabilityState(
                    capability, gate,
                    "api gate: sdk=${Build.VERSION.SDK_INT}, " +
                        "permission introduced in " +
                        "${capability.permission?.let(::permissionIntroducedInApi) ?: "n/a"}")
            }
            when (capability.access) {
                OemAccessClass.NONE -> noneState(capability)
                OemAccessClass.PRIVILEGED_REFUSED -> OemCapabilityState(
                    capability, OemGrantState.DENIED,
                    "refused by policy, never requested")
                OemAccessClass.ADB_OPTIONAL_EXTERNAL -> OemCapabilityState(
                    capability, OemGrantState.UNKNOWN,
                    "external provisioner state unavailable to this probe")
                OemAccessClass.SESSION_CONSENT -> OemCapabilityState(
                    capability, OemGrantState.NOT_REQUESTED,
                    "per-session user consent, not held between sessions")
                OemAccessClass.SPECIAL_ACCESS ->
                    specialAccessState(capability, before[capability.id]?.state)
                OemAccessClass.NORMAL, OemAccessClass.RUNTIME ->
                    permissionState(capability, before[capability.id]?.state)
            }
        }
    }

    /** Snapshot + typed diff for Diagnostics/UI, from the latest read only. */
    fun capabilitySnapshot(
        previous: List<OemCapabilityState> = emptyList(),
    ): OemCapabilitySnapshot =
        capabilitySnapshot(previous, capabilityStates(previous))

    /**
     * Dynamic observation: re-reads the matrix, emits only when a state
     * actually changes (grant, refusal, revocation, loss). Polling is
     * the honest public-API mechanism here; no grant is ever cached.
     */
    fun observeCapabilityStates(
        pollMillis: Long = 5_000,
    ): Flow<OemCapabilitySnapshot> = flow {
        var previous: List<OemCapabilityState> = emptyList()
        while (true) {
            val snapshot = capabilitySnapshot(previous)
            if (previous.isEmpty() || snapshot.changes.isNotEmpty()) {
                emit(snapshot)
            }
            previous = snapshot.states
            delay(pollMillis)
        }
    }

    /**
     * Real probe for NONE rows. Service presence alone never grants a
     * functional capability: TvInputManager != video input,
     * DisplayManager != HDR, AudioManager != audio formats. Each such
     * row needs positive functional evidence; no information is
     * UNKNOWN, an observed empty set is UNAVAILABLE.
     */
    @Suppress("DEPRECATION") // Display HDR types, still the public read
    private fun noneState(capability: OemCapability): OemCapabilityState {
        fun ok(evidence: String) =
            OemCapabilityState(capability, OemGrantState.GRANTED, evidence)
        fun absent(evidence: String) =
            OemCapabilityState(capability, OemGrantState.UNAVAILABLE, evidence)
        fun probed(state: OemGrantState, evidence: String) =
            OemCapabilityState(capability, state, evidence)
        return try {
            when (capability.id) {
                "sources.discover" -> {
                    val manager = context.getSystemService(
                        Context.TV_INPUT_SERVICE) as? TvInputManager
                    val inputs = manager?.tvInputList
                    probed(
                        functionalProbeState(manager != null, inputs?.size,
                            emptyIsFunctional = true),
                        "TvInputManager present=${manager != null}, " +
                            "tvInputList readable=${inputs != null}, " +
                            "inputs=${inputs?.size ?: "unknown"} " +
                            "(inventory only, no video proven)")
                }
                "sources.preview" -> {
                    val manager = context.getSystemService(
                        Context.TV_INPUT_SERVICE) as? TvInputManager
                    val passthrough = manager?.tvInputList
                        ?.count { it.isPassthroughInput }
                    probed(
                        functionalProbeState(manager != null, passthrough),
                        "TvInputManager present=${manager != null}, " +
                            "passthrough inputs=${passthrough ?: "unknown"} " +
                            "(candidate only, video needs onVideoAvailable)")
                }
                "display.modes" -> {
                    val manager =
                        context.getSystemService(DisplayManager::class.java)
                    val modes = manager
                        ?.getDisplay(android.view.Display.DEFAULT_DISPLAY)
                        ?.supportedModes?.size
                    probed(
                        functionalProbeState(manager != null, modes),
                        "DisplayManager present=${manager != null}, " +
                            "supportedModes=${modes ?: "unknown"}")
                }
                "display.hdr" -> {
                    val manager =
                        context.getSystemService(DisplayManager::class.java)
                    val hdrTypes = if (Build.VERSION.SDK_INT >=
                        Build.VERSION_CODES.N) {
                        manager?.getDisplay(
                            android.view.Display.DEFAULT_DISPLAY)
                            ?.hdrCapabilities?.supportedHdrTypes?.size
                    } else null
                    probed(
                        functionalProbeState(manager != null, hdrTypes),
                        "DisplayManager present=${manager != null}, " +
                            "supportedHdrTypes=${hdrTypes ?: "unknown"} " +
                            "(manager presence alone proves no HDR)")
                }
                "audio.output" -> {
                    val manager =
                        context.getSystemService(AudioManager::class.java)
                    val outputs = manager
                        ?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.size
                    probed(
                        functionalProbeState(manager != null, outputs),
                        "AudioManager present=${manager != null}, " +
                            "output devices=${outputs ?: "unknown"}")
                }
                "audio.formats" -> {
                    val manager =
                        context.getSystemService(AudioManager::class.java)
                    val encodings = manager
                        ?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                        ?.flatMap { it.encodings.asIterable() }
                        ?.distinct()?.size
                    probed(
                        functionalProbeState(manager != null, encodings),
                        "AudioManager present=${manager != null}, " +
                            "output encodings=${encodings ?: "unknown"} " +
                            "(manager presence alone proves no format)")
                }
                "energy.state" ->
                    if (context.getSystemService(PowerManager::class.java) != null)
                        ok("PowerManager present")
                    else absent("PowerManager absent")
                "peripherals.input" ->
                    if (context.getSystemService(InputManager::class.java) != null)
                        ok("InputManager present")
                    else absent("InputManager absent")
                "peripherals.usb" ->
                    if (context.getSystemService(UsbManager::class.java) != null)
                        ok("UsbManager present; per-device consent still required")
                    else absent("UsbManager absent")
                "accessibility.state" ->
                    if (context.getSystemService(AccessibilityManager::class.java) != null)
                        ok("AccessibilityManager present (read only)")
                    else absent("AccessibilityManager absent")
                "accessibility.captions" ->
                    if (context.getSystemService(CaptioningManager::class.java) != null)
                        ok("CaptioningManager present (read only)")
                    else absent("CaptioningManager absent")
                else -> ok("public API, no permission (${capability.id})")
            }
        } catch (e: RuntimeException) {
            OemCapabilityState(capability, OemGrantState.UNKNOWN,
                "probe failed: ${e.javaClass.simpleName}")
        }
    }

    /** Null when the manifest read itself failed: declaration is
     *  then unknown, never NOT_DECLARED (NUV-NOI-010). */
    private fun declaredPermissions(): Set<String>? = try {
        val pm = context.packageManager
        val info: PackageInfo = if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(
                    PackageManager.GET_PERMISSIONS.toLong()),
            )
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(
                context.packageName, PackageManager.GET_PERMISSIONS)
        }
        info.requestedPermissions?.toSet() ?: emptySet()
    } catch (e: RuntimeException) {
        null
    }

    private fun permissionState(
        capability: OemCapability,
        previous: OemGrantState?,
    ): OemCapabilityState {
        val permission = capability.permission
            ?: return OemCapabilityState(
                capability, OemGrantState.UNKNOWN, "no permission name")
        val granted: Boolean? = try {
            context.checkSelfPermission(permission) ==
                PackageManager.PERMISSION_GRANTED
        } catch (e: RuntimeException) {
            null
        }
        val declared: Boolean? =
            declaredPermissions()?.let { permission in it }
        return OemCapabilityState(
            capability,
            classifyPermissionState(declared, granted, previous),
            "checkSelfPermission($permission)=$granted, " +
                "declared=${declared ?: "unknown"}, " +
                "previous=${previous ?: "none"}")
    }

    private fun specialAccessState(
        capability: OemCapability,
        previous: OemGrantState? = null,
    ): OemCapabilityState = try {
        when (capability.id) {
            "overlay.draw" -> OemCapabilityState(
                capability,
                booleanProbeState(
                    runCatching { Settings.canDrawOverlays(context) }
                        .getOrNull()),
                "Settings.canDrawOverlays (read only)")
            "updates.install-request" -> installRequestCapabilityState(capability)
            "home.role" -> homeRoleState(capability)
            "usage.stats" -> usageStatsState(capability, previous)
            "settings.write" -> OemCapabilityState(
                capability,
                booleanProbeState(
                    runCatching { Settings.System.canWrite(context) }
                        .getOrNull()),
                "Settings.System.canWrite (read only)")
            "notifications.listener" -> notificationListenerState(capability)
            "alarm.exact" -> exactAlarmState(capability, previous)
            "roles.other" -> otherRolesState(capability)
            else -> OemCapabilityState(
                capability, OemGrantState.UNKNOWN,
                "special access not probed by this module")
        }
    } catch (e: RuntimeException) {
        // A probe error is UNKNOWN, never a refusal (NUV-NOI-010).
        OemCapabilityState(
            capability, OemGrantState.UNKNOWN,
            "special-access probe failed: ${e.javaClass.simpleName}")
    }

    /**
     * canRequestPackageInstalls exists only from API 26 and only
     * means anything when REQUEST_INSTALL_PACKAGES is declared
     * (minSdk 24): below 26 UNAVAILABLE, undeclared NOT_DECLARED,
     * unreadable UNKNOWN — never a crash, never a fake DENIED.
     */
    private fun installRequestCapabilityState(
        capability: OemCapability,
    ): OemCapabilityState {
        val declared: Boolean? = capability.permission?.let { permission ->
            declaredPermissions()?.let { permission in it }
        }
        val systemAllows: Boolean? =
            if (Build.VERSION.SDK_INT >= 26 && declared == true) {
                runCatching {
                    context.packageManager.canRequestPackageInstalls()
                }.getOrNull()
            } else {
                null
            }
        return OemCapabilityState(
            capability,
            installRequestState(Build.VERSION.SDK_INT, declared, systemAllows),
            "sdk=${Build.VERSION.SDK_INT}, declared=${declared ?: "unknown"}, " +
                "canRequestPackageInstalls=${systemAllows ?: "not queried"} " +
                "(read only; declaring the permission is an " +
                "architect/owner decision)")
    }

    private fun usageStatsState(
        capability: OemCapability,
        previous: OemGrantState?,
    ): OemCapabilityState {
        val appOps = context.getSystemService(AppOpsManager::class.java)
            ?: return OemCapabilityState(
                capability, OemGrantState.UNAVAILABLE, "AppOpsManager absent")
        val mode = try {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(), context.packageName)
        } catch (e: RuntimeException) {
            return OemCapabilityState(
                capability, OemGrantState.UNKNOWN, "AppOps check failed")
        }
        val granted = mode == AppOpsManager.MODE_ALLOWED
        val declared: Boolean? = capability.permission?.let { permission ->
            declaredPermissions()?.let { permission in it }
        }
        return OemCapabilityState(
            capability,
            classifyPermissionState(declared, granted, previous),
            "AppOps OPSTR_GET_USAGE_STATS mode=$mode, " +
                "declared=${declared ?: "unknown"}")
    }

    private fun notificationListenerState(
        capability: OemCapability,
    ): OemCapabilityState {
        var readFailed = false
        val enabled = try {
            Settings.Secure.getString(
                context.contentResolver, "enabled_notification_listeners")
        } catch (e: RuntimeException) {
            readFailed = true
            null
        }
        val state = notificationListenerState(
            enabled, readFailed, context.packageName)
        return OemCapabilityState(
            capability, state,
            "enabled_notification_listeners readFailed=$readFailed, " +
                "own package listed=${state == OemGrantState.GRANTED}")
    }

    private fun exactAlarmState(
        capability: OemCapability,
        previous: OemGrantState?,
    ): OemCapabilityState {
        // Before API 31 the API gate already answered GRANTED;
        // from API 31 declaration and toggle both decide, and a
        // previously granted toggle now refused is REVOKED.
        val declared: Boolean? = capability.permission?.let { permission ->
            declaredPermissions()?.let { permission in it }
        }
        val alarm = try {
            context.getSystemService(AlarmManager::class.java)
        } catch (e: RuntimeException) {
            null
        }
        if (alarm == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return OemCapabilityState(
                capability, OemGrantState.UNAVAILABLE, "AlarmManager absent")
        }
        val systemAllows: Boolean? =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                declared == true && alarm != null) {
                runCatching { alarm.canScheduleExactAlarms() }.getOrNull()
            } else {
                null
            }
        return OemCapabilityState(
            capability,
            exactAlarmState(
                Build.VERSION.SDK_INT, declared, systemAllows, previous),
            "sdk=${Build.VERSION.SDK_INT}, declared=${declared ?: "unknown"}, " +
                "canScheduleExactAlarms=${systemAllows ?: "not queried"} " +
                "(read only)")
    }

    private fun otherRolesState(capability: OemCapability): OemCapabilityState {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return OemCapabilityState(
                capability, OemGrantState.UNAVAILABLE,
                "RoleManager does not exist before API 29")
        }
        val roleManager = context.getSystemService(RoleManager::class.java)
            ?: return OemCapabilityState(
                capability, OemGrantState.UNAVAILABLE, "RoleManager absent")
        // Available is not held (NUV-NOI-010): GRANTED only for a
        // role this app actually holds; unreadable stays UNKNOWN.
        val observations = listOf(
            RoleManager.ROLE_BROWSER, RoleManager.ROLE_DIALER,
            RoleManager.ROLE_SMS,
        ).map { role ->
            val available = runCatching { roleManager.isRoleAvailable(role) }
                .getOrNull()
            val held = if (available == true) {
                runCatching { roleManager.isRoleHeld(role) }.getOrNull()
            } else {
                null
            }
            role to RoleObservation(available, held)
        }
        return OemCapabilityState(
            capability,
            otherRolesState(observations.map { it.second }),
            "non-HOME roles available/held: " +
                observations.joinToString { (role, obs) ->
                    "$role=${obs.available}/${obs.held}"
                } + " (read only)")
    }

    private fun homeRoleState(capability: OemCapability): OemCapabilityState {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return OemCapabilityState(
                capability, OemGrantState.UNAVAILABLE,
                "RoleManager does not exist before API 29")
        }
        val roleManager =
            context.getSystemService(RoleManager::class.java)
                ?: return OemCapabilityState(
                    capability, OemGrantState.UNAVAILABLE,
                    "RoleManager service absent")
        val available = runCatching {
            roleManager.isRoleAvailable(RoleManager.ROLE_HOME)
        }.getOrNull()
        val held = if (available == true) {
            runCatching { roleManager.isRoleHeld(RoleManager.ROLE_HOME) }
                .getOrNull()
        } else {
            null
        }
        return OemCapabilityState(
            capability,
            roleState(Build.VERSION.SDK_INT, true, available, held),
            "RoleManager HOME available=${available ?: "unknown"}, " +
                "held=${held ?: "unknown"} (available is not held)")
    }

    private fun intentFor(candidate: OemSettingsCandidate): Intent {
        val component = candidate.component
        if (component != null) {
            val parts = component.split("/", limit = 2)
            require(parts.size == 2) { "bad component $component" }
            return Intent().setComponent(ComponentName(parts[0], parts[1]))
        }
        return Intent(candidate.action)
    }

    companion object {
        val KNOWN_FEATURES = listOf(
            "android.software.leanback",
            "android.hardware.type.television",
            "android.hardware.type.watch",
            "amazon.hardware.fire_tv",
            PackageManager.FEATURE_LEANBACK,
        )
        /** Targeted probes only; packages are never enumerated. */
        val PROBED_PACKAGES = listOf(
            "com.google.android.apps.tv.launcherx",
            "com.amazon.tv.launcher",
        )
        /** Kept for documentation parity with the public actions used. */
        val PUBLIC_ACTIONS = listOf(
            TvInputManager.ACTION_SETUP_INPUTS,
            Settings.ACTION_SETTINGS,
            Settings.ACTION_DISPLAY_SETTINGS,
            Settings.ACTION_SOUND_SETTINGS,
            Settings.ACTION_CAST_SETTINGS,
            Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS,
        )
    }
}
