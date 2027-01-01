package io.nuvia.tv.updates

/**
 * Contrats purs du mécanisme de mise à jour Nuvia TV (NUV-LUM-001).
 * Kotlin pur, aucune dépendance Android : la couche platform:android
 * (téléchargement, PackageInstaller, consentement système) consomme ces
 * contrats, jamais l'inverse. Voir docs/adr/updates.md.
 */

/** Source officielle unique. Aucune URL arbitraire n'est acceptée. */
object UpdateSource {
    const val REPOSITORY = "Scripted27/nuvia-tv"
    const val RELEASES_API = "https://api.github.com/repos/Scripted27/nuvia-tv/releases"
    const val PACKAGE_NAME = "io.nuvia.tv"

    /** Hôtes de téléchargement approuvés (redirections GitHub Releases). */
    val APPROVED_DOWNLOAD_HOSTS = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
    )

    fun isApprovedDownloadUrl(url: String): Boolean {
        if (!url.startsWith("https://")) return false
        val host = url.removePrefix("https://").substringBefore('/').substringBefore(':')
        return host in APPROVED_DOWNLOAD_HOSTS
    }
}

enum class UpdateChannel {
    STABLE, ALPHA;

    /** Une prerelease n'est visible que sur le canal alpha explicite. */
    fun accepts(prerelease: Boolean): Boolean = this == ALPHA || !prerelease
}

/** Asset APK d'une release GitHub officielle, avec métadonnées vérifiables. */
data class ReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val sha256: String,
)

data class ReleaseInfo(
    val tag: String,
    val versionCode: Int,
    val versionName: String,
    val packageName: String,
    val notes: String,
    val prerelease: Boolean,
    val asset: ReleaseAsset,
)

enum class UpdateRejection {
    SAME_VERSION,
    DOWNGRADE,
    PRERELEASE_ON_STABLE,
    PACKAGE_MISMATCH,
    INVALID_SIZE,
    INVALID_CHECKSUM_FORMAT,
    UNAPPROVED_DOWNLOAD_URL,
    NOT_AN_APK,
}

sealed interface UpdateDecision {
    data class Available(val release: ReleaseInfo) : UpdateDecision
    data class Rejected(val reason: UpdateRejection) : UpdateDecision
    data object UpToDate : UpdateDecision
}

object UpdatePolicy {
    private val SHA256_HEX = Regex("^[0-9a-fA-F]{64}$")

    /**
     * Décide si [candidate] peut être proposée à un appareil en
     * [installedVersionCode] sur [channel]. versionCode strictement
     * supérieur exigé : égal = à jour, inférieur = rétrogradation refusée.
     */
    fun evaluate(
        installedVersionCode: Int,
        channel: UpdateChannel,
        candidate: ReleaseInfo,
    ): UpdateDecision {
        if (candidate.packageName != UpdateSource.PACKAGE_NAME) {
            return UpdateDecision.Rejected(UpdateRejection.PACKAGE_MISMATCH)
        }
        if (!channel.accepts(candidate.prerelease)) {
            return UpdateDecision.Rejected(UpdateRejection.PRERELEASE_ON_STABLE)
        }
        if (candidate.versionCode == installedVersionCode) return UpdateDecision.UpToDate
        if (candidate.versionCode < installedVersionCode) {
            return UpdateDecision.Rejected(UpdateRejection.DOWNGRADE)
        }
        validateAsset(candidate.asset)?.let { return UpdateDecision.Rejected(it) }
        return UpdateDecision.Available(candidate)
    }

    fun validateAsset(asset: ReleaseAsset): UpdateRejection? = when {
        !asset.name.endsWith(".apk", ignoreCase = true) -> UpdateRejection.NOT_AN_APK
        asset.sizeBytes <= 0 -> UpdateRejection.INVALID_SIZE
        !SHA256_HEX.matches(asset.sha256) -> UpdateRejection.INVALID_CHECKSUM_FORMAT
        !UpdateSource.isApprovedDownloadUrl(asset.downloadUrl) ->
            UpdateRejection.UNAPPROVED_DOWNLOAD_URL
        else -> null
    }

    /** Choisit la release proposable la plus récente pour le canal, ou null. */
    fun selectLatest(
        installedVersionCode: Int,
        channel: UpdateChannel,
        releases: List<ReleaseInfo>,
    ): UpdateDecision {
        val eligible = releases
            .filter { channel.accepts(it.prerelease) }
            .maxByOrNull { it.versionCode }
            ?: return UpdateDecision.UpToDate
        return evaluate(installedVersionCode, channel, eligible)
    }
}

/** Vérification du fichier téléchargé avant toute proposition d'installation. */
enum class DownloadVerification {
    OK,
    SIZE_MISMATCH,
    CHECKSUM_MISMATCH,
    PACKAGE_MISMATCH,
    SIGNATURE_INCOMPATIBLE,
    DOWNGRADE,
}

object DownloadedApkVerifier {
    fun verify(
        expected: ReleaseInfo,
        actualSizeBytes: Long,
        actualSha256: String,
        actualPackageName: String,
        actualVersionCode: Int,
        signatureCompatible: Boolean,
        installedVersionCode: Int,
    ): DownloadVerification = when {
        actualSizeBytes != expected.asset.sizeBytes -> DownloadVerification.SIZE_MISMATCH
        !actualSha256.equals(expected.asset.sha256, ignoreCase = true) ->
            DownloadVerification.CHECKSUM_MISMATCH
        actualPackageName != UpdateSource.PACKAGE_NAME -> DownloadVerification.PACKAGE_MISMATCH
        actualVersionCode <= installedVersionCode -> DownloadVerification.DOWNGRADE
        !signatureCompatible -> DownloadVerification.SIGNATURE_INCOMPATIBLE
        else -> DownloadVerification.OK
    }
}

