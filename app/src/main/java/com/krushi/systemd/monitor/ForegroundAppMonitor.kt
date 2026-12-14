package com.krushi.systemd.monitor

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.krushi.systemd.apps.AlwaysAllowedApps
import com.krushi.systemd.apps.InstalledAppsProvider
import com.krushi.systemd.permissions.PermissionChecker
import java.util.concurrent.ConcurrentHashMap

data class AppPackageMetadata(
    val packageName: String,
    val label: String,
    val hasLauncherIcon: Boolean
)

/**
 * Polls [UsageStatsManager.queryEvents] using [UsageEvents.Event.ACTIVITY_RESUMED] and
 * [UsageEvents.Event.ACTIVITY_PAUSED] — never Accessibility services or VPNs.
 */
class ForegroundAppMonitor(
    context: Context,
    private val appsProvider: InstalledAppsProvider
) {
    private val appContext = context.applicationContext
    private val usageStatsManager = appContext.getSystemService(UsageStatsManager::class.java)
    private val packageManager = appContext.packageManager
    private val tracker = ForegroundEventTracker()

    private var metadataCache = ConcurrentHashMap<String, AppPackageMetadata>()
    private var cachedAlwaysAllowed: Set<String> = emptySet()
    private var cachedProofTemporary: Set<String> = emptySet()
    private var lastAllowlistRefreshMs: Long = 0L
    private var lastQueryEndEpochMs: Long = 0L

    fun resetTracking() {
        tracker.reset()
        lastQueryEndEpochMs = 0L
        metadataCache.clear()
        lastAllowlistRefreshMs = 0L
        cachedProofTemporary = emptySet()
    }

    fun alwaysAllowedPackages(nowEpochMs: Long, includeProofUploadApps: Boolean = false): Set<String> {
        if (cachedAlwaysAllowed.isEmpty() || nowEpochMs - lastAllowlistRefreshMs >= ALLOWLIST_REFRESH_MS) {
            cachedAlwaysAllowed = AlwaysAllowedApps.resolvePermanent(appContext)
            cachedProofTemporary = AlwaysAllowedApps.resolveProofUploadTemporary(appContext)
            lastAllowlistRefreshMs = nowEpochMs
        }
        return if (includeProofUploadApps) {
            cachedAlwaysAllowed + cachedProofTemporary
        } else {
            cachedAlwaysAllowed
        }
    }

    fun resolvePackageMetadata(packageName: String): AppPackageMetadata {
        metadataCache[packageName]?.let { return it }
        val hasLauncher = appsProvider.hasLauncherIcon(packageName)
        val label = runCatching {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getApplicationInfo(
                    packageName,
                    PackageManager.ApplicationInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.getApplicationInfo(packageName, 0)
            }
            packageManager.getApplicationLabel(info).toString().takeIf { it.isNotBlank() }
        }.getOrNull() ?: packageName

        val resolved = AppPackageMetadata(
            packageName = packageName,
            label = label,
            hasLauncherIcon = hasLauncher
        )
        // Only cache packages that already have a launcher icon; newly installed apps can be rechecked.
        if (hasLauncher) {
            metadataCache[packageName] = resolved
        }
        return resolved
    }

    fun poll(nowEpochMs: Long, attributeElapsed: Boolean): ForegroundPollResult? {
        if (!PermissionChecker.hasUsageStatsPermission(appContext)) return null
        val usm = usageStatsManager ?: return null

        val beginMs = if (lastQueryEndEpochMs <= 0L || nowEpochMs < lastQueryEndEpochMs) {
            (nowEpochMs - INITIAL_LOOKBACK_MS).coerceAtLeast(0L)
        } else {
            (lastQueryEndEpochMs - EVENT_QUERY_OVERLAP_MS).coerceAtLeast(0L)
        }

        val events = ArrayList<ForegroundEventRecord>()
        runCatching {
            val usageEvents = usm.queryEvents(beginMs, nowEpochMs)
            val event = UsageEvents.Event()
            while (usageEvents.hasNextEvent()) {
                usageEvents.getNextEvent(event)
                val pkg = event.packageName ?: continue
                when (event.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> {
                        events.add(
                            ForegroundEventRecord(
                                packageName = pkg,
                                className = event.className,
                                type = ForegroundEventType.ACTIVITY_RESUMED,
                                timestampMs = event.timeStamp
                            )
                        )
                    }

                    UsageEvents.Event.ACTIVITY_PAUSED -> {
                        events.add(
                            ForegroundEventRecord(
                                packageName = pkg,
                                className = event.className,
                                type = ForegroundEventType.ACTIVITY_PAUSED,
                                timestampMs = event.timeStamp
                            )
                        )
                    }
                }
            }
        }

        lastQueryEndEpochMs = nowEpochMs
        return tracker.processEvents(
            events = events,
            nowMs = nowEpochMs,
            attributeElapsed = attributeElapsed,
            overlapRetentionCutoffMs = beginMs
        )
    }

    companion object {
        private const val INITIAL_LOOKBACK_MS = 60_000L
        private const val EVENT_QUERY_OVERLAP_MS = 2_000L
        private const val ALLOWLIST_REFRESH_MS = 30_000L
    }
}
