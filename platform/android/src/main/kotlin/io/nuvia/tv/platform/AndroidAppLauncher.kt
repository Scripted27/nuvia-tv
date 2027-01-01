package io.nuvia.tv.platform

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import io.nuvia.tv.model.AppId
import io.nuvia.tv.model.AppLauncher
import io.nuvia.tv.model.LaunchResult

/**
 * Explicit launch of one entry point by component name, public APIs only.
 * The caller Activity is preferred so the launched app joins the right task;
 * an application context falls back to FLAG_ACTIVITY_NEW_TASK.
 */
class AndroidAppLauncher(private val context: Context) : AppLauncher {

    override suspend fun launch(id: AppId): LaunchResult {
        val component = ComponentName(id.packageName, id.activityName)
        val intent = Intent(Intent.ACTION_MAIN)
            .setComponent(component)
            .addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
            .addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        // Distinguish "gone" from "refused" before starting anything.
        val resolved = runCatching {
            context.packageManager.getActivityInfo(component, 0)
        }.getOrNull() ?: return LaunchResult.NotFound
        if (!resolved.enabled || !resolved.exported) return LaunchResult.Denied

        return try {
            context.startActivity(intent)
            LaunchResult.Started
        } catch (_: ActivityNotFoundException) {
            LaunchResult.NotFound
        } catch (_: SecurityException) {
            LaunchResult.Denied
        } catch (_: RuntimeException) {
            LaunchResult.Unavailable
        }
    }
}
