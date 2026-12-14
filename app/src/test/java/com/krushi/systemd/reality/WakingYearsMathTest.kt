package com.krushi.systemd.reality

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WakingYearsMathTest {

    @Test
    fun referenceValueThreeHoursThirtyMinutesGivesTenPointNineYearsAndTwentyTwoPercent() {
        val dailyMs = 3 * 3_600_000L + 30 * 60_000L
        assertEquals(10.9, WakingYearsMath.calculateWakingYears(dailyMs), 0.001)
        assertEquals("10.9", WakingYearsMath.formatWakingYearsNumber(WakingYearsMath.calculateWakingYears(dailyMs)))
        assertEquals(22, WakingYearsMath.calculateWakingSharePercent(dailyMs))
        assertEquals("at 3h 30m a day, over 50 years", WakingYearsMath.formatBasisLine(dailyMs))
    }

    @Test
    fun underSevenDaysCalculatesAverageAcrossObservedDaysOnlyAndExcludesUnblockedAndOutOfWindow() {
        val endDate = LocalDate.of(2026, 12, 14)
        val blocked = mapOf(
            "com.instagram.android" to "Instagram",
            "com.google.android.youtube" to "YouTube"
        )
        val buckets = listOf(
            // Out of window (8 days ago) -> must be ignored
            BlockedUsageBucket("com.instagram.android", endDate.minusDays(8), 4 * 3_600_000L),
            // Day -2 (Dec 12) -> earliest day -> 3 observed days total (Dec 12, 13, 14)
            BlockedUsageBucket("com.instagram.android", endDate.minusDays(2), 3 * 3_600_000L),
            // Day -1 (Dec 13) -> Instagram + unblocked app (ignored in blocked total)
            BlockedUsageBucket("com.instagram.android", endDate.minusDays(1), 2 * 3_600_000L),
            BlockedUsageBucket("com.whatsapp", endDate.minusDays(1), 5 * 3_600_000L),
            // Today (Dec 14) -> YouTube 1h
            BlockedUsageBucket("com.google.android.youtube", endDate, 1 * 3_600_000L)
        )

        val report = WakingYearsMath.buildReport(
            endDate = endDate,
            blockedAppLabels = blocked,
            blockedBuckets = buckets,
            earliestObservedDayInWindow = endDate.minusDays(2),
            focusTimeThisWeekMs = 95 * 60_000L,
            completedSessionsThisWeek = 2,
            tasksDoneThisWeek = 4,
            tasksTotalThisWeek = 5,
            proofsAcceptedThisWeek = 1,
            parentAlertsSentThisWeek = 1
        )

        // Total blocked across 3 days = 6h -> daily avg = 2h 00m/day -> (2/16)*50 = 6.25 -> 6.3 years, 13%
        assertEquals(3, report.daysBasedOn)
        assertFalse(report.hasFullSevenDays)
        assertEquals(2 * 3_600_000L, report.dailyAverageBlockedMs)
        assertEquals(6.3, report.wakingYears, 0.001)
        assertEquals(13, report.wakingSharePercent)
        assertEquals("at 2h 00m a day, over 50 years", report.basisLine)

        // Sorted descending by daily avg
        assertEquals(listOf("Instagram", "YouTube"), report.appBars.map { it.label })
        assertEquals(5 * 3_600_000L / 3L, report.appBars[0].dailyAverageMs)
        assertEquals(1 * 3_600_000L / 3L, report.appBars[1].dailyAverageMs)

        assertEquals(95 * 60_000L, report.focusTimeThisWeekMs)
        assertEquals(2, report.completedSessionsThisWeek)
        assertEquals(4, report.tasksDoneThisWeek)
        assertEquals(5, report.tasksTotalThisWeek)
        assertEquals(1, report.proofsAcceptedThisWeek)
        assertEquals(1, report.parentAlertsSentThisWeek)
    }

    @Test
    fun zeroUsageReportHandlesEmptyDataSafely() {
        val report = WakingYearsMath.buildReport(
            endDate = LocalDate.of(2026, 12, 14),
            blockedAppLabels = emptyMap(),
            blockedBuckets = emptyList(),
            earliestObservedDayInWindow = null,
            focusTimeThisWeekMs = 0L,
            completedSessionsThisWeek = 0,
            tasksDoneThisWeek = 0,
            proofsAcceptedThisWeek = 0,
            parentAlertsSentThisWeek = 0
        )

        assertEquals(0, report.daysBasedOn)
        assertFalse(report.hasFullSevenDays)
        assertEquals(0L, report.dailyAverageBlockedMs)
        assertEquals(0.0, report.wakingYears, 0.001)
        assertEquals(0, report.wakingSharePercent)
        assertTrue(report.appBars.isEmpty())
    }
}
