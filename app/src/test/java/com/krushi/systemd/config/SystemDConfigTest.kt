package com.krushi.systemd.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemDConfigTest {

    @Test
    fun normalSessionPresetsAndBreakBudgetMatchRules() {
        assertEquals(listOf(25, 45, 60, 90), SystemDConfig.SESSION_PRESETS_MINUTES)
        assertEquals(25 * 60_000L, SystemDConfig.sessionDurationMs(25, demoMode = false))
        assertEquals(45 * 60_000L, SystemDConfig.sessionDurationMs(45, demoMode = false))
        assertEquals(60 * 60_000L, SystemDConfig.sessionDurationMs(60, demoMode = false))
        assertEquals(90 * 60_000L, SystemDConfig.sessionDurationMs(90, demoMode = false))

        assertEquals(5 * 60_000L, SystemDConfig.maxTotalBreakMs(25 * 60_000L))
        assertEquals(9 * 60_000L, SystemDConfig.maxTotalBreakMs(45 * 60_000L))
        assertEquals(12 * 60_000L, SystemDConfig.maxTotalBreakMs(60 * 60_000L))
        assertEquals(18 * 60_000L, SystemDConfig.maxTotalBreakMs(90 * 60_000L))
    }

    @Test
    fun demoModeTimingsMatchRules() {
        assertEquals(15_000L, SystemDConfig.sessionDurationMs(25, demoMode = true))
        assertEquals(60_000L, SystemDConfig.sessionDurationMs(45, demoMode = true))
        assertEquals(60_000L, SystemDConfig.sessionDurationMs(60, demoMode = true))
        assertEquals(60_000L, SystemDConfig.sessionDurationMs(90, demoMode = true))

        assertEquals(20_000L, SystemDConfig.DEMO_DAILY_LIMIT_MS)
        assertEquals(8_000L, SystemDConfig.overtimeWarningThresholdMs(demoMode = true))
        assertEquals(20_000L, SystemDConfig.parentSmsThresholdMs(demoMode = true))
    }

    @Test
    fun earlyProofRulesAllowOnlySessionsLongerThan25Minutes() {
        assertFalse(SystemDConfig.allowsEarlyProofUnlock(25))
        assertNull(SystemDConfig.earlyProofFocusThresholdMs(25, demoMode = false))
        assertNull(SystemDConfig.earlyProofFocusThresholdMs(25, demoMode = true))

        assertTrue(SystemDConfig.allowsEarlyProofUnlock(45))
        assertEquals(25 * 60_000L, SystemDConfig.earlyProofFocusThresholdMs(45, demoMode = false))
        assertEquals(5_000L, SystemDConfig.earlyProofFocusThresholdMs(45, demoMode = true))
    }

    @Test
    fun overtimeAndEmergencyThresholdsMatchRules() {
        assertEquals(8 * 60_000L, SystemDConfig.overtimeWarningThresholdMs(demoMode = false))
        assertEquals(5_000L, SystemDConfig.OVERTIME_WARNING_FLASH_MS)
        assertEquals(10 * 60_000L, SystemDConfig.parentSmsThresholdMs(demoMode = false))
        assertEquals(10_000L, SystemDConfig.EMERGENCY_EXIT_HOLD_MS)
        assertEquals(5 * 60_000L, SystemDConfig.EMERGENCY_EXIT_UNLOCK_MS)
        assertEquals(5 * 60_000L, SystemDConfig.EMERGENCY_EXIT_COOLDOWN_MS)
        assertEquals(1_500L, SystemDConfig.PROOF_VERIFIED_BANNER_MS)
        assertTrue(SystemDConfig.isDemoBuildEnabled)
        assertTrue(SystemDConfig.isDebugLogEnabled)
        assertTrue(SystemDConfig.effectiveDemoMode(true))
        assertFalse(SystemDConfig.effectiveDemoMode(false))

        assertEquals(listOf(10, 15, 20), SystemDConfig.PAUSE_LIMIT_PRESETS_MINUTES)
        assertEquals(15, SystemDConfig.DEFAULT_PAUSE_LIMIT_MINUTES)
        assertEquals(2 * 60_000L, SystemDConfig.pauseWarningBeforeEndMs(demoMode = false))
        assertEquals(5_000L, SystemDConfig.pauseWarningBeforeEndMs(demoMode = true))
        assertEquals(10 * 60_000L, SystemDConfig.pauseLimitThresholdMs(10, demoMode = false))
        assertEquals(10_000L, SystemDConfig.pauseLimitThresholdMs(20, demoMode = true))
        assertEquals(2L * 1024L * 1024L, SystemDConfig.TEST_LOG_MAX_BYTES)
        assertEquals(7L, SystemDConfig.TEST_LOG_RETENTION_DAYS)
    }
}
