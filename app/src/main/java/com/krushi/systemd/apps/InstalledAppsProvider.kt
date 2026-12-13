package com.krushi.systemd.apps

import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Process
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Immutable
data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val icon: ImageBitmap?,
    val isAlwaysAllowed: Boolean
)

class InstalledAppsProvider(private val context: Context) {

    suspend fun loadLaunchableApps(): List<InstalledAppInfo> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val launcherApps = context.getSystemService(LauncherApps::class.java)
        val alwaysAllowed = AlwaysAllowedApps.resolvePermanent(context)
        val selfPkg = context.packageName

        val byPackage = LinkedHashMap<String, InstalledAppInfo>()

        // Primary: LauncherApps for the current user profile
        runCatching {
            launcherApps?.getActivityList(null, Process.myUserHandle())?.forEach { activityInfo ->
                val appInfo = activityInfo.applicationInfo
                val pkg = appInfo.packageName
                if (pkg != selfPkg && !byPackage.containsKey(pkg)) {
                    val label = activityInfo.label?.toString()?.takeIf { it.isNotBlank() }
                        ?: appInfo.loadLabel(pm).toString()
                    val icon = runCatching {
                        activityInfo.getIcon(0).toScaledImageBitmap()
                    }.getOrNull() ?: runCatching {
                        appInfo.loadIcon(pm).toScaledImageBitmap()
                    }.getOrNull()
                    byPackage[pkg] = InstalledAppInfo(
                        packageName = pkg,
                        label = label,
                        icon = icon,
                        isAlwaysAllowed = alwaysAllowed.contains(pkg)
                    )
                }
            }
        }

        // Fallback/supplement: ACTION_MAIN + CATEGORY_LAUNCHER query
        runCatching {
            val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL).forEach { resolveInfo ->
                val pkg = resolveInfo.activityInfo?.packageName ?: return@forEach
                if (pkg != selfPkg && !byPackage.containsKey(pkg)) {
                    val label = resolveInfo.loadLabel(pm).toString()
                    val icon = runCatching {
                        resolveInfo.loadIcon(pm).toScaledImageBitmap()
                    }.getOrNull()
                    byPackage[pkg] = InstalledAppInfo(
                        packageName = pkg,
                        label = label,
                        icon = icon,
                        isAlwaysAllowed = alwaysAllowed.contains(pkg)
                    )
                }
            }
        }

        byPackage.values.sortedWith(
            compareBy<InstalledAppInfo> { it.isAlwaysAllowed }
                .thenBy { it.label.lowercase() }
        )
    }

    fun hasLauncherIcon(packageName: String): Boolean {
        val pm = context.packageManager
        val launcherApps = context.getSystemService(LauncherApps::class.java)
        val viaLauncherApps = runCatching {
            launcherApps?.getActivityList(packageName, Process.myUserHandle())?.isNotEmpty() == true
        }.getOrDefault(false)
        if (viaLauncherApps) return true

        val launcherIntent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setPackage(packageName)
        return runCatching {
            pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL).isNotEmpty()
        }.getOrDefault(false)
    }
}

private fun Drawable.toScaledImageBitmap(maxSizePx: Int = 96): ImageBitmap {
    if (this is BitmapDrawable && bitmap != null) {
        val bmp = if (bitmap.width > maxSizePx || bitmap.height > maxSizePx) {
            Bitmap.createScaledBitmap(bitmap, maxSizePx, maxSizePx, true)
        } else {
            bitmap
        }
        return bmp.asImageBitmap()
    }
    val width = intrinsicWidth.takeIf { it > 0 }?.coerceAtMost(maxSizePx) ?: maxSizePx
    val height = intrinsicHeight.takeIf { it > 0 }?.coerceAtMost(maxSizePx) ?: maxSizePx
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    setBounds(0, 0, canvas.width, canvas.height)
    draw(canvas)
    return bitmap.asImageBitmap()
}
