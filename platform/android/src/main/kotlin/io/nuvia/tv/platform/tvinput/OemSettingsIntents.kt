package io.nuvia.tv.platform.tvinput

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.tv.TvInputManager
import android.provider.Settings
import io.nuvia.tv.model.SettingsKind

/**
 * NUV-NOI-006 preparation: inventory of PUBLIC settings intents for
 * sources / image / sound / projection, resolved live on the device.
 * No OEM package or activity is hardcoded or launched from here; a
 * resolved candidate still requires hardware verification before the UI
 * may present it as an OEM adapter (manufacturerFallback stays UNKNOWN
 * until then). The OEM launcher, TV app and settings are preserved.
 */
data class OemIntentCandidate(
    val kind: SettingsKind,
    val action: String,
    val note: String,
    /** Always true until verified on the exact device/build. */
    val requiresHardwareVerification: Boolean = true,
)

data class ResolvedOemIntent(
    val candidate: OemIntentCandidate,
    /** Resolved activity component names, empty = not offered on this device. */
    val resolvedActivities: List<String>,
) {
    val isOffered: Boolean get() = resolvedActivities.isNotEmpty()
}

val publicOemIntentCandidates: List<OemIntentCandidate> = listOf(
    OemIntentCandidate(SettingsKind.SOURCES, TvInputManager.ACTION_SETUP_INPUTS,
        "System TV input setup; primary public sources entry."),
    OemIntentCandidate(SettingsKind.SYSTEM, Settings.ACTION_SETTINGS,
        "Top-level system settings."),
    OemIntentCandidate(SettingsKind.DISPLAY, Settings.ACTION_DISPLAY_SETTINGS,
        "Display settings; picture/image menus often live under it on OEM builds."),
    OemIntentCandidate(SettingsKind.OEM_IMAGE, Settings.ACTION_DISPLAY_SETTINGS,
        "No public standard image-menu action exists; display settings is the " +
            "only public candidate and must be verified per OEM."),
    OemIntentCandidate(SettingsKind.SOUND, Settings.ACTION_SOUND_SETTINGS,
        "Sound settings."),
    OemIntentCandidate(SettingsKind.PROJECTION, Settings.ACTION_CAST_SETTINGS,
        "Cast/projection settings where the OEM exposes them."),
    OemIntentCandidate(SettingsKind.DEVELOPER, Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS,
        "Developer settings; inventory only, never required by the standard APK."),
)

fun resolveOemIntents(context: Context): List<ResolvedOemIntent> {
    val pm = context.packageManager
    return publicOemIntentCandidates.map { candidate ->
        val intent = Intent(candidate.action)
        val resolved = try {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        } catch (e: RuntimeException) {
            emptyList()
        }
        ResolvedOemIntent(
            candidate = candidate,
            resolvedActivities = resolved.mapNotNull {
                it.activityInfo?.let { info -> "${info.packageName}/${info.name}" }
            }.distinct(),
        )
    }
}

/** Settings kinds actually offered by a resolved public intent on this device. */
fun offeredSettingsKinds(context: Context): Set<SettingsKind> =
    resolveOemIntents(context).filter { it.isOffered }.map { it.candidate.kind }.toSet()
