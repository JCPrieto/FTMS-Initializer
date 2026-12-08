package es.jcprieto.ftmsinitializer.launcher

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context

enum class TargetApp(val packageName: String?) {
    MyWhoosh("com.mywhoosh.whooshgame"),
    Manual(null),
}

enum class LaunchResult { Opened, Unavailable, Failed }

object TargetAppLauncher {
    fun isAvailable(context: Context, target: TargetApp): Boolean =
        target.packageName?.let { context.packageManager.getLaunchIntentForPackage(it) != null } == true

    fun open(activity: Activity, target: TargetApp): LaunchResult {
        val name = target.packageName ?: return LaunchResult.Unavailable
        return try {
            val intent = activity.packageManager.getLaunchIntentForPackage(name) ?: return LaunchResult.Unavailable
            activity.startActivity(intent)
            LaunchResult.Opened
        } catch (_: ActivityNotFoundException) {
            LaunchResult.Unavailable
        } catch (_: SecurityException) {
            LaunchResult.Failed
        }
    }
}
