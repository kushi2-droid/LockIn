package com.krushi.systemd.logging

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class MonitorStateKey(
    val packageName: String?,
    val className: String?,
    val lockShown: Boolean,
    val reason: String
)

/**
 * Pure formatting and 7-day rotation rules for debug-only test logs.
 * Never formats PINs, phone numbers, task titles, or OCR/screen text.
 */
object TestLogFormatter {

    private val TIME_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("HH:mm:ss.SSS", Locale.US)

    private val LOG_FILE_DATE_REGEX =
        Regex("^lockin_log_(\\d{4}-\\d{2}-\\d{2})(?:_(\\d+))?\\.txt$")

    fun buildFileName(date: LocalDate, partIndex: Int): String =
        if (partIndex <= 1) {
            "lockin_log_$date.txt"
        } else {
            "lockin_log_${date}_$partIndex.txt"
        }

    fun parseLogFileDateAndPart(displayName: String): Pair<LocalDate, Int>? {
        val match = LOG_FILE_DATE_REGEX.matchEntire(displayName) ?: return null
        val date = runCatching { LocalDate.parse(match.groupValues[1]) }.getOrNull() ?: return null
        val part = match.groupValues.getOrNull(2)?.toIntOrNull() ?: 1
        return date to part
    }

    fun isExpiredForRetention(
        fileDate: LocalDate,
        todayDate: LocalDate,
        keepDays: Long
    ): Boolean {
        val cutoff = todayDate.minusDays((keepDays - 1L).coerceAtLeast(0L))
        return fileDate.isBefore(cutoff)
    }

    fun formatLine(
        epochMs: Long,
        event: String,
        packageName: String? = null,
        className: String? = null,
        lockShown: Boolean? = null,
        reason: String? = null,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String {
        val timeText = TIME_FORMATTER.format(Instant.ofEpochMilli(epochMs).atZone(zoneId))
        val cleanPkg = sanitizeToken(packageName)
        val cleanCls = sanitizeToken(className)
        val cleanReason = sanitizeToken(reason)
        return buildString {
            append(timeText)
            append(" | ")
            append(event)
            if (packageName != null || className != null) {
                append(" | pkg=").append(cleanPkg)
                append(" | cls=").append(cleanCls)
            }
            if (lockShown != null) {
                append(" | lock=").append(lockShown)
            }
            if (!reason.isNullOrBlank()) {
                append(" | reason=").append(cleanReason)
            }
        }
    }

    private fun sanitizeToken(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return "none"
        return trimmed
            .replace('\n', ' ')
            .replace('\r', ' ')
            .replace('|', '/')
            .take(120)
    }
}
