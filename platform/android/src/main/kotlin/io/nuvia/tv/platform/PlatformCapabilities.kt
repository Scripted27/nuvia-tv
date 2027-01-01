package io.nuvia.tv.platform

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings

/**
 * What this device actually offers, probed through public APIs.
 * Nothing is announced without proof: every flag is a live query, and the
 * launcher must stay usable when a capability is absent (box without Live,
 * OEM forbidding the HOME role, old Android without RoleManager...).
 */
data class PlatformCapabilities(
    val isTelevision: Boolean,
    val hasLeanbackFeature: Boolean,
    /** HOME role exists on this Android version (API 29+). */
    val homeRoleAvailable: Boolean,
    /** Nuvia currently holds the HOME role. Available != held. */
    val homeRoleHeld: Boolean,
    /** False when RoleManager answers could not be read: available/
     *  held are then unknown, not proven false (NUV-NOI-010). */
    val homeRoleProbeKnown: Boolean = true,
    /** False when a hasSystemFeature probe itself failed: the
     *  leanback/television flags are then unknown, not proven
     *  absent (NUV-NOI-011). */
    val featureProbeKnown: Boolean = true,
    val sdkInt: Int,
)

fun Context.platformCapabilities(): PlatformCapabilities {
    // A failed feature probe must never crash the launcher nor
    // claim "not a TV": flags read false, probeKnown says unknown.
    val leanbackProbe = runCatching {
        packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    }.getOrNull()
    @Suppress("DEPRECATION")
    val televisionProbe = runCatching {
        packageManager.hasSystemFeature(PackageManager.FEATURE_TELEVISION)
    }.getOrNull()
    val leanback = leanbackProbe == true
    val television = televisionProbe == true
    val featureProbeKnown = leanbackProbe != null && televisionProbe != null
    var roleAvailable = false
    var roleHeld = false
    var roleProbeKnown = Build.VERSION.SDK_INT < 29
    if (Build.VERSION.SDK_INT >= 29) {
        val roleManager = try {
            getSystemService(RoleManager::class.java)
        } catch (e: RuntimeException) {
            null
        }
        if (roleManager != null) {
            val available = runCatching {
                roleManager.isRoleAvailable(RoleManager.ROLE_HOME)
            }.getOrNull()
            val held = if (available == true) {
                runCatching { roleManager.isRoleHeld(RoleManager.ROLE_HOME) }
                    .getOrNull()
            } else {
                null
            }
            roleProbeKnown = available != null &&
                (available == false || held != null)
            roleAvailable = available == true
            roleHeld = roleAvailable && held == true
        }
    }
    return PlatformCapabilities(
        isTelevision = television || leanback,
        hasLeanbackFeature = leanback,
        homeRoleAvailable = roleAvailable,
        homeRoleHeld = roleHeld,
        homeRoleProbeKnown = roleProbeKnown,
        featureProbeKnown = featureProbeKnown,
        sdkInt = Build.VERSION.SDK_INT,
    )
}

/**
 * System flow to ask for the HOME role, or null when RoleManager is absent
 * or the role is unavailable. Never forces anything: the user decides in
 * the system UI. Fallback is [homeSettingsIntent].
 */
fun Context.homeRoleRequestIntent(): Intent? {
    if (Build.VERSION.SDK_INT < 29) return null
    val roleManager = try {
        getSystemService(RoleManager::class.java)
    } catch (e: RuntimeException) {
        null
    } ?: return null
    // Unreadable answers offer nothing rather than guessing.
    val available = runCatching {
        roleManager.isRoleAvailable(RoleManager.ROLE_HOME)
    }.getOrNull() ?: return null
    if (!available) return null
    val held = runCatching {
        roleManager.isRoleHeld(RoleManager.ROLE_HOME)
    }.getOrNull() ?: return null
    if (held) return null
    return runCatching {
        roleManager.createRequestRoleIntent(RoleManager.ROLE_HOME)
    }.getOrNull()
}

/** System home-app settings, the documented fallback on every OEM. */
fun homeSettingsIntent(): Intent =
    Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
