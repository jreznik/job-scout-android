package cz.jobscout.app.domain.background

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import cz.jobscout.app.data.model.AppSettings

data class SystemPermissionState(
    val notificationsAllowed: Boolean,
    val batteryOptimizationExempt: Boolean
)

object SystemPermissions {
    fun read(context: Context): SystemPermissionState {
        val notif = runCatching {
            val enabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                enabled && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            } else enabled
        }.getOrDefault(false)
        val battery = runCatching {
            (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isIgnoringBatteryOptimizations(context.packageName) == true
        }.getOrDefault(false)
        return SystemPermissionState(notif, battery)
    }

    fun needsRuntimeNotificationPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    fun appNotificationSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }

    fun requestBatteryExemptionIntent(context: Context): Intent {
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:" + context.packageName)
        }
        return if (direct.resolveActivity(context.packageManager) != null) direct
        else Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    }

    fun batterySettingsIntent(): Intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
}

/** Pure policy: prompt for notifications + battery exemption exactly once, never over the About dialog. */
object InitialPermissionsPolicy {
    fun shouldPrompt(loadedSettings: AppSettings?, aboutDialogShowing: Boolean, alreadyHandledThisSession: Boolean): Boolean {
        if (loadedSettings == null || aboutDialogShowing || alreadyHandledThisSession) return false
        return !loadedSettings.hasPromptedInitialPermissions
    }
}
