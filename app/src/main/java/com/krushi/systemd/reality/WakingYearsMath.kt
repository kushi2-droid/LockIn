package com.krushi.systemd.reality

import com.krushi.systemd.config.SystemDConfig
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

data class BlockedUsageBucket(
    val packageName: String,
    val bucketDate: LocalDate,
    val totalForegroundMs: Long
)

data class AppDailyAverageUsage(
    val packageName: String,
    val label: String,
    val totalMsInWindow: Long,
    val dailyAverageMs: Long
)

data class RealityReportData(
    val dateRangeLabel: String,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val daysBasedOn: Int,
    val hasFullSevenDays: Boolean,
    val dailyAverageBlockedMs: Long,
    val wakingYears: Double,
    val wakingSharePercent: Int,
    val basisLine: String,
    val appBars: List<AppDailyAverageUsage>,
    val focusTimeThisWeekMs: Long,
    val completedSessionsThisWeek: Int,
    val tasksDoneThisWeek: Int,
    val tasksTotalThisWeek: Int = tasksDoneThisWeek,
    val proofsAcceptedThisWeek: Int,
    val parentAlertsSentThisWeek: Int
)

/**
 * Pure calculator for the Waking Years projection and 7-day Time Report (rules.md).
 * Reference check value: 3h 30m a day gives 10.9 years and 22%.
 */
object WakingYearsMath {

    private val RANGE_SHORT_FMT = DateTimeFormatter.ofPattern("MMM d", Locale.US)
    private val RANGE_FULL_FMT = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

    fun calculateWakingYears(dailyAverageMs: Long): Double {
        if (dailyAverageMs <= 0L) return 0.0
        val dailyHours = dailyAverageMs.toDouble() / 3_600_000.0
        val years = (dailyHours / SystemDConfig.WAKING_HOURS_PER_DAY) * SystemDConfig.WAKING_LIFE_PROJECTION_YEARS
        return BigDecimal.valueOf(years).setScale(1, RoundingMode.HALF_UP).toDouble()
    }

    fun calculateWakingSharePercent(dailyAverageMs: Long): Int {
        if (dailyAverageMs <= 0L) return 0
        val dailyHours = dailyAverageMs.toDouble() / 3_600_000.0
        val pct = (dailyHours / SystemDConfig.WAKING_HOURS_PER_DAY) * 100.0
        return BigDecimal.valueOf(pct).setScale(0, RoundingMode.HALF_UP).toInt().coerceIn(0, 100)
    }

    fun formatWakingYearsNumber(years: Double): String =
        String.format(Locale.US, "%.1f", years)

    fun formatHoursMinutes(durationMs: Long): String {
        if (durationMs <= 0L) return "0m"
        val totalMinutes = durationMs / 60_000L
        if (totalMinutes <= 0L) return "< 1m"
        val hours = totalMinutes / 60L
        val mins = totalMinutes % 60L
        return when {
            hours == 0L -> "${mins}m"
            mins == 0L -> "${hours}h 00m"
            else -> "${hours}h ${mins}m"
        }
    }

    fun formatBasisLine(dailyAverageMs: Long): String =
        "at ${formatHoursMinutes(dailyAverageMs)} a day, over ${SystemDConfig.WAKING_LIFE_PROJECTION_YEARS.toInt()} years"

    fun formatDateRange(startDate: LocalDate, endDate: LocalDate): String =
        "${RANGE_SHORT_FMT.format(startDate)} – ${RANGE_FULL_FMT.format(endDate)}"

    fun buildReport(
        endDate: LocalDate,
        windowDays: Int = SystemDConfig.WAKING_YEARS_WINDOW_DAYS,
        blockedAppLabels: Map<String, String>,
        blockedBuckets: List<BlockedUsageBucket>,
        earliestObservedDayInWindow: LocalDate?,
        focusTimeThisWeekMs: Long,
        completedSessionsThisWeek: Int,
        tasksDoneThisWeek: Int,
        tasksTotalThisWeek: Int = tasksDoneThisWeek,
        proofsAcceptedThisWeek: Int,
        parentAlertsSentThisWeek: Int
    ): RealityReportData {
        val safeWindow = windowDays.coerceAtLeast(1)
        val startDate = endDate.minusDays((safeWindow - 1).toLong())

        val validBlockedTotals = LinkedHashMap<String, Long>()
        var earliestBlockedDay: LocalDate? = null
        for (bucket in blockedBuckets) {
            if (bucket.bucketDate.isBefore(startDate) || bucket.bucketDate.isAfter(endDate)) continue
            if (!blockedAppLabels.containsKey(bucket.packageName)) continue
            if (bucket.totalForegroundMs <= 0L) continue
            validBlockedTotals[bucket.packageName] =
                (validBlockedTotals[bucket.packageName] ?: 0L) + bucket.totalForegroundMs
            if (earliestBlockedDay == null || bucket.bucketDate.isBefore(earliestBlockedDay)) {
                earliestBlockedDay = bucket.bucketDate
            }
        }

        val effectiveEarliest = listOfNotNull(earliestObservedDayInWindow, earliestBlockedDay)
            .filter { !it.isBefore(startDate) && !it.isAfter(endDate) }
            .minOrNull()

        val daysBasedOn = if (effectiveEarliest == null) {
            0
        } else {
            (ChronoUnit.DAYS.between(effectiveEarliest, endDate).toInt() + 1).coerceIn(1, safeWindow)
        }
        val divisorDays = daysBasedOn.coerceAtLeast(1)

        val appBars = validBlockedTotals.entries
            .map { (pkg, totalMs) ->
                AppDailyAverageUsage(
                    packageName = pkg,
                    label = blockedAppLabels[pkg] ?: pkg,
                    totalMsInWindow = totalMs,
                    dailyAverageMs = totalMs / divisorDays
                )
            }
            .sortedByDescending { it.dailyAverageMs }

        val totalBlockedMs = validBlockedTotals.values.sum()
        val dailyAverageMs = if (daysBasedOn > 0) totalBlockedMs / daysBasedOn else 0L

        return RealityReportData(
            dateRangeLabel = formatDateRange(startDate, endDate),
            startDate = startDate,
            endDate = endDate,
            daysBasedOn = daysBasedOn,
            hasFullSevenDays = daysBasedOn >= safeWindow,
            dailyAverageBlockedMs = dailyAverageMs,
            wakingYears = calculateWakingYears(dailyAverageMs),
            wakingSharePercent = calculateWakingSharePercent(dailyAverageMs),
            basisLine = formatBasisLine(dailyAverageMs),
            appBars = appBars,
            focusTimeThisWeekMs = focusTimeThisWeekMs.coerceAtLeast(0L),
            completedSessionsThisWeek = completedSessionsThisWeek.coerceAtLeast(0),
            tasksDoneThisWeek = tasksDoneThisWeek.coerceAtLeast(0),
            tasksTotalThisWeek = maxOf(tasksTotalThisWeek, tasksDoneThisWeek).coerceAtLeast(0),
            proofsAcceptedThisWeek = proofsAcceptedThisWeek.coerceAtLeast(0),
            parentAlertsSentThisWeek = parentAlertsSentThisWeek.coerceAtLeast(0)
        )
    }
}
