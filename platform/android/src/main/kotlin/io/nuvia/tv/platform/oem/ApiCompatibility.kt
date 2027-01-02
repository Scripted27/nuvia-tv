package io.nuvia.tv.platform.oem

/**
 * NUV-NOI-011 lot A — API-level gates, pure and JVM-tested.
 *
 * minSdk is 24 and the MiBox runs API 34, so a permission or service
 * introduced after 24 must classify as UNAVAILABLE on older devices,
 * never as DENIED/NOT_REQUESTED: the user cannot grant what the
 * platform does not have yet, and `checkSelfPermission` on a
 * not-yet-existing permission answers "denied" for the wrong reason.
 *
 * Introduction levels are the documented public values, verified
 * against the SDK `api-versions.xml` (API 36) during this mission:
 * REQUEST_INSTALL_PACKAGES 26, RoleManager 29, QUERY_ALL_PACKAGES /
 * MANAGE_EXTERNAL_STORAGE 30, BLUETOOTH_CONNECT and
 * SCHEDULE_EXACT_ALARM 31, POST_NOTIFICATIONS 33,
 * TvView.setVideoFrozen 36 (see videoFreezeMode).
 */

/** API level that introduced [permission], or null when it predates minSdk. */
fun permissionIntroducedInApi(permission: String): Int? = when (permission) {
    "android.permission.REQUEST_INSTALL_PACKAGES" -> 26
    "android.permission.QUERY_ALL_PACKAGES" -> 30
    "android.permission.MANAGE_EXTERNAL_STORAGE" -> 30
    "android.permission.BLUETOOTH_CONNECT" -> 31
    "android.permission.BLUETOOTH_SCAN" -> 31
    "android.permission.BLUETOOTH_ADVERTISE" -> 31
    "android.permission.SCHEDULE_EXACT_ALARM" -> 31
    "android.permission.POST_NOTIFICATIONS" -> 33
    else -> null
}

/**
 * Gate state for [capability] on [sdkInt], or null when the row is
 * fully available on this API level and the live probe decides.
 * UNAVAILABLE means "the platform surface does not exist here",
 * distinct from DENIED (exists, user said no), NOT_DECLARED (exists,
 * manifest silent) and UNKNOWN (probe failed).
 */
fun capabilityApiGateState(
    sdkInt: Int,
    capability: OemCapability,
): OemGrantState? {
    when (capability.id) {
        // RoleManager exists only from API 29.
        "home.role", "roles.other" ->
            if (sdkInt < 29) return OemGrantState.UNAVAILABLE
        // Per-app unknown-sources gate exists only from API 26.
        "updates.install-request" ->
            if (sdkInt < 26) return OemGrantState.UNAVAILABLE
        // Exact alarms are unrestricted before API 31: the special
        // access itself is what does not exist yet, so the row is
        // effectively granted without any declaration (see
        // exactAlarmState for the full classification).
        "alarm.exact" ->
            if (sdkInt < 31) return OemGrantState.GRANTED
    }
    val introduced = capability.permission?.let(::permissionIntroducedInApi)
    if (introduced != null && sdkInt < introduced) {
        return OemGrantState.UNAVAILABLE
    }
    return null
}

/**
 * Exact-alarm classification (NUV-NOI-011). Before API 31 exact
 * alarms need no special access: GRANTED whatever the manifest says.
 * From API 31 the permission must be declared and the system toggle
 * allowed; undeclared is NOT_DECLARED, unreadable is UNKNOWN, and a
 * revoked toggle (previously granted, now refused) is REVOKED so
 * Diagnostics/UI see the loss instead of a plain refusal.
 */
fun exactAlarmState(
    sdkInt: Int,
    declared: Boolean?,
    systemAllows: Boolean?,
    previous: OemGrantState? = null,
): OemGrantState = when {
    sdkInt < 31 -> OemGrantState.GRANTED
    declared == null -> OemGrantState.UNKNOWN
    !declared -> OemGrantState.NOT_DECLARED
    systemAllows == null -> OemGrantState.UNKNOWN
    systemAllows -> OemGrantState.GRANTED
    previous == OemGrantState.GRANTED -> OemGrantState.REVOKED
    else -> OemGrantState.DENIED
}

/**
 * Refusal/revocation transitions, named once for Diagnostics diagnostics
 * and UI presentation (NUV-NOI-011 lot D): a grant that turns
 * into a refusal is a revocation, a grant that vanishes with its
 * platform surface is a loss, and an unreadable probe after a grant
 * is neither — it is UNKNOWN and must not be shown as either.
 */
fun grantTransitionKind(
    from: OemGrantState?,
    to: OemGrantState,
): OemCapabilityChange.Kind = when {
    from == null -> OemCapabilityChange.Kind.APPEARED
    from == to -> OemCapabilityChange.Kind.CHANGED
    to == OemGrantState.GRANTED -> OemCapabilityChange.Kind.GRANTED
    from == OemGrantState.GRANTED && to == OemGrantState.REVOKED ->
        OemCapabilityChange.Kind.REVOKED
    from == OemGrantState.GRANTED && to == OemGrantState.DENIED ->
        OemCapabilityChange.Kind.REVOKED
    from == OemGrantState.GRANTED && to == OemGrantState.UNAVAILABLE ->
        OemCapabilityChange.Kind.LOST
    to == OemGrantState.DENIED -> OemCapabilityChange.Kind.REFUSED
    to == OemGrantState.UNAVAILABLE -> OemCapabilityChange.Kind.LOST
    else -> OemCapabilityChange.Kind.CHANGED
}
