package io.nuvia.tv.platform.diagnostics

import android.Manifest
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Process
import io.nuvia.tv.feature.diagnostics.LogcatCollection
import io.nuvia.tv.feature.diagnostics.LogcatPlan
import io.nuvia.tv.feature.diagnostics.LogcatPlanner
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/**
 * NUV-LUM-007, INT-V34 step 03: real Android logcat provider behind the
 * diagnostics contract defined by the diagnostics module ([LogcatPlanner]).
 *
 * READ_LOGS is verified effectively with [Context.checkSelfPermission] on
 * every collection, before and after a full collection. The result is never
 * read from DataStore, a cache, the system-app status, a historical grant or
 * the manifest. This library deliberately does not declare READ_LOGS: the
 * permission is signature/privileged on Android, declaring it grants nothing
 * by itself, and any declaration is an architect/owner decision. Without an
 * effective grant the provider only ever reads Nuvia's own process logs.
 *
 * Revocation or a verification error during a full collection discards the
 * full lines and falls back to own-process logs with a typed error, exactly
 * as [LogcatPlanner.collectLogcat] prescribes. Raw lines are never logged by
 * this provider; filtering and bounding stay in the diagnostics contract.
 */
class AndroidLogcatProvider internal constructor(
    private val verifyReadLogs: () -> Boolean,
    private val isSystemApp: () -> Boolean,
    private val collectFull: () -> List<String>,
    private val collectOwn: () -> List<String>,
) {
    constructor(context: Context) : this(
        verifyReadLogs = { verifyReadLogs(context.applicationContext) },
        isSystemApp = { isSystemApp(context.applicationContext) },
        collectFull = { runLogcat(full = true) },
        collectOwn = { runLogcat(full = false) },
    )

    /** Effective access plan for the next collection; re-verifies READ_LOGS. */
    fun plan(): LogcatPlan =
        LogcatPlanner.planForCollect(verifyReadLogs, isSystemApp())

    /** One coordinated collection: verify, collect, re-verify, fall back. */
    fun collect(): LogcatCollection = LogcatPlanner.collectLogcat(
        verifyReadLogs = verifyReadLogs,
        isSystemApp = isSystemApp(),
        collectFull = collectFull,
        collectOwn = collectOwn,
    )

    companion object {
        /** Effective READ_LOGS check, executed fresh on every call. */
        fun verifyReadLogs(context: Context): Boolean =
            context.checkSelfPermission(Manifest.permission.READ_LOGS) ==
                PackageManager.PERMISSION_GRANTED

        /** Informational only: system status grants no logcat access. */
        fun isSystemApp(context: Context): Boolean =
            context.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0

        private const val MAX_RAW_LINES = 4_000
        private const val TIMEOUT_SECONDS = 10L

        /**
         * Bounded `logcat -d` dump. Full mode is only reached after an
         * effective READ_LOGS grant; own mode pins the dump to this process.
         * Any failure throws, so the planner maps it to a typed error and
         * the secure own-process fallback.
         */
        internal fun runLogcat(full: Boolean): List<String> {
            val command = mutableListOf("logcat", "-d", "-t", MAX_RAW_LINES.toString())
            if (!full) {
                command += "--pid=${Process.myPid()}"
            }
            return readDump(ProcessBuilder(command).start(), TIMEOUT_SECONDS * 1000)
        }

        // Include blocking reads and process termination in the same deadline.
        internal fun readDump(process: java.lang.Process, timeoutMillis: Long): List<String> {
            val read = FutureTask<List<String>> {
                val lines = ArrayList<String>()
                BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8)).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (lines.size < MAX_RAW_LINES) lines.add(line)
                    }
                }
                check(process.waitFor() == 0) { "Logcat collection failed" }
                lines
            }
            try {
                Thread(read, "diagnostics-logcat").apply { isDaemon = true }.start()
                return read.get(timeoutMillis, TimeUnit.MILLISECONDS)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw e
            } finally {
                read.cancel(true)
                process.destroy()
            }
        }
    }
}
