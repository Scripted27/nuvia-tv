package io.nuvia.tv.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

enum class PackageChangeKind { ADDED, REMOVED, CHANGED, REPLACED }

data class PackageChange(val packageName: String, val kind: PackageChangeKind)

/** Pure mapping, unit-tested without Android. */
internal fun packageChangeKind(action: String?, replacing: Boolean): PackageChangeKind? =
    when (action) {
        Intent.ACTION_PACKAGE_ADDED -> if (replacing) PackageChangeKind.REPLACED else PackageChangeKind.ADDED
        Intent.ACTION_PACKAGE_REMOVED -> if (replacing) PackageChangeKind.REPLACED else PackageChangeKind.REMOVED
        Intent.ACTION_PACKAGE_CHANGED -> PackageChangeKind.CHANGED
        Intent.ACTION_PACKAGE_REPLACED -> PackageChangeKind.REPLACED
        else -> null
    }

/**
 * Install / uninstall / update events for the current user, via the public
 * package broadcasts. The receiver is registered only while collected and
 * always unregistered on cancellation, so lifecycle stays with the caller.
 */
fun Context.packageChanges(): Flow<PackageChange> = callbackFlow {
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            intent ?: return
            val packageName = intent.data?.schemeSpecificPart ?: return
            val replacing = intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)
            val kind = packageChangeKind(intent.action, replacing) ?: return
            trySend(PackageChange(packageName = packageName, kind = kind))
        }
    }
    val filter = IntentFilter().apply {
        addAction(Intent.ACTION_PACKAGE_ADDED)
        addAction(Intent.ACTION_PACKAGE_REMOVED)
        addAction(Intent.ACTION_PACKAGE_CHANGED)
        addAction(Intent.ACTION_PACKAGE_REPLACED)
        addDataScheme("package")
    }
    if (Build.VERSION.SDK_INT >= 33) {
        registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
    } else {
        @Suppress("UnspecifiedRegisterReceiverFlag")
        registerReceiver(receiver, filter)
    }
    awaitClose { val ignored = runCatching { unregisterReceiver(receiver) } }
}
