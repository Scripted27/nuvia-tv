package io.nuvia.tv.platform.diagnostics

import io.nuvia.tv.feature.diagnostics.LogcatAccess
import io.nuvia.tv.feature.diagnostics.LogcatCollectionError
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * NUV-LUM-007 negative tests for the Android logcat provider: permission
 * absent, verification error, revocation during collection and collection
 * failure all fall back to own-process logs with a typed error, and the
 * full dump is never touched without an effective grant.
 */
class AndroidLogcatProviderTest {
    @Test fun failedCommandNeverReturnsPartialOutput() {
        val process = ProcessBuilder("sh", "-c", "echo partial; exit 1").start()
        kotlin.test.assertFailsWith<java.util.concurrent.ExecutionException> {
            AndroidLogcatProvider.readDump(process, 3000)
        }
    }

    @Test fun timeoutIncludesBlockedReads() {
        val process = ProcessBuilder("sh", "-c", "exec sleep 5").start()
        kotlin.test.assertFailsWith<java.util.concurrent.TimeoutException> {
            AndroidLogcatProvider.readDump(process, 100)
        }
        kotlin.test.assertTrue(process.waitFor(2, java.util.concurrent.TimeUnit.SECONDS))
    }


    private fun provider(
        verify: () -> Boolean,
        full: () -> List<String> = { error("full dump must not run") },
        own: () -> List<String> = { listOf("own line") },
    ) = AndroidLogcatProvider(
        verifyReadLogs = verify,
        isSystemApp = { true },
        collectFull = full,
        collectOwn = own,
    )

    @Test
    fun permissionAbsentOwnProcessOnlyEvenForSystemApp() {
        val result = provider(verify = { false }).collect()
        assertEquals(LogcatAccess.OWN_PROCESS, result.access)
        assertEquals(listOf("own line"), result.lines)
        assertNull(result.error)
    }

    @Test
    fun verificationErrorFallsBackWithTypedError() {
        val result = provider(verify = { throw SecurityException("boom") }).collect()
        assertEquals(LogcatAccess.OWN_PROCESS, result.access)
        assertEquals(listOf("own line"), result.lines)
        assertEquals(LogcatCollectionError.PERMISSION_CHECK_FAILED, result.error)
    }

    @Test
    fun revocationDuringCollectionDiscardsFullLines() {
        var checks = 0
        val result = provider(
            verify = { ++checks == 1 },
            full = { listOf("full secret line") },
        ).collect()
        assertEquals(LogcatAccess.OWN_PROCESS, result.access)
        assertEquals(listOf("own line"), result.lines)
        assertEquals(
            LogcatCollectionError.PERMISSION_REVOKED_DURING_COLLECTION,
            result.error,
        )
    }

    @Test
    fun verificationErrorAfterCollectionDiscardsFullLines() {
        var checks = 0
        val result = provider(
            verify = {
                if (++checks == 1) true else throw SecurityException("boom")
            },
            full = { listOf("full secret line") },
        ).collect()
        assertEquals(LogcatAccess.OWN_PROCESS, result.access)
        assertEquals(listOf("own line"), result.lines)
        assertEquals(LogcatCollectionError.PERMISSION_CHECK_FAILED, result.error)
    }

    @Test
    fun fullCollectionFailureFallsBackWithTypedError() {
        val result = provider(
            verify = { true },
            full = { throw IllegalStateException("logcat died") },
        ).collect()
        assertEquals(LogcatAccess.OWN_PROCESS, result.access)
        assertEquals(listOf("own line"), result.lines)
        assertEquals(LogcatCollectionError.COLLECTION_FAILED, result.error)
    }

    @Test
    fun effectiveGrantStableThroughCollectionReturnsFull() {
        var checks = 0
        val result = provider(
            verify = { checks++; true },
            full = { listOf("full line") },
        ).collect()
        assertEquals(LogcatAccess.FULL_WITH_PERMISSION, result.access)
        assertEquals(listOf("full line"), result.lines)
        assertNull(result.error)
        assertEquals(2, checks, "verified before and after the full dump")
    }

    @Test
    fun planReverifiesOnEveryCall() {
        var granted = true
        val p = provider(verify = { granted })
        assertEquals(LogcatAccess.FULL_WITH_PERMISSION, p.plan().access)
        granted = false
        assertEquals(LogcatAccess.OWN_PROCESS, p.plan().access)
    }
}
