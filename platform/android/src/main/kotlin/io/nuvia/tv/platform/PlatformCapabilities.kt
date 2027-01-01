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
    /** Nuvia currently holds the HOME role. */
    val homeRoleHeld: Boolean,
    val sdkInt: Int,
)

fun Context.platformCapabilities(): PlatformCapabilities {
    val leanback = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    @Suppress("DEPRECATION")
    val television = packageManager.hasSystemFeature(PackageManager.FEATURE_TELEVISION)
    var roleAvailable = false
    var roleHeld = false
    if (Build.VERSION.SDK_INT >= 29) {
        val roleManager = getSystemService(RoleManager::class.java)
        if (roleManager != null) {
            roleAvailable = roleManager.isRoleAvailable(RoleManager.ROLE_HOME)
            roleHeld = roleAvailable && roleManager.isRoleHeld(RoleManager.ROLE_HOME)
        }
    }
    return PlatformCapabilities(
        isTelevision = television || leanback,
        hasLeanbackFeature = leanback,
        homeRoleAvailable = roleAvailable,
        homeRoleHeld = roleHeld,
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
    val roleManager = getSystemService(RoleManager::class.java) ?: return null
    if (!roleManager.isRoleAvailable(RoleManager.ROLE_HOME)) return null
    if (roleManager.isRoleHeld(RoleManager.ROLE_HOME)) return null
    return roleManager.createRequestRoleIntent(RoleManager.ROLE_HOME)
}

/** System home-app settings, the documented fallback on every OEM. */
fun homeSettingsIntent(): Intent =
    Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
