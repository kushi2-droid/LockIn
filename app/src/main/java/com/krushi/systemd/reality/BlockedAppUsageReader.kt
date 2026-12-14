package com.krushi.systemd.reality

import android.app.usage.UsageStatsManager
import android.content.Context
import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.permissions.PermissionChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class WindowUsageSnapshot(
    val blockedBuckets: List<BlockedUsageBucket>,
    val earliestObservedDayInWindow: LocalDate?,
    val hasUsagePermission: Boolean
)

/**
 * Reads the trailing 7-day per-app foreground time from Android's [UsageStatsManager]
 * for apps currently blocked by LockIn rules (rules.md: Waking years).
 */
class BlockedAppUsageReader(context: Context) {

    private val appContext = context.applicationContext
    private val usageStatsManager = appContext.getSystemService(UsageStatsManager::class.java)

    suspend fun readTrailingWindowUsage(
        endDate: LocalDate = LocalDate.now(),
        blockedPackages: Set<String>,
        nowEpochMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): WindowUsageSnapshot = withContext(Dispatchers.IO) {
        val hasPerm = PermissionChecker.hasUsageStatsPermission(appContext)
        if (!hasPerm || usageStatsManager == null) {
            return@withContext WindowUsageSnapshot(
                blockedBuckets = emptyList(),
                earliestObservedDayInWindow = null,
                hasUsagePermission = hasPerm
            )
        }

        val startDate = endDate.minusDays((SystemDConfig.WAKING_YEARS_WINDOW_DAYS - 1).toLong())
        val windowStartEpochMs = startDate.atStartOfDay(zoneId).toInstant().toEpochMilli()

        val statsList = runCatching {
            usageStatsManager.queryUsageStats(
                UsageStatsManager.INTERVAL_DAILY,
                windowStartEpochMs,
                nowEpochMs
            )
        }.getOrNull().orEmpty()

        val blockedTotalsByDayAndPkg = LinkedHashMap<Pair<String, LocalDate>, Long>()
        var earliestObservedDay: LocalDate? = null

        for (stat in statsList) {
            val fgMs = stat.totalTimeInForeground
            if (fgMs <= 0L) continue
            if (stat.lastTimeStamp <= windowStartEpochMs || stat.firstTimeStamp > nowEpochMs) continue

            val clampedStart = maxOf(stat.firstTimeStamp, windowStartEpochMs)
            val clampedEnd = minOf(stat.lastTimeStamp, nowEpochMs)
            val sampleMs = if (clampedEnd >= clampedStart) {
                (clampedStart + clampedEnd) / 2L
            } else {
                clampedStart
            }
            val bucketDate = Instant.ofEpochMilli(sampleMs).atZone(zoneId).toLocalDate()
            if (bucketDate.isBefore(startDate) || bucketDate.isAfter(endDate)) continue

            if (earliestObservedDay == null || bucketDate.isBefore(earliestObservedDay)) {
                earliestObservedDay = bucketDate
            }

            if (blockedPackages.contains(stat.packageName)) {
                val key = stat.packageName to bucketDate
                blockedTotalsByDayAndPkg[key] = (blockedTotalsByDayAndPkg[key] ?: 0L) + fgMs
            }
        }

        val buckets = blockedTotalsByDayAndPkg.entries.map { (key, ms) ->
            BlockedUsageBucket(
                packageName = key.first,
                bucketDate = key.second,
                totalForegroundMs = ms
            )
        }

        WindowUsageSnapshot(
            blockedBuckets = buckets,
            earliestObservedDayInWindow = earliestObservedDay,
            hasUsagePermission = true
        )
    }
}
