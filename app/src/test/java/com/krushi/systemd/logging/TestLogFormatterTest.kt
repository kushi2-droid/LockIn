package com.krushi.systemd.logging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class TestLogFormatterTest {

    @Test
    fun buildsAndParsesDailyLogFilenames() {
        val date = LocalDate.of(2026, 12, 14)
        assertEquals("lockin_log_2026-12-14.txt", TestLogFormatter.buildFileName(date, 1))
        assertEquals("lockin_log_2026-12-14_2.txt", TestLogFormatter.buildFileName(date, 2))

        assertEquals(date to 1, TestLogFormatter.parseLogFileDateAndPart("lockin_log_2026-12-14.txt"))
        assertEquals(date to 3, TestLogFormatter.parseLogFileDateAndPart("lockin_log_2026-12-14_3.txt"))
        assertNull(TestLogFormatter.parseLogFileDateAndPart("other.txt"))
    }

    @Test
    fun retentionKeepsSevenDaysIncludingTodayAndExpiresOlderFiles() {
        val today = LocalDate.of(2026, 12, 14)
        assertFalse(TestLogFormatter.isExpiredForRetention(today, today, keepDays = 7))
        assertFalse(TestLogFormatter.isExpiredForRetention(today.minusDays(6), today, keepDays = 7))
        assertTrue(TestLogFormatter.isExpiredForRetention(today.minusDays(7), today, keepDays = 7))
    }

    @Test
    fun formatsChangeOnlyLogLinesAndSanitizesDelimiters() {
        val line = TestLogFormatter.formatLine(
            epochMs = 1_700_000_000_000L,
            event = "ENTRY",
            packageName = "com.instagram.android",
            className = "com.instagram.main\nMain",
            lockShown = true,
            reason = "focus_locked|normal",
            zoneId = ZoneId.of("UTC")
        )
        assertTrue(line.contains("| ENTRY | pkg=com.instagram.android | cls=com.instagram.main Main | lock=true | reason=focus_locked/normal"))
        assertFalse(line.contains('\n'))
    }
}
