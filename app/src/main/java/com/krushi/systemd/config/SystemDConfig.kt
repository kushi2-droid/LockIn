package com.krushi.systemd.config

import com.krushi.systemd.BuildConfig
import kotlin.math.floor

/**
 * Single source of truth for all LockIn time values, thresholds, and demo-mode overrides.
 */
object SystemDConfig {
    const val MIN_SESSION_MINUTES = 25
    val SESSION_PRESETS_MINUTES = listOf(25, 45, 60, 90)
    const val MAX_BREAK_RATIO = 0.20

    // Normal mode durations (milliseconds)
    const val EARLY_PROOF_FOCUS_THRESHOLD_MS = 25 * 60_000L
    const val EMERGENCY_EXIT_HOLD_MS = 10_000L
    const val EMERGENCY_EXIT_UNLOCK_MS = 5 * 60_000L
    const val EMERGENCY_EXIT_COOLDOWN_MS = 5 * 60_000L

    const val OVERTIME_WARNING_MS = 8 * 60_000L
    const val OVERTIME_WARNING_FLASH_MS = 5_000L
    const val PARENT_SMS_TRIGGER_MS = 10 * 60_000L
    const val PARENT_SMS_COOLDOWN_MS = 24 * 60 * 60_000L
    const val SMS_SENDING_TIMEOUT_MS = 30_000L
    const val SMS_RETRY_COOLDOWN_MS = 60_000L

    val isDemoBuildEnabled: Boolean
        get() = BuildConfig.DEBUG

    val isDebugLogEnabled: Boolean
        get() = BuildConfig.DEBUG

    fun effectiveDemoMode(savedDemoMode: Boolean): Boolean =
        isDemoBuildEnabled && savedDemoMode

    const val TEST_LOG_MAX_BYTES = 2L * 1024L * 1024L
    const val TEST_LOG_RETENTION_DAYS = 7L

    val PAUSE_LIMIT_PRESETS_MINUTES = listOf(10, 15, 20)
    const val DEFAULT_PAUSE_LIMIT_MINUTES = 15
    const val PAUSE_WARNING_BEFORE_END_MS = 2 * 60_000L
    const val DEMO_PAUSE_LIMIT_MS = 10_000L
    const val DEMO_PAUSE_WARNING_BEFORE_END_MS = 5_000L

    const val OCR_MIN_WORDS = 15
    const val OCR_KEYWORD_CHECK_ENABLED = true
    const val PROOF_MAX_PERCEPTUAL_DISTANCE = 8
    const val PROOF_MAX_PDF_PAGES_FOR_OCR = 3

    const val PROOF_VERIFIED_BANNER_MS = 1_500L
    const val MONITOR_POLL_INTERVAL_MS = 75L
    const val SYSTEM_USAGE_RECONCILE_INTERVAL_MS = 15_000L
    const val USAGE_SAVE_INTERVAL_MS = 2_000L
    const val OVERTIME_SAVE_INTERVAL_MS = 3_000L

    // Demo mode durations (milliseconds)
    const val DEMO_TAP_COUNT = 5
    const val DEMO_SHORT_PRESET_MS = 15_000L
    const val DEMO_LONG_PRESET_MS = 60_000L
    const val DEMO_BREAK_MIN_MS = 1_000L
    const val DEMO_EARLY_PROOF_THRESHOLD_MS = 5_000L
    const val DEMO_DAILY_LIMIT_MS = 20_000L
    const val DEMO_OVERTIME_WARNING_MS = 8_000L
    const val DEMO_PARENT_SMS_TRIGGER_MS = 20_000L

    // Waking-years metric constants
    const val WAKING_HOURS_PER_DAY = 16.0
    const val WAKING_LIFE_PROJECTION_YEARS = 50.0
    const val WAKING_YEARS_WINDOW_DAYS = 7

    fun sessionDurationMs(presetMinutes: Int, demoMode: Boolean): Long {
        require(presetMinutes >= MIN_SESSION_MINUTES) {
            "Focus session minimum is $MIN_SESSION_MINUTES minutes."
        }
        return if (demoMode) {
            if (presetMinutes == MIN_SESSION_MINUTES) DEMO_SHORT_PRESET_MS else DEMO_LONG_PRESET_MS
        } else {
            presetMinutes * 60_000L
        }
    }

    fun maxTotalBreakMs(sessionDurationMs: Long): Long {
        require(sessionDurationMs > 0L)
        return floor(sessionDurationMs * MAX_BREAK_RATIO).toLong()
    }

    fun maxTotalBreakMinutes(presetMinutes: Int): Int {
        require(presetMinutes >= MIN_SESSION_MINUTES)
        return floor(presetMinutes * MAX_BREAK_RATIO).toInt()
    }

    fun breakDurationMs(
        presetMinutes: Int,
        breakCount: Int,
        breakMinutesEach: Int,
        demoMode: Boolean
    ): Long {
        if (breakCount <= 0 || breakMinutesEach <= 0) return 0L
        val maxTotalMins = maxTotalBreakMinutes(presetMinutes)
        require(breakCount * breakMinutesEach <= maxTotalMins) {
            "Total break time cannot exceed $maxTotalMins minutes for a $presetMinutes-minute session."
        }
        if (!demoMode) {
            return breakMinutesEach * 60_000L
        }
        val demoSessionMs = sessionDurationMs(presetMinutes, demoMode = true)
        val normalSessionMs = sessionDurationMs(presetMinutes, demoMode = false)
        val demoMaxPerBreak = maxTotalBreakMs(demoSessionMs) / breakCount
        val proportional = (breakMinutesEach * 60_000L * demoSessionMs) / normalSessionMs
        return proportional.coerceIn(DEMO_BREAK_MIN_MS, demoMaxPerBreak.coerceAtLeast(DEMO_BREAK_MIN_MS))
    }

    fun allowsEarlyProofUnlock(presetMinutes: Int): Boolean = presetMinutes > MIN_SESSION_MINUTES

    fun earlyProofFocusThresholdMs(presetMinutes: Int, demoMode: Boolean): Long? {
        if (!allowsEarlyProofUnlock(presetMinutes)) return null
        return if (demoMode) DEMO_EARLY_PROOF_THRESHOLD_MS else EARLY_PROOF_FOCUS_THRESHOLD_MS
    }

    fun overtimeWarningThresholdMs(demoMode: Boolean): Long =
        if (demoMode) DEMO_OVERTIME_WARNING_MS else OVERTIME_WARNING_MS

    fun parentSmsThresholdMs(demoMode: Boolean): Long =
        if (demoMode) DEMO_PARENT_SMS_TRIGGER_MS else PARENT_SMS_TRIGGER_MS

    fun dailyLimitThresholdMs(dailyLimitMinutes: Int, demoMode: Boolean): Long {
        if (dailyLimitMinutes <= 0) return 0L
        return if (demoMode) DEMO_DAILY_LIMIT_MS else dailyLimitMinutes * 60_000L
    }

    fun pauseLimitThresholdMs(pauseLimitMinutes: Int, demoMode: Boolean): Long {
        if (demoMode) return DEMO_PAUSE_LIMIT_MS
        val sanitized = pauseLimitMinutes.coerceAtLeast(PAUSE_LIMIT_PRESETS_MINUTES.first())
        return sanitized * 60_000L
    }

    fun pauseWarningBeforeEndMs(demoMode: Boolean): Long =
        if (demoMode) DEMO_PAUSE_WARNING_BEFORE_END_MS else PAUSE_WARNING_BEFORE_END_MS
}
