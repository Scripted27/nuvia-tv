package io.nuvia.tv.platform.oem

/**
 * NUV-NOI-006 — extensible device/OEM classification.
 *
 * Classification is driven by *observed signals* (system features, build
 * fields, resolved packages), never by a hardcoded brand assumption.
 * Unknown stays unknown: a signal set that proves nothing yields
 * [OemFormFactor.UNKNOWN] / [OemPlatformFamily.UNKNOWN] instead of a guess.
 * New families are added as new [OemProfileRule] entries in a registry,
 * not by editing call sites.
 */
enum class OemPlatformFamily {
    GOOGLE_TV, ANDROID_TV, AOSP_TV, FIRE_OS, UNKNOWN,
}

enum class OemFormFactor {
    TELEVISION, SET_TOP_BOX, PROJECTOR, STICK, UNKNOWN,
}

/** Raw, already-observed signals. All fields come from public APIs. */
data class OemDeviceSignals(
    val manufacturer: String? = null,
    val brand: String? = null,
    val model: String? = null,
    val device: String? = null,
    /** `PackageManager.hasSystemFeature` results keyed by feature name. */
    val systemFeatures: Set<String> = emptySet(),
    /** Features whose probe failed: unknown, never absent (NOI-010). */
    val unknownFeatures: Set<String> = emptySet(),
    /** Packages proven present by targeted resolution (never enumerated). */
    val resolvedPackages: Set<String> = emptySet(),
    /** Packages whose probe failed: unknown, never absent (NOI-010). */
    val unknownPackages: Set<String> = emptySet(),
    val hasTvInputService: Boolean? = null,
    val sdkInt: Int? = null,
    /** Exact build identity fields for verified-adapter matching. */
    val product: String? = null,
    val fingerprint: String? = null,
    val buildType: String? = null,
) {
    /** Exact identity, or null when any field is unobserved. */
    fun identity(): OemDeviceIdentity? {
        val m = manufacturer?.takeIf { it.isNotBlank() } ?: return null
        val mo = model?.takeIf { it.isNotBlank() } ?: return null
        val pr = product?.takeIf { it.isNotBlank() } ?: return null
        val fp = fingerprint?.takeIf { it.isNotBlank() } ?: return null
        val bt = buildType?.takeIf { it.isNotBlank() } ?: return null
        return OemDeviceIdentity(m, mo, pr, fp, bt)
    }
}

data class OemProfile(
    val family: OemPlatformFamily,
    val formFactor: OemFormFactor,
    /** Human-readable evidence, for diagnostics/inventory. Never a claim
     *  beyond the signals that produced it. */
    val evidence: List<String>,
    /** True only when a rule matched on positive evidence. */
    val classified: Boolean,
)

/** One extensible classification rule. Higher [priority] wins. */
interface OemProfileRule {
    val id: String
    val priority: Int
    fun classify(signals: OemDeviceSignals): OemProfile?
}

object FireOsRule : OemProfileRule {
    override val id = "fire-os"
    override val priority = 100
    override fun classify(signals: OemDeviceSignals): OemProfile? {
        val feature = signals.systemFeatures.any {
            it.equals("amazon.hardware.fire_tv", true) ||
                it.startsWith("amazon.", true)
        }
        val maker = signals.manufacturer?.equals("Amazon", true) == true
        if (!feature && !maker) return null
        val stick = signals.model?.contains("stick", true) == true
        return OemProfile(
            OemPlatformFamily.FIRE_OS,
            if (stick) OemFormFactor.STICK else OemFormFactor.UNKNOWN,
            listOfNotNull(
                if (feature) "amazon system feature present" else null,
                if (maker) "manufacturer=Amazon" else null,
                if (stick) "model mentions stick" else null,
            ),
            classified = true,
        )
    }
}

object GoogleTvRule : OemProfileRule {
    override val id = "google-tv"
    override val priority = 90
    override fun classify(signals: OemDeviceSignals): OemProfile? {
        val launcher = "com.google.android.apps.tv.launcherx" in signals.resolvedPackages
        val leanback = "android.software.leanback" in signals.systemFeatures
        if (!launcher) return null
        return OemProfile(
            OemPlatformFamily.GOOGLE_TV,
            OemFormFactor.UNKNOWN,
            listOfNotNull(
                "Google TV launcher resolved",
                if (leanback) "leanback feature present" else null,
            ),
            classified = true,
        )
    }
}

object AndroidTvRule : OemProfileRule {
    override val id = "android-tv"
    override val priority = 80
    override fun classify(signals: OemDeviceSignals): OemProfile? {
        val leanback = "android.software.leanback" in signals.systemFeatures
        val tv = "android.hardware.type.television" in signals.systemFeatures
        if (!leanback && !tv) return null
        return OemProfile(
            OemPlatformFamily.ANDROID_TV,
            formFactorOf(signals),
            listOfNotNull(
                if (leanback) "leanback feature present" else null,
                if (tv) "television hardware feature present" else null,
            ),
            classified = true,
        )
    }
}

object AospTvRule : OemProfileRule {
    override val id = "aosp-tv"
    override val priority = 70
    override fun classify(signals: OemDeviceSignals): OemProfile? {
        // AOSP TV: TV input service present but no Google/Android TV shell
        // evidence. Deliberately conservative: needs positive TIF evidence.
        if (signals.hasTvInputService != true) return null
        if ("android.software.leanback" in signals.systemFeatures) return null
        // A failed leanback probe cannot prove "no leanback shell".
        if ("android.software.leanback" in signals.unknownFeatures) return null
        return OemProfile(
            OemPlatformFamily.AOSP_TV,
            formFactorOf(signals),
            listOf("TvInputManager service present without leanback shell"),
            classified = true,
        )
    }
}

/** Form factor from positive signals only; otherwise UNKNOWN. */
fun formFactorOf(signals: OemDeviceSignals): OemFormFactor {
    val text = listOfNotNull(signals.model, signals.device).joinToString(" ")
    return when {
        text.contains("projector", true) -> OemFormFactor.PROJECTOR
        "android.hardware.type.television" in signals.systemFeatures &&
            signals.hasTvInputService == true -> OemFormFactor.TELEVISION
        text.contains("stick", true) -> OemFormFactor.STICK
        else -> OemFormFactor.UNKNOWN
    }
}

class OemProfileClassifier(
    rules: List<OemProfileRule> = defaultOemProfileRules,
) {
    private val rules = rules.sortedByDescending { it.priority }

    fun classify(signals: OemDeviceSignals): OemProfile {
        for (rule in rules) {
            rule.classify(signals)?.let { return it }
        }
        return OemProfile(
            OemPlatformFamily.UNKNOWN,
            formFactorOf(signals),
            listOf("no classification rule matched observed signals"),
            classified = false,
        )
    }
}

val defaultOemProfileRules: List<OemProfileRule> =
    listOf(FireOsRule, GoogleTvRule, AndroidTvRule, AospTvRule)