/** Machine à états du parcours de mise à jour, pilotée par l'interface D-pad. */
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: ReleaseInfo) : UpdateState
    data class Downloading(val release: ReleaseInfo, val bytesDone: Long) : UpdateState
    data class Verifying(val release: ReleaseInfo) : UpdateState
    data class ReadyToInstall(val release: ReleaseInfo) : UpdateState
    data class Failed(val error: UpdateError, val resumable: Boolean) : UpdateState
    data object Cancelled : UpdateState
}

enum class UpdateError {
    NETWORK_UNAVAILABLE,
    RATE_LIMITED,
    DOWNLOAD_INTERRUPTED,
    INSUFFICIENT_STORAGE,
    VERIFICATION_FAILED,
    SYSTEM_REFUSED,
    UNKNOWN,
}

object UpdateStateMachine {
    /** Transitions autorisées ; toute autre transition est refusée (null). */
    fun transition(state: UpdateState, event: UpdateEvent): UpdateState? = when (event) {
        UpdateEvent.CheckRequested ->
            if (state is UpdateState.Idle || state is UpdateState.UpToDate ||
                state is UpdateState.Failed || state is UpdateState.Cancelled
            ) UpdateState.Checking else null

        is UpdateEvent.CheckCompleted -> when {
            state !is UpdateState.Checking -> null
            event.decision is UpdateDecision.Available ->
                UpdateState.Available(event.decision.release)
            else -> UpdateState.UpToDate
        }

        is UpdateEvent.CheckFailed ->
            if (state is UpdateState.Checking) {
                // Hors ligne : jamais bloquant, retour silencieux à Idle si réseau absent.
                if (event.error == UpdateError.NETWORK_UNAVAILABLE) UpdateState.Idle
                else UpdateState.Failed(event.error, resumable = true)
            } else null

        UpdateEvent.DownloadRequested ->
            if (state is UpdateState.Available) {
                UpdateState.Downloading(state.release, bytesDone = 0)
            } else null

        is UpdateEvent.DownloadProgress ->
            if (state is UpdateState.Downloading) {
                state.copy(bytesDone = event.bytesDone.coerceIn(0, state.release.asset.sizeBytes))
            } else null

        UpdateEvent.DownloadCompleted ->
            if (state is UpdateState.Downloading) UpdateState.Verifying(state.release) else null

        is UpdateEvent.DownloadFailed ->
            if (state is UpdateState.Downloading) {
                UpdateState.Failed(
                    event.error,
                    resumable = event.error == UpdateError.DOWNLOAD_INTERRUPTED ||
                        event.error == UpdateError.NETWORK_UNAVAILABLE,
                )
            } else null

        is UpdateEvent.VerificationCompleted ->
            if (state is UpdateState.Verifying) {
                if (event.result == DownloadVerification.OK) {
                    UpdateState.ReadyToInstall(state.release)
                } else {
                    UpdateState.Failed(UpdateError.VERIFICATION_FAILED, resumable = false)
                }
            } else null

        UpdateEvent.CancelRequested -> when (state) {
            is UpdateState.Checking, is UpdateState.Downloading -> UpdateState.Cancelled
            else -> null
        }

        UpdateEvent.Dismissed -> when (state) {
            is UpdateState.Available, is UpdateState.Failed,
            is UpdateState.Cancelled, is UpdateState.UpToDate,
            -> UpdateState.Idle
            else -> null
        }
    }
}

sealed interface UpdateEvent {
    data object CheckRequested : UpdateEvent
    data class CheckCompleted(val decision: UpdateDecision) : UpdateEvent
    data class CheckFailed(val error: UpdateError) : UpdateEvent
    data object DownloadRequested : UpdateEvent
    data class DownloadProgress(val bytesDone: Long) : UpdateEvent
    data object DownloadCompleted : UpdateEvent
    data class DownloadFailed(val error: UpdateError) : UpdateEvent
    data class VerificationCompleted(val result: DownloadVerification) : UpdateEvent
    data object CancelRequested : UpdateEvent
    data object Dismissed : UpdateEvent
}

/**
 * Politique de vérification automatique configurable.
 * L'absence de réseau ne bloque jamais le launcher : une vérification
 * automatique hors ligne est simplement reportée.
 */
data class AutoCheckPolicy(
    val enabled: Boolean = true,
    val intervalMillis: Long = DEFAULT_INTERVAL_MILLIS,
    val channel: UpdateChannel = UpdateChannel.STABLE,
) {
    fun isDue(lastCheckMillis: Long?, nowMillis: Long, networkAvailable: Boolean): Boolean {
        if (!enabled || !networkAvailable) return false
        if (lastCheckMillis == null) return true
        return nowMillis - lastCheckMillis >= intervalMillis
    }

    companion object {
        const val DEFAULT_INTERVAL_MILLIS: Long = 24L * 60 * 60 * 1000
    }
}

/** Reprise après interruption : ne reprendre que si le partiel est cohérent. */
object ResumePolicy {
    fun canResume(expectedSizeBytes: Long, partialBytes: Long): Boolean =
        partialBytes in 1 until expectedSizeBytes

    fun resumeOffset(expectedSizeBytes: Long, partialBytes: Long): Long =
        if (canResume(expectedSizeBytes, partialBytes)) partialBytes else 0
}
