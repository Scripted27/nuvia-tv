package io.nuvia.tv.platform.oem

import io.nuvia.tv.model.SettingsKind

/**
 * NUV-NOI-006 — pure intent selection.
 *
 * For one settings kind, exactly one outcome, in priority order:
 * a specific action (verified OEM adapter first, then public standard),
 * a generic fallback that may contain the menu, an unverified candidate
 * (inventory only, never offered), an unknown outcome when resolution
 * itself failed (an error is never "absent"), or unavailable.
 * Pure JVM: entries in, selection out, no Android types.
 */
sealed interface OemSettingsSelection {
    val kind: SettingsKind

    /** Offerable specific action for [kind]. */
    data class Specific(val entry: OemSettingsEntry) : OemSettingsSelection {
        override val kind: SettingsKind get() = entry.kind
        val verified: Boolean
            get() = entry.candidate.verification ==
                OemVerification.VERIFIED_ON_HARDWARE
    }

    /** Offerable generic menu that may contain [kind]; labelled as such. */
    data class GenericFallback(val entry: OemSettingsEntry) : OemSettingsSelection {
        override val kind: SettingsKind get() = entry.kind
    }

    /** Resolves but not hardware-verified: never offered to the user. */
    data class Unverified(val entry: OemSettingsEntry) : OemSettingsSelection {
        override val kind: SettingsKind get() = entry.kind
    }

    /** Resolution failed: unknown, never collapsed into unavailable. */
    data class Unknown(override val kind: SettingsKind) : OemSettingsSelection

    /** No candidate resolves on this device/build. */
    data class Unavailable(override val kind: SettingsKind) : OemSettingsSelection
}

fun selectSettings(
    entries: List<OemSettingsEntry>,
    kind: SettingsKind,
): OemSettingsSelection {
    val forKind = entries.filter { it.kind == kind }
    val offerable = forKind.filter { it.offerable }
    offerable
        .filter { it.candidate.role == OemCandidateRole.SPECIFIC }
        .sortedBy {
            if (it.candidate.verification ==
                OemVerification.VERIFIED_ON_HARDWARE) 0 else 1
        }
        .firstOrNull()
        ?.let { return OemSettingsSelection.Specific(it) }
    offerable
        .firstOrNull { it.candidate.role == OemCandidateRole.GENERIC_FALLBACK }
        ?.let { return OemSettingsSelection.GenericFallback(it) }
    forKind
        .firstOrNull { it.availability == OemAvailability.UNVERIFIED }
        ?.let { return OemSettingsSelection.Unverified(it) }
    if (forKind.any { it.availability == OemAvailability.UNKNOWN }) {
        return OemSettingsSelection.Unknown(kind)
    }
    return OemSettingsSelection.Unavailable(kind)
}

/** Selection for every kind present in [entries]. */
fun selectAllSettings(
    entries: List<OemSettingsEntry>,
): Map<SettingsKind, OemSettingsSelection> =
    entries.map { it.kind }.distinct()
        .associateWith { selectSettings(entries, it) }
