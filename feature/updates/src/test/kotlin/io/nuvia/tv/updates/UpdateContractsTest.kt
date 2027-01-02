package io.nuvia.tv.updates

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpdateContractsTest {
    private val sha = "a".repeat(64)

    private fun release(
        versionCode: Int = 22,
        prerelease: Boolean = false,
        packageName: String = UpdateSource.PACKAGE_NAME,
        sizeBytes: Long = 2_000_000,
        sha256: String = sha,
        url: String = "https://github.com/Scripted27/nuvia-tv/releases/download/v1/nuvia-tv.apk",
        name: String = "nuvia-tv.apk",
    ) = ReleaseInfo(
        tag = "v$versionCode",
        versionCode = versionCode,
        versionName = "1.$versionCode",
        packageName = packageName,
        notes = "notes",
        prerelease = prerelease,
        asset = ReleaseAsset(name, url, sizeBytes, sha256),
    )

    @Test fun newerVersionIsAvailable() {
        val d = UpdatePolicy.evaluate(21, UpdateChannel.STABLE, release(22))
        assertTrue(d is UpdateDecision.Available)
    }

    @Test fun sameVersionIsUpToDate() {
        assertEquals(
            UpdateDecision.UpToDate,
            UpdatePolicy.evaluate(22, UpdateChannel.STABLE, release(22)),
        )
    }

    @Test fun olderVersionIsDowngradeRefused() {
        assertEquals(
            UpdateDecision.Rejected(UpdateRejection.DOWNGRADE),
            UpdatePolicy.evaluate(22, UpdateChannel.STABLE, release(21)),
        )
    }

    @Test fun prereleaseHiddenOnStableVisibleOnAlpha() {
        val pre = release(23, prerelease = true)
        assertEquals(
            UpdateDecision.Rejected(UpdateRejection.PRERELEASE_ON_STABLE),
            UpdatePolicy.evaluate(22, UpdateChannel.STABLE, pre),
        )
        assertTrue(UpdatePolicy.evaluate(22, UpdateChannel.ALPHA, pre) is UpdateDecision.Available)
    }

    @Test fun packageMismatchRefused() {
        assertEquals(
            UpdateDecision.Rejected(UpdateRejection.PACKAGE_MISMATCH),
            UpdatePolicy.evaluate(21, UpdateChannel.STABLE, release(packageName = "io.autre.app")),
        )
    }

    @Test fun invalidSizeAndChecksumAndUrlAndExtensionRefused() {
        assertEquals(
            UpdateDecision.Rejected(UpdateRejection.INVALID_SIZE),
            UpdatePolicy.evaluate(21, UpdateChannel.STABLE, release(sizeBytes = 0)),
        )
        assertEquals(
            UpdateDecision.Rejected(UpdateRejection.INVALID_CHECKSUM_FORMAT),
            UpdatePolicy.evaluate(21, UpdateChannel.STABLE, release(sha256 = "xyz")),
        )
        assertEquals(
            UpdateDecision.Rejected(UpdateRejection.UNAPPROVED_DOWNLOAD_URL),
            UpdatePolicy.evaluate(21, UpdateChannel.STABLE, release(url = "https://exemple.invalid/a.apk")),
        )
        assertEquals(
            UpdateDecision.Rejected(UpdateRejection.UNAPPROVED_DOWNLOAD_URL),
            UpdatePolicy.evaluate(21, UpdateChannel.STABLE, release(url = "http://github.com/a.apk")),
        )
        assertEquals(
            UpdateDecision.Rejected(UpdateRejection.NOT_AN_APK),
            UpdatePolicy.evaluate(21, UpdateChannel.STABLE, release(name = "nuvia-tv.zip")),
        )
    }

    @Test fun selectLatestRespectsChannel() {
        val releases = listOf(release(22), release(24, prerelease = true), release(23))
        val stable = UpdatePolicy.selectLatest(21, UpdateChannel.STABLE, releases)
        assertEquals(23, (stable as UpdateDecision.Available).release.versionCode)
        val alpha = UpdatePolicy.selectLatest(21, UpdateChannel.ALPHA, releases)
        assertEquals(24, (alpha as UpdateDecision.Available).release.versionCode)
    }

    @Test fun downloadedApkVerification() {
        val r = release(22)
        fun verify(
            size: Long = r.asset.sizeBytes,
            sum: String = sha,
            pkg: String = UpdateSource.PACKAGE_NAME,
            code: Int = 22,
            sig: Boolean = true,
        ) = DownloadedApkVerifier.verify(r, size, sum, pkg, code, sig, installedVersionCode = 21)

        assertEquals(DownloadVerification.OK, verify())
        assertEquals(DownloadVerification.SIZE_MISMATCH, verify(size = 1))
        assertEquals(DownloadVerification.CHECKSUM_MISMATCH, verify(sum = "b".repeat(64)))
        assertEquals(DownloadVerification.PACKAGE_MISMATCH, verify(pkg = "io.autre.app"))
        assertEquals(DownloadVerification.DOWNGRADE, verify(code = 21))
        assertEquals(DownloadVerification.SIGNATURE_INCOMPATIBLE, verify(sig = false))
    }

    @Test fun offlineCheckNeverBlocks() {
        val checking = UpdateStateMachine.transition(UpdateState.Idle, UpdateEvent.CheckRequested)
        assertEquals(UpdateState.Checking, checking)
        assertEquals(
            UpdateState.Idle,
            UpdateStateMachine.transition(
                UpdateState.Checking,
                UpdateEvent.CheckFailed(UpdateError.NETWORK_UNAVAILABLE),
            ),
        )
    }

    @Test fun networkErrorDuringDownloadIsResumable() {
        val downloading = UpdateState.Downloading(release(22), bytesDone = 500)
        val failed = UpdateStateMachine.transition(
            downloading,
            UpdateEvent.DownloadFailed(UpdateError.DOWNLOAD_INTERRUPTED),
        )
        assertEquals(UpdateState.Failed(UpdateError.DOWNLOAD_INTERRUPTED, resumable = true), failed)
    }

    @Test fun cancellationFromCheckingAndDownloading() {
        assertEquals(
            UpdateState.Cancelled,
            UpdateStateMachine.transition(UpdateState.Checking, UpdateEvent.CancelRequested),
        )
        assertEquals(
            UpdateState.Cancelled,
            UpdateStateMachine.transition(
                UpdateState.Downloading(release(22), 10),
                UpdateEvent.CancelRequested,
            ),
        )
        assertNull(
            UpdateStateMachine.transition(
                UpdateState.ReadyToInstall(release(22)),
                UpdateEvent.CancelRequested,
            ),
        )
    }

    @Test fun happyPathToReadyToInstall() {
        var state: UpdateState = UpdateState.Idle
        state = UpdateStateMachine.transition(state, UpdateEvent.CheckRequested)!!
        state = UpdateStateMachine.transition(
            state,
            UpdateEvent.CheckCompleted(UpdateDecision.Available(release(22))),
        )!!
        state = UpdateStateMachine.transition(state, UpdateEvent.DownloadRequested)!!
        state = UpdateStateMachine.transition(state, UpdateEvent.DownloadProgress(2_000_000))!!
        state = UpdateStateMachine.transition(state, UpdateEvent.DownloadCompleted)!!
        state = UpdateStateMachine.transition(
            state,
            UpdateEvent.VerificationCompleted(DownloadVerification.OK),
        )!!
        assertTrue(state is UpdateState.ReadyToInstall)
    }

    @Test fun verificationFailureIsNotResumable() {
        val state = UpdateStateMachine.transition(
            UpdateState.Verifying(release(22)),
            UpdateEvent.VerificationCompleted(DownloadVerification.CHECKSUM_MISMATCH),
        )
        assertEquals(UpdateState.Failed(UpdateError.VERIFICATION_FAILED, resumable = false), state)
    }

    @Test fun autoCheckPolicy() {
        val policy = AutoCheckPolicy()
        assertTrue(policy.isDue(lastCheckMillis = null, nowMillis = 0, networkAvailable = true))
        assertFalse(policy.isDue(lastCheckMillis = null, nowMillis = 0, networkAvailable = false))
        assertFalse(policy.isDue(0, AutoCheckPolicy.DEFAULT_INTERVAL_MILLIS - 1, true))
        assertTrue(policy.isDue(0, AutoCheckPolicy.DEFAULT_INTERVAL_MILLIS, true))
        assertFalse(AutoCheckPolicy(enabled = false).isDue(null, 0, true))
    }

    @Test fun resumeAfterInterruption() {
        assertTrue(ResumePolicy.canResume(2_000_000, 500_000))
        assertEquals(500_000, ResumePolicy.resumeOffset(2_000_000, 500_000))
        assertFalse(ResumePolicy.canResume(2_000_000, 0))
        assertFalse(ResumePolicy.canResume(2_000_000, 2_000_000))
        assertFalse(ResumePolicy.canResume(2_000_000, 3_000_000))
        assertEquals(0, ResumePolicy.resumeOffset(2_000_000, 3_000_000))
    }
}
