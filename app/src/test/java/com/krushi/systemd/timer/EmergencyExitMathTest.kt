package com.krushi.systemd.timer

import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.data.local.entity.TimerStateEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmergencyExitMathTest {

    @Test
    fun emergencyExitLogsStrictSessionIncompleteAndEnforcesFiveMinUnlockThenCooldown() {
        val startEpoch = 10_000_000L
        val startElapsed = 100_000L
        val strictSession = FocusSessionMath.createStartedState(
            existing = TimerStateEntity(),
            presetMinutes = 45,
            breakCount = 1,
            breakMinutesEach = 5,
            allowedStudyAppPackage = null,
            allowedStudyAppLabel = null,
            demoMode = false,
            nowEpochMs = startEpoch,
            nowElapsedMs = startElapsed,
            currentBootCount = 3,
            isStrictMode = true
        )

        val triggerEpoch = startEpoch + 12 * 60_000L
        val triggerElapsed = startElapsed + 12 * 60_000L
        val (afterExitState, incompleteLog) = EmergencyExitMath.activateEmergencyExit(
            state = strictSession,
            nowEpochMs = triggerEpoch,
            nowElapsedMs = triggerElapsed,
            currentBootCount = 3
        )

        assertFalse(afterExitState.isSessionActive)
        assertNotNull(incompleteLog)
        assertFalse(incompleteLog!!.completed)
        assertTrue(incompleteLog.endedByEmergencyExit)
        assertEquals(12 * 60_000L, incompleteLog.focusedDurationMs)

        // Unlocked for 5 minutes
        val duringUnlock = EmergencyExitMath.evaluate(
            state = afterExitState,
            nowEpochMs = triggerEpoch + 60_000L,
            nowElapsedMs = triggerElapsed + 60_000L,
            currentBootCount = 3
        )
        assertTrue(duringUnlock.isUnlocked)
        assertFalse(duringUnlock.isOnCooldown)
        assertEquals(4 * 60_000L, duringUnlock.unlockRemainingMs)

        // Locks again at +5m with 5m cooldown
        val duringCooldown = EmergencyExitMath.evaluate(
            state = afterExitState,
            nowEpochMs = triggerEpoch + SystemDConfig.EMERGENCY_EXIT_UNLOCK_MS + 60_000L,
            nowElapsedMs = triggerElapsed + SystemDConfig.EMERGENCY_EXIT_UNLOCK_MS + 60_000L,
            currentBootCount = 3
        )
        assertFalse(duringCooldown.isUnlocked)
        assertTrue(duringCooldown.isOnCooldown)
        assertFalse(duringCooldown.canActivate)
        assertEquals(4 * 60_000L, duringCooldown.cooldownRemainingMs)

        // Cannot re-activate while on cooldown
        val (blockedRetry, nullLog) = EmergencyExitMath.activateEmergencyExit(
            state = afterExitState,
            nowEpochMs = triggerEpoch + SystemDConfig.EMERGENCY_EXIT_UNLOCK_MS + 60_000L,
            nowElapsedMs = triggerElapsed + SystemDConfig.EMERGENCY_EXIT_UNLOCK_MS + 60_000L,
            currentBootCount = 3
        )
        assertEquals(afterExitState, blockedRetry)
        assertNull(nullLog)

        // Available again after 5m unlock + 5m cooldown
        val afterCooldown = EmergencyExitMath.evaluate(
            state = afterExitState,
            nowEpochMs = triggerEpoch + SystemDConfig.EMERGENCY_EXIT_UNLOCK_MS + SystemDConfig.EMERGENCY_EXIT_COOLDOWN_MS,
            nowElapsedMs = triggerElapsed + SystemDConfig.EMERGENCY_EXIT_UNLOCK_MS + SystemDConfig.EMERGENCY_EXIT_COOLDOWN_MS,
            currentBootCount = 3
        )
        assertTrue(afterCooldown.canActivate)
    }

    @Test
    fun emergencyExitOnLimitReachedWithoutFocusSessionWritesNoSessionLog() {
        val (updated, log) = EmergencyExitMath.activateEmergencyExit(
            state = TimerStateEntity(),
            nowEpochMs = 5_000_000L,
            nowElapsedMs = 50_000L,
            currentBootCount = 2
        )
        assertNull(log)
        val status = EmergencyExitMath.evaluate(updated, 5_060_000L, 110_000L, 2)
        assertTrue(status.isUnlocked)
        assertEquals(4 * 60_000L, status.unlockRemainingMs)
    }
}
