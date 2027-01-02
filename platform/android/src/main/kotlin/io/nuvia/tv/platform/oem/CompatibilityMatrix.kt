package io.nuvia.tv.platform.oem

/**
 * NUV-NOI-008 — hardware compatibility matrix.
 *
 * Detection is not validation: a capability seen through a public API
 * or a shell dump is [CompatStatus.DETECTED] until a scenario on that
 * exact device + firmware proves it end to end ([CompatStatus.CONFIRMED]).
 * Profiles never measured on hardware stay [CompatStatus.NOT_TESTED];
 * nothing here generalises from one device class to another, and no OEM
 * adapter is verified without exact model + firmware (see
 * [VerifiedOemAdapterRegistry], empty by default).
 */
enum class CompatStatus { CONFIRMED, DETECTED, UNKNOWN, UNSUPPORTED, NOT_TESTED }

enum class DeviceClass {
    MIBOX_GOOGLE_TV, ANDROID_TV_BOX, GOOGLE_TV_HDMI, SMART_TV_TUNER,
    AOSP_TV, PROJECTOR, FIRE_TV,
}

data class CompatCell(
    val capability: String,
    val status: CompatStatus,
    /** Measured value or proof reference; required for CONFIRMED/DETECTED. */
    val evidence: String,
) {
    init {
        require(capability.isNotBlank())
        if (status == CompatStatus.CONFIRMED || status == CompatStatus.DETECTED) {
            require(evidence.isNotBlank()) {
                "$capability: $status requires measured evidence, never a claim"
            }
        }
    }
}

data class DeviceProfile(
    val deviceClass: DeviceClass,
    /** Exact model, or "not measured" for untested classes. */
    val model: String,
    /** Exact build fingerprint, or "not measured". */
    val fingerprint: String,
    val cells: List<CompatCell>,
) {
    init {
        require(cells.map { it.capability }.distinct().size == cells.size) {
            "duplicate capability in profile $deviceClass"
        }
        if (cells.any { it.status == CompatStatus.CONFIRMED }) {
            require(model != NOT_MEASURED && fingerprint != NOT_MEASURED) {
                "CONFIRMED requires exact model + firmware"
            }
        }
    }

    fun statusOf(capability: String): CompatStatus =
        cells.firstOrNull { it.capability == capability }?.status
            ?: CompatStatus.UNKNOWN

    companion object { const val NOT_MEASURED = "not measured" }
}

/** Capabilities tracked for every profile, in display order. */
val compatCapabilities: List<String> = listOf(
    "catalogue.discovery", "app.launch", "home.role", "favourites.persistence",
    "tvinput.sources", "tvinput.preview", "settings.sources", "settings.picture",
    "settings.sound", "settings.projection", "display.modes", "display.hdr",
    "audio.hdmi", "input.remote", "permissions.runtime", "appops.usage",
    "updates.install",
)

private fun notTestedProfile(deviceClass: DeviceClass): DeviceProfile =
    DeviceProfile(
        deviceClass = deviceClass,
        model = DeviceProfile.NOT_MEASURED,
        fingerprint = DeviceProfile.NOT_MEASURED,
        cells = compatCapabilities.map {
            CompatCell(it, CompatStatus.NOT_TESTED, "no hardware measurement yet")
        },
    )

/**
 * MiBox profile measured read-only on 2027-01-01 (NUV-NOI-004 phase 1
 * scenarios + NUV-NOI-008 shell profile, no install, no change).
 * CONFIRMED = scenario executed on this exact device + firmware.
 * DETECTED = seen in dumps/features only, not exercised end to end.
 */
val miboxProfile: DeviceProfile = DeviceProfile(
    deviceClass = DeviceClass.MIBOX_GOOGLE_TV,
    model = "MiTV-AFMU0",
    fingerprint =
        "Xiaomi/twilight/twilight:14/UKG3.250826.001/V816.0.15.0.UZFAABX:user/release-keys",
    cells = listOf(
        CompatCell("catalogue.discovery", CompatStatus.CONFIRMED,
            "10 TV entries + 1 mobile visible, cold 1032/553 ms (NOI-004)"),
        CompatCell("app.launch", CompatStatus.CONFIRMED,
            "Settings launched foreground, back returned to Nuvia (NOI-004)"),
        CompatCell("home.role", CompatStatus.DETECTED,
            "role holder launcherx priority 2; Nuvia HOME not taken"),
        CompatCell("favourites.persistence", CompatStatus.CONFIRMED,
            "favourite survived force-stop cold start, DataStore (NOI-004)"),
        CompatCell("tvinput.sources", CompatStatus.UNSUPPORTED,
            "tv_input inputMap empty on this box; Live hidden by design"),
        CompatCell("tvinput.preview", CompatStatus.UNSUPPORTED,
            "no passthrough candidate on this box"),
        CompatCell("settings.sources", CompatStatus.UNKNOWN,
            "public intent resolution not exercised on device yet"),
        CompatCell("settings.picture", CompatStatus.UNKNOWN,
            "no verified OEM picture component; generic fallback only"),
        CompatCell("settings.sound", CompatStatus.UNKNOWN,
            "public intent resolution not exercised on device yet"),
        CompatCell("settings.projection", CompatStatus.DETECTED,
            "cast_receiver + mediashell features present; not exercised"),
        CompatCell("display.modes", CompatStatus.DETECTED,
            "3840x2160/1920x1080/1280x720, 23.976-60 Hz in dumpsys display"),
        CompatCell("display.hdr", CompatStatus.DETECTED,
            "supportedHdrTypes=[2] (HDR10), maxLuminance 1000; no HDR playback test"),
        CompatCell("audio.hdmi", CompatStatus.DETECTED,
            "STREAM_MUSIC device hdmi(400); formats not enumerated"),
        CompatCell("input.remote", CompatStatus.CONFIRMED,
            "D-pad navigation + long-press favourite executed (NOI-004)"),
        CompatCell("permissions.runtime", CompatStatus.DETECTED,
            "io.nuvia.tv declares 0 permission, runtime list empty"),
        CompatCell("appops.usage", CompatStatus.UNKNOWN,
            "appops get io.nuvia.tv empty; usage access not granted/tested"),
        CompatCell("updates.install", CompatStatus.DETECTED,
            "fresh install Success 4.345 s; A->B update not yet executed"),
    ),
)

/** Full matrix: one measured profile, every other class NOT_TESTED. */
val compatibilityMatrix: List<DeviceProfile> = listOf(
    miboxProfile,
    notTestedProfile(DeviceClass.ANDROID_TV_BOX),
    notTestedProfile(DeviceClass.GOOGLE_TV_HDMI),
    notTestedProfile(DeviceClass.SMART_TV_TUNER),
    notTestedProfile(DeviceClass.AOSP_TV),
    notTestedProfile(DeviceClass.PROJECTOR),
    notTestedProfile(DeviceClass.FIRE_TV),
)

/**
 * A capability may be offered in UI only when CONFIRMED on the exact
 * profile, or DETECTED with a runtime probe re-checking it live.
 * UNKNOWN / UNSUPPORTED / NOT_TESTED are never offered.
 */
fun offerable(status: CompatStatus, liveProbeOk: Boolean): Boolean =
    status == CompatStatus.CONFIRMED ||
        (status == CompatStatus.DETECTED && liveProbeOk)
