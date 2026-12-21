package com.krushi.systemd.monitor

import org.junit.Assert.assertEquals
import org.junit.Test

class TodayBlockedUsageCalculatorTest {

    @Test
    fun sumsPriorDaytimeBlockedSessionsAndActivitySwitchesIgnoringUnblockedApps() {
        val midnight = 1_000_000L
        val now = midnight + 600_000L // +10 minutes into today
        val blocked = setOf("com.google.android.youtube", "com.instagram.android")

        val events = listOf(
            // Earlier 3 minutes of YouTube (with internal Home -> Watch activity transition)
            DailyUsageEventRecord(
                packageName = "com.google.android.youtube",
                className = "HomeActivity",
                type = DailyUsageEventType.ACTIVITY_RESUMED,
                timestampMs = midnight + 60_000L
            ),
            DailyUsageEventRecord(
                packageName = "com.google.android.youtube",
                className = "WatchActivity",
                type = DailyUsageEventType.ACTIVITY_RESUMED,
                timestampMs = midnight + 62_000L
            ),
            DailyUsageEventRecord(
                packageName = "com.google.android.youtube",
                className = "HomeActivity",
                type = DailyUsageEventType.ACTIVITY_PAUSED,
                timestampMs = midnight + 62_005L
            ),
            DailyUsageEventRecord(
                packageName = "com.android.chrome",
                className = "ChromeTabbedActivity",
                type = DailyUsageEventType.ACTIVITY_RESUMED,
                timestampMs = midnight + 240_000L
            ),
            // Chrome for 2 minutes (unblocked) -> screen turned off while Instagram was open for 1.5m
            DailyUsageEventRecord(
                packageName = "com.instagram.android",
                className = "MainActivity",
                type = DailyUsageEventType.ACTIVITY_RESUMED,
                timestampMs = midnight + 360_000L
            ),
            DailyUsageEventRecord(
                type = DailyUsageEventType.SCREEN_NON_INTERACTIVE,
                timestampMs = midnight + 450_000L
            ),
            // Recently reopened YouTube for 2 seconds right up to now
            DailyUsageEventRecord(
                packageName = "com.google.android.youtube",
                className = "HomeActivity",
                type = DailyUsageEventType.ACTIVITY_RESUMED,
                timestampMs = now - 2_000L
            )
        )

        val totalMs = TodayBlockedUsageCalculator.computeBlockedUsageMsToday(
            events = events,
            todayStartEpochMs = midnight,
            nowEpochMs = now,
            isScreenInteractiveAndUnlocked = true,
            isPackageBlocked = { it in blocked }
        )

        // 180s (YouTube) + 90s (Instagram) + 2s (currently open YouTube) = 272s
        assertEquals(272_000L, totalMs)
    }

    @Test
    fun clampsPreMidnightSessionToMidnightAndStopsTrailingAttributionWhenLocked() {
        val midnight = 1_000_000L
        val now = midnight + 120_000L
        val events = listOf(
            // Started 5 minutes BEFORE midnight and ended 45s AFTER midnight
            DailyUsageEventRecord(
                packageName = "com.google.android.youtube",
                className = "WatchActivity",
                type = DailyUsageEventType.ACTIVITY_RESUMED,
                timestampMs = midnight - 300_000L
            ),
            DailyUsageEventRecord(
                packageName = "com.google.android.youtube",
                className = "WatchActivity",
                type = DailyUsageEventType.ACTIVITY_PAUSED,
                timestampMs = midnight + 45_000L
            ),
            // Reopened at +90s, but screen is currently locked/non-interactive at `now`
            DailyUsageEventRecord(
                packageName = "com.google.android.youtube",
                className = "HomeActivity",
                type = DailyUsageEventType.ACTIVITY_RESUMED,
                timestampMs = midnight + 90_000L
            )
        )

        val lockedTotal = TodayBlockedUsageCalculator.computeBlockedUsageMsToday(
            events = events,
            todayStartEpochMs = midnight,
            nowEpochMs = now,
            isScreenInteractiveAndUnlocked = false,
            isPackageBlocked = { it == "com.google.android.youtube" }
        )
        assertEquals(45_000L, lockedTotal)

        val activeTotal = TodayBlockedUsageCalculator.computeBlockedUsageMsToday(
            events = events,
            todayStartEpochMs = midnight,
            nowEpochMs = now,
            isScreenInteractiveAndUnlocked = true,
            isPackageBlocked = { it == "com.google.android.youtube" }
        )
        assertEquals(75_000L, activeTotal)
    }
}
