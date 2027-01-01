package io.nuvia.tv.platform.oem

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import io.nuvia.tv.model.CapabilityStatus
import io.nuvia.tv.model.SettingsKind

/**
 * NUV-NOI-006 preparation: public settings intents + verified OEM
 * adapters for sources / image / sound / projection menus.
 *
 * Rule: an intent is offered only after PackageManager resolution proves
 * a handler exists on THIS device. No component name is invented, no OEM
 * launcher/settings is replaced, and the adapter registry stays empty
 * until an adapter is verified on real hardware (device + build recorded).
 */

/** Public candidate actions per settings kind, most specific first. */
fun publicSettingsCandidates(kind: SettingsKind): List<String> = when (kind) {
    SettingsKind.SYSTEM -> listOf(Settings.ACTION_SETTINGS)
    SettingsKind.DISPLAY -> listOf(
        Settings.ACTION_DISPLAY_SETTINGS,
        Settings.ACTION_SETTINGS,
    )
    SettingsKind.SOUND -> listOf(
        Settings.ACTION_SOUND_SETTINGS,
        Settings.ACTION_SETTINGS,
    )
    // No public standard "sources/input" settings action exists; the
    // TvInputManager.ACTION_SETUP_INPUTS flow is the public candidate.
    SettingsKind.SOURCES -> listOf(
        android.media.tv.TvInputManager.ACTION_SETUP_INPUTS,
        Settings.ACTION_SETTINGS,
    )
    // Image tuning is OEM territory; display settings is the public floor.
    SettingsKind.OEM_IMAGE -> listOf(Settings.ACTION_DISPLAY_SETTINGS)
    SettingsKind.PROJECTION -> listOf(
        Settings.ACTION_CAST_SETTINGS,
        Settings.ACTION_SETTINGS,
    )
    SettingsKind.DEVELOPER -> listOf(
        Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS,
        Settings.ACTION_SETTINGS,
    )
}

sealed interface SettingsResolution {
    /** A handler was resolved on this device for [action]. */
    data class Resolved(val action: String, val packageName: String) :
        SettingsResolution
    /** No candidate resolved: hide the entry, never guess a component. */
    data object Unresolved : SettingsResolution
}

/** Pure selection: first candidate present in [resolvedActions]. */
fun selectSettingsAction(
    kind: SettingsKind,
    resolvedActions: Map<String, String>,
): SettingsResolution {
    for (action in publicSettingsCandidates(kind)) {
        val pkg = resolvedActions[action]
        if (!pkg.isNullOrBlank()) return SettingsResolution.Resolved(action, pkg)
    }
    return SettingsResolution.Unresolved
}

/** Resolve every candidate on this device; unresolved kinds stay hidden. */
fun Context.resolveSettingsKinds(): Map<SettingsKind, SettingsResolution> {
    val pm = packageManager
    return SettingsKind.entries.associateWith { kind ->
        val resolved = publicSettingsCandidates(kind).mapNotNull { action ->
            val intent = Intent(action)
            @Suppress("DEPRECATION")
            val info = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            info?.activityInfo?.packageName?.let { action to it }
        }.toMap()
        selectSettingsAction(kind, resolved)
    }
}

fun Context.settingsIntent(kind: SettingsKind): Intent? =
    when (val resolution = resolveSettingsKinds()[kind]) {
        is SettingsResolution.Resolved ->
            Intent(resolution.action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        else -> null
    }

/**
 * A vendor adapter may only enter this registry with hardware evidence:
 * exact device, build fingerprint and the observed behaviour. Until then
 * manufacturer fallback remains UNKNOWN everywhere (see tvinput layer).
 */
data class VerifiedOemAdapter(
    val vendor: String,
    val kind: SettingsKind,
    val component: String,
    val verifiedDevice: String,
    val verifiedBuild: String,
    val evidence: String,
)

object OemAdapterRegistry {
    /** Empty by design: nothing is hardware-verified yet. */
    val adapters: List<VerifiedOemAdapter> = emptyList()

    fun fallbackStatus(kind: SettingsKind): CapabilityStatus =
        if (adapters.any { it.kind == kind }) CapabilityStatus.AVAILABLE
        else CapabilityStatus.UNKNOWN
}
