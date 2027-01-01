package io.nuvia.tv.platform.oem

import io.nuvia.tv.model.SettingsKind

/**
 * NUV-NOI-006 — settings inventory handed to Amande (interface).
 *
 * Pure data, no Compose, no Android types: Amande renders rows from this
 * inventory and reports back an opaque [OemSettingsInventoryItem.id];
 * launching stays in the platform layer. Unavailable/unverified entries
 * are present in the full inventory (for diagnostics) but flagged
 * non-offerable so the UI omits them instead of showing dead rows.
 */
data class OemSettingsInventoryItem(
    /** Opaque candidate id to hand back for launch. */
    val id: String,
    val kind: SettingsKind,
    val availability: OemAvailability,
    val verification: OemVerification,
    /** Resolved target components (evidence; UI need not display). */
    val resolvedActivities: List<String>,
    val note: String,
) {
    val offerable: Boolean get() = availability == OemAvailability.AVAILABLE
}

data class OemSettingsInventory(
    val profile: OemProfile,
    val items: List<OemSettingsInventoryItem>,
    /** Settings kinds with at least one offerable entry right now. */
    val offerableKinds: Set<SettingsKind>,
) {
    fun offerableItems(): List<OemSettingsInventoryItem> =
        items.filter { it.offerable }

    fun item(id: String): OemSettingsInventoryItem? =
        items.firstOrNull { it.id == id }
}

fun inventoryOf(
    profile: OemProfile,
    entries: List<OemSettingsEntry>,
): OemSettingsInventory {
    val items = entries.map {
        OemSettingsInventoryItem(
            id = it.candidate.id,
            kind = it.kind,
            availability = it.availability,
            verification = it.candidate.verification,
            resolvedActivities = it.resolvedActivities,
            note = it.candidate.note,
        )
    }
    return OemSettingsInventory(
        profile = profile,
        items = items,
        offerableKinds = items.filter { it.offerable }.map { it.kind }.toSet(),
    )
}

/**
 * Dynamic disappearance: entries present before and gone/unavailable now.
 * The UI must drop focus from vanished rows (Amande) — this diff is the
 * signal, computed from two live discoveries, never from a cache.
 */
data class OemInventoryChange(
    val appearedOfferable: List<String>,
    val disappearedOfferable: List<String>,
    val becameUnavailable: List<String>,
)

fun diffInventory(
    previous: OemSettingsInventory,
    current: OemSettingsInventory,
): OemInventoryChange {
    val beforeOfferable = previous.offerableItems().map { it.id }.toSet()
    val nowOfferable = current.offerableItems().map { it.id }.toSet()
    val beforeById = previous.items.associateBy { it.id }
    return OemInventoryChange(
        appearedOfferable = (nowOfferable - beforeOfferable).sorted(),
        disappearedOfferable = (beforeOfferable - nowOfferable).sorted(),
        becameUnavailable = current.items
            .filter {
                it.availability == OemAvailability.UNAVAILABLE &&
                    beforeById[it.id]?.offerable == true
            }
            .map { it.id }.sorted(),
    )
}

/** Typed launch outcome; refusal and disappearance are distinct. */
sealed interface OemLaunchResult {
    data class Started(val id: String, val component: String?) : OemLaunchResult
    /** Entry was not offerable at launch time (re-resolved live). */
    data class NotOfferable(val id: String, val availability: OemAvailability) :
        OemLaunchResult
    /** System refused (SecurityException / exported=false). */
    data class Denied(val id: String) : OemLaunchResult
    /** Target vanished between discovery and launch. */
    data class Vanished(val id: String) : OemLaunchResult
    data class Failed(val id: String, val reason: String) : OemLaunchResult
}

/** Launch seam: Android implementation starts the resolved intent. */
fun interface OemSettingsLauncher {
    fun launch(entry: OemSettingsEntry): OemLaunchResult
}

/**
 * Launch by inventory id with a fresh live discovery first, so a setting
 * that disappeared dynamically is reported [OemLaunchResult.Vanished] /
 * [OemLaunchResult.NotOfferable] instead of crashing or launching stale.
 */
fun launchSettings(
    id: String,
    registry: OemSettingsRegistry,
    profile: OemProfile,
    resolver: OemIntentResolver,
    launcher: OemSettingsLauncher,
    identity: OemDeviceIdentity? = null,
): OemLaunchResult {
    val entry = registry.discover(profile, resolver, identity)
        .firstOrNull { it.candidate.id == id }
        ?: return OemLaunchResult.Vanished(id)
    if (!entry.offerable) {
        return if (entry.availability == OemAvailability.UNAVAILABLE) {
            OemLaunchResult.Vanished(id)
        } else {
            OemLaunchResult.NotOfferable(id, entry.availability)
        }
    }
    return launcher.launch(entry)
}
