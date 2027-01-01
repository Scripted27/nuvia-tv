package io.nuvia.tv.platform

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

/**
 * Read-only facts about an installed package, for the update flow owned by
 * feature:updates. This provider never downloads, never installs and adds
 * no permission: it only reports what PackageManager already knows.
 */
data class InstalledAppInfo(
    val packageName: String,
    /** Installed versionCode as Long (API 28+ longVersionCode, widened before). */
    val versionCode: Long,
    val versionName: String?,
    /** SHA-256 fingerprints, lowercase hex, of the installed signing certificates. */
    val signingCertificateSha256: List<String>,
)

interface InstalledAppInfoProvider {
    /** Null when the package is not installed for the current user. */
    fun installedAppInfo(packageName: String): InstalledAppInfo?

    /** Own package shortcut, the usual update-check target. */
    fun ownAppInfo(): InstalledAppInfo?

    /**
     * Whether the system currently allows this app to request package
     * installs. Pure query: declaring REQUEST_INSTALL_PACKAGES is an
     * architect/owner decision, never taken in this module.
     */
    fun canRequestPackageInstalls(): Boolean
}

class AndroidInstalledAppInfoProvider(context: Context) : InstalledAppInfoProvider {

    private val appContext: Context = context.applicationContext

    override fun installedAppInfo(packageName: String): InstalledAppInfo? {
        val info = runCatching { packageInfo(packageName) }.getOrNull() ?: return null
        return InstalledAppInfo(
            packageName = packageName,
            versionCode = longVersionCode(info),
            versionName = info.versionName,
            signingCertificateSha256 = signingFingerprints(info),
        )
    }

    override fun ownAppInfo(): InstalledAppInfo? = installedAppInfo(appContext.packageName)

    override fun canRequestPackageInstalls(): Boolean {
        if (Build.VERSION.SDK_INT < 26) return false
        val pm = appContext.packageManager
        return try {
            @Suppress("DEPRECATION")
            val info = pm.getPackageInfo(appContext.packageName, PackageManager.GET_PERMISSIONS)
            info.requestedPermissions?.contains("android.permission.REQUEST_INSTALL_PACKAGES") == true &&
                pm.canRequestPackageInstalls()
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: RuntimeException) {
            // Access denied or service unavailable. Never authorize installation on error.
            false
        }
    }

    private fun packageInfo(packageName: String): PackageInfo {
        val pm = appContext.packageManager
        return if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageInfo(
                packageName,
                PackageManager.PackageInfoFlags.of(
                    PackageManager.GET_SIGNING_CERTIFICATES.toLong(),
                ),
            )
        } else if (Build.VERSION.SDK_INT >= 28) {
            pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
        }
    }

    private fun longVersionCode(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }

    private fun signingFingerprints(info: PackageInfo): List<String> {
        val certificates: List<ByteArray> = if (Build.VERSION.SDK_INT >= 28) {
            val signingInfo = info.signingInfo ?: return emptyList()
            val signers = if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.signingCertificateHistory
            }
            signers?.map { it.toByteArray() }.orEmpty()
        } else {
            @Suppress("DEPRECATION")
            info.signatures?.map { it.toByteArray() }.orEmpty()
        }
        return certificates.map(::sha256Hex).distinct().sorted()
    }
}

/** Lowercase hex SHA-256, pure and unit-tested. */
internal fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { byte -> "%02x".format(byte) }
