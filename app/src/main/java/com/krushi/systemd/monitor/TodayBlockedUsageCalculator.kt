package com.krushi.systemd.monitor

import android.app.KeyguardManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.PowerManager
import com.krushi.systemd.apps.AlwaysAllowedApps
import com.krushi.systemd.apps.InstalledAppsProvider
import com.krushi.systemd.data.local.entity.AppRuleEntity
import com.krushi.systemd.data.model.RuleEngine
import com.krushi.systemd.data.model.RuleMode
import com.krushi.systemd.permissions.PermissionChecker
import java.time.LocalDate
import java.time.ZoneId

enum class DailyUsageEventType {
    ACTIVITY_RESUMED,
    ACTIVITY_PAUSED,
    ACTIVITY_STOPPED,
    SCREEN_NON_INTERACTIVE,
    KEYGUARD_SHOWN,
    DEVICE_SHUTDOWN,
    DEVICE_STARTUP
}

data class DailyUsageEventRecord(
    val packageName: String? = null,
    val className: String? = null,
    val type: DailyUsageEventType,
    val timestampMs: Long
)

/**
 * Computes how many milliseconds today (`[todayStartEpochMs, nowEpochMs]`) have been spent
 * in foreground across apps currently blocked by LockIn rules.
 */
object TodayBlockedUsageCalculator {

    private fun sortPriority(type: DailyUsageEventType): Int = when (type) {
        DailyUsageEventType.DEVICE_SHUTDOWN,
        DailyUsageEventType.SCREEN_NON_INTERACTIVE,
        DailyUsageEventType.KEYGUARD_SHOWN,
        DailyUsageEventType.DEVICE_STARTUP,
        DailyUsageEventType.ACTIVITY_PAUSED,
        DailyUsageEventType.ACTIVITY_STOPPED -> 0
        DailyUsageEventType.ACTIVITY_RESUMED -> 1
    }

    fun computeBlockedUsageMsToday(
        events: List<DailyUsageEventRecord>,
        todayStartEpochMs: Long,
        nowEpochMs: Long,
        isScreenInteractiveAndUnlocked: Boolean,
        isPackageBlocked: (String) -> Boolean
    ): Long {
        if (nowEpochMs <= todayStartEpochMs) return 0L

        val sorted = if (events.size > 1) {
            events.sortedWith(
                compareBy<DailyUsageEventRecord> { it.timestampMs }
                    .thenBy { sortPriority(it.type) }
            )
        } else {
            events
        }

        var totalBlockedMs = 0L
        var activePackage: String? = null
        val activeClasses = LinkedHashSet<String>()
        var activeStartMs: Long? = null

        fun closeActiveInterval(endMs: Long) {
            val pkg = activePackage ?: return
            val start = activeStartMs ?: return
            val clampedStart = maxOf(start, todayStartEpochMs)
            val clampedEnd = minOf(endMs, nowEpochMs)
            if (clampedEnd > clampedStart && isPackageBlocked(pkg)) {
                totalBlockedMs += (clampedEnd - clampedStart)
            }
        }

        for (event in sorted) {
            if (event.timestampMs > nowEpochMs) continue
            val eventTime = event.timestampMs

            when (event.type) {
                DailyUsageEventType.ACTIVITY_RESUMED -> {
                    val pkg = event.packageName ?: continue
                    val cls = event.className ?: ""
                    if (activePackage == null) {
                        activePackage = pkg
                        activeClasses.clear()
                        activeClasses.add(cls)
                        activeStartMs = eventTime
                    } else if (activePackage != pkg) {
                        closeActiveInterval(eventTime)
                        activePackage = pkg
                        activeClasses.clear()
                        activeClasses.add(cls)
                        activeStartMs = eventTime
                    } else {
                        // Same package switching activities keeps the foreground interval continuous.
                        activeClasses.add(cls)
                    }
                }

                DailyUsageEventType.ACTIVITY_PAUSED,
                DailyUsageEventType.ACTIVITY_STOPPED -> {
                    val pkg = event.packageName ?: continue
                    if (activePackage == pkg) {
                        val cls = event.className
                        if (cls == null) {
                            closeActiveInterval(eventTime)
                            activePackage = null
                            activeClasses.clear()
                            activeStartMs = null
                        } else {
                            activeClasses.remove(cls)
                            if (activeClasses.isEmpty()) {
                                closeActiveInterval(eventTime)
                                activePackage = null
                                activeStartMs = null
                            }
                        }
                    }
                }

                DailyUsageEventType.SCREEN_NON_INTERACTIVE,
                DailyUsageEventType.KEYGUARD_SHOWN,
                DailyUsageEventType.DEVICE_SHUTDOWN,
                DailyUsageEventType.DEVICE_STARTUP -> {
                    closeActiveInterval(eventTime)
                    activePackage = null
                    activeClasses.clear()
                    activeStartMs = null
                }
            }
        }

        if (activePackage != null && isScreenInteractiveAndUnlocked) {
            closeActiveInterval(nowEpochMs)
        }

        return totalBlockedMs
    }
}

