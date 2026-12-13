package com.krushi.systemd.permissions

import android.Manifest
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

data class PermissionChecklistState(
    val usageAccessGranted: Boolean,
    val overlayGranted: Boolean,
    val notificationsGranted: Boolean,
    val batteryExemptionGranted: Boolean
) {
    val requiredGrantedCount: Int
        get() = (if (usageAccessGranted) 1 else 0) + (if (overlayGranted) 1 else 0)

    val optionalGrantedCount: Int
        get() = (if (notificationsGranted) 1 else 0) + (if (batteryExemptionGranted) 1 else 0)

    val canContinue: Boolean
        get() = usageAccessGranted && overlayGranted

    val allRecommendedGranted: Boolean
        get() = canContinue && notificationsGranted && batteryExemptionGranted

    companion object {
        const val REQUIRED_TOTAL = 2
        const val OPTIONAL_TOTAL = 2
    }
}

object PermissionChecker {

    fun inspect(context: Context): PermissionChecklistState = PermissionChecklistState(
        usageAccessGranted = hasUsageStatsPermission(context),
        overlayGranted = Settings.canDrawOverlays(context),
        notificationsGranted = hasNotificationPermission(context),
        batteryExemptionGranted = isIgnoringBatteryOptimizations(context)
    )

    fun hasUsageStatsPermission(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
            ?: return false
        @Suppress("DEPRECATION") // Supported across all minSdk 29+ targets without newer API gating.
        val mode = appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName
        )
        return when (mode) {
            AppOpsManager.MODE_ALLOWED -> true
            AppOpsManager.MODE_DEFAULT -> {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.PACKAGE_USAGE_STATS
                ) == PackageManager.PERMISSION_GRANTED
            }
            else -> false
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        val enabledInSettings = NotificationManagerCompat.from(context).areNotificationsEnabled()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED && enabledInSettings
        } else {
            enabledInSettings
        }
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val powerManager = context.getSystemService(PowerManager::class.java) ?: return false
        return powerManager.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun hasSendSmsPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED

    fun isVivoDevice(): Boolean =
        Build.MANUFACTURER.equals("vivo", ignoreCase = true) ||
            Build.BRAND.equals("vivo", ignoreCase = true)

    fun openUsageAccessSettings(context: Context): Boolean {
        val packageUri = Uri.fromParts("package", context.packageName, null)
        val targeted = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            data = packageUri
        }
        return launchFirstAvailable(
            context,
            targeted,
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
            appDetailsIntent(context)
        )
    }

    fun openOverlaySettings(context: Context): Boolean {
        val packageUri = Uri.fromParts("package", context.packageName, null)
        return launchFirstAvailable(
            context,
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, packageUri),
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
            appDetailsIntent(context)
        )
    }

    fun openNotificationSettings(context: Context): Boolean {
        val appNotifications = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
        return launchFirstAvailable(
            context,
            appNotifications,
            appDetailsIntent(context)
        )
    }

    fun openBatteryOptimizationSettings(context: Context): Boolean {
        val packageUri = Uri.fromParts("package", context.packageName, null)
        return launchFirstAvailable(
            context,
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri),
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            appDetailsIntent(context)
        )
    }

    fun openAppDetailsSettings(context: Context): Boolean =
        launchFirstAvailable(
            context,
            appDetailsIntent(context),
            Intent(Settings.ACTION_SETTINGS)
        )

    fun openSimSettings(context: Context): Boolean =
        launchFirstAvailable(
            context,
            Intent("android.settings.MANAGE_ALL_SIM_PROFILES_SETTINGS"),
            Intent(Settings.ACTION_NETWORK_OPERATOR_SETTINGS),
            Intent(Settings.ACTION_WIRELESS_SETTINGS),
            Intent(Settings.ACTION_SETTINGS)
        )

    private fun appDetailsIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        )

    private fun launchFirstAvailable(context: Context, vararg intents: Intent): Boolean {
        for (intent in intents) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val resolved = intent.resolveActivity(context.packageManager)
            if (resolved != null) {
                try {
                    context.startActivity(intent)
                    return true
                } catch (_: Exception) {
                    // Try next fallback intent.
                }
            }
        }
        return false
    }
}