object TodayBlockedUsageReader {

    private const val PRE_MIDNIGHT_LOOKBACK_MS = 12L * 60L * 60L * 1000L

    fun readTodayBlockedUsageMs(
        context: Context,
        appsProvider: InstalledAppsProvider,
        ruleMode: RuleMode,
        rulesByPackage: Map<String, AppRuleEntity>,
        nowEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long? {
        if (!PermissionChecker.hasUsageStatsPermission(context)) return null
        val usm = context.getSystemService(UsageStatsManager::class.java) ?: return null

        val todayStartEpochMs = LocalDate.now(zoneId).atStartOfDay(zoneId).toInstant().toEpochMilli()
        if (nowEpochMs <= todayStartEpochMs) return 0L
        val queryStartEpochMs = (todayStartEpochMs - PRE_MIDNIGHT_LOOKBACK_MS).coerceAtLeast(0L)

        val events = ArrayList<DailyUsageEventRecord>()
        runCatching {
            val usageEvents = usm.queryEvents(queryStartEpochMs, nowEpochMs)
            val event = UsageEvents.Event()
            while (usageEvents.hasNextEvent()) {
                usageEvents.getNextEvent(event)
                val mappedType = when (event.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> DailyUsageEventType.ACTIVITY_RESUMED
                    UsageEvents.Event.ACTIVITY_PAUSED -> DailyUsageEventType.ACTIVITY_PAUSED
                    UsageEvents.Event.ACTIVITY_STOPPED -> DailyUsageEventType.ACTIVITY_STOPPED
                    UsageEvents.Event.SCREEN_NON_INTERACTIVE -> DailyUsageEventType.SCREEN_NON_INTERACTIVE
                    UsageEvents.Event.KEYGUARD_SHOWN -> DailyUsageEventType.KEYGUARD_SHOWN
                    UsageEvents.Event.DEVICE_SHUTDOWN -> DailyUsageEventType.DEVICE_SHUTDOWN
                    UsageEvents.Event.DEVICE_STARTUP -> DailyUsageEventType.DEVICE_STARTUP
                    else -> null
                } ?: continue

                events.add(
                    DailyUsageEventRecord(
                        packageName = event.packageName,
                        className = event.className,
                        type = mappedType,
                        timestampMs = event.timeStamp
                    )
                )
            }
        }.getOrElse { return null }

        val powerManager = context.getSystemService(PowerManager::class.java)
        val keyguardManager = context.getSystemService(KeyguardManager::class.java)
        val isInteractiveAndUnlocked =
            (powerManager?.isInteractive != false) && (keyguardManager?.isKeyguardLocked != true)

        val alwaysAllowed = AlwaysAllowedApps.resolvePermanent(context)
        val launcherCache = HashMap<String, Boolean>()
        val blockedCache = HashMap<String, Boolean>()

        return TodayBlockedUsageCalculator.computeBlockedUsageMsToday(
            events = events,
            todayStartEpochMs = todayStartEpochMs,
            nowEpochMs = nowEpochMs,
            isScreenInteractiveAndUnlocked = isInteractiveAndUnlocked,
            isPackageBlocked = { pkg ->
                blockedCache.getOrPut(pkg) {
                    if (alwaysAllowed.contains(pkg)) {
                        false
                    } else {
                        val hasLauncher = launcherCache.getOrPut(pkg) {
                            appsProvider.hasLauncherIcon(pkg)
                        }
                        RuleEngine.isAppBlocked(
                            packageName = pkg,
                            mode = ruleMode,
                            rule = rulesByPackage[pkg],
                            alwaysAllowedPackages = alwaysAllowed,
                            hasLauncherIcon = hasLauncher
                        )
                    }
                }
            }
        )
    }
}
