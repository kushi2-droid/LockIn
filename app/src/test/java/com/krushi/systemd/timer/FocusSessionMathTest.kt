package com.krushi.systemd.timer

import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.data.local.entity.TimerStateEntity
import com.krushi.systemd.ui.theme.LockInColors
import com.krushi.systemd.ui.theme.PillTimePeriod
import com.krushi.systemd.ui.theme.floatingPillPaletteForHour
import com.krushi.systemd.ui.theme.pillTimePeriodForHour
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusSessionMathTest {

    @Test
    fun wallClockChangeWithoutRebootDoesNotEndOrSpeedUpSession() {
        val startEpoch = 1_000_000L
        val startElapsed = 50_000L
        val state = FocusSessionMath.createStartedState(
            existing = TimerStateEntity(),
            presetMinutes = 25,
            breakCount = 0,
            breakMinutesEach = 0,
            allowedStudyAppPackage = null,
            allowedStudyAppLabel = null,
            demoMode = false,
            nowEpochMs = startEpoch,
            nowElapsedMs = startElapsed,
            currentBootCount = 5
        )

        // Advance wall clock by +2 hours while elapsedRealtime only advances 90 seconds (same boot)
        val eval = FocusSessionMath.evaluate(
            state = state,
            nowEpochMs = startEpoch + 2 * 60 * 60_000L,
            nowElapsedMs = startElapsed + 90_000L,
            currentBootCount = 5
        ) as FocusEvaluation.Running

        assertFalse(eval.snapshot.isOnBreak)
        assertEquals(25 * 60_000L - 90_000L, eval.snapshot.focusRemainingMs)
        assertEquals(90_000L, eval.snapshot.focusedElapsedMs)
    }

    @Test
    fun lateWakeLogsScheduledEndTimeInsteadOfWakeTime() {
        val startEpoch = 10_000_000L
        val startElapsed = 100_000L
        val state = FocusSessionMath.createStartedState(
            existing = TimerStateEntity(),
            presetMinutes = 25,
            breakCount = 0,
            breakMinutesEach = 0,
            allowedStudyAppPackage = null,
            allowedStudyAppLabel = null,
            demoMode = false,
            nowEpochMs = startEpoch,
            nowElapsedMs = startElapsed,
            currentBootCount = 3
        )
        val scheduledEnd = startEpoch + 25 * 60_000L

        // Phone sleeps 7 minutes past scheduled end
        val eval = FocusSessionMath.evaluate(
            state = state,
            nowEpochMs = scheduledEnd + 7 * 60_000L,
            nowElapsedMs = startElapsed + 32 * 60_000L,
            currentBootCount = 3
        ) as FocusEvaluation.Completed

        assertEquals(startEpoch, eval.startedAtEpochMs)
        assertEquals(scheduledEnd, eval.scheduledEndEpochMs)
        assertEquals(25 * 60_000L, eval.focusedDurationMs)
    }

    @Test
    fun breakAutoResumesAndLateWakePastBreakUsesScheduledEnd() {
        val startEpoch = 1_000_000L
        val startElapsed = 20_000L
        val started = FocusSessionMath.createStartedState(
            existing = TimerStateEntity(),
            presetMinutes = 25,
            breakCount = 1,
            breakMinutesEach = 5,
            allowedStudyAppPackage = null,
            allowedStudyAppLabel = null,
            demoMode = false,
            nowEpochMs = startEpoch,
            nowElapsedMs = startElapsed,
            currentBootCount = 4
        )

        // Take 5m break after 60s of focus (24m remaining)
        val breakStartEpoch = startEpoch + 60_000L
        val breakStartElapsed = startElapsed + 60_000L
        val (breakState, breakEval) = FocusSessionMath.startBreak(
            state = started,
            nowEpochMs = breakStartEpoch,
            nowElapsedMs = breakStartElapsed,
            currentBootCount = 4
        )
        val midBreakSnap = (breakEval as FocusEvaluation.Running).snapshot
        assertTrue(midBreakSnap.isOnBreak)
        assertEquals(5 * 60_000L, midBreakSnap.breakRemainingMs)
        assertEquals(24 * 60_000L, midBreakSnap.focusRemainingMs)
        assertEquals(0, midBreakSnap.breaksRemaining)

        // Phone sleeps 40s past break end (total 5m40s after break start)
        val resumeCheck = FocusSessionMath.evaluate(
            state = breakState,
            nowEpochMs = breakStartEpoch + 5 * 60_000L + 40_000L,
            nowElapsedMs = breakStartElapsed + 5 * 60_000L + 40_000L,
            currentBootCount = 4
        ) as FocusEvaluation.Running

        assertFalse(resumeCheck.snapshot.isOnBreak)
        assertEquals(24 * 60_000L - 40_000L, resumeCheck.snapshot.focusRemainingMs)
        assertEquals(100_000L, resumeCheck.snapshot.focusedElapsedMs)
        assertNotNull(resumeCheck.normalizedState)

        // Or if phone sleeps past the entire remaining focus after break, scheduled end is preserved
        val expectedScheduledEnd = breakStartEpoch + 5 * 60_000L + 24 * 60_000L
        val lateComplete = FocusSessionMath.evaluate(
            state = breakState,
            nowEpochMs = expectedScheduledEnd + 180_000L,
            nowElapsedMs = breakStartElapsed + 35 * 60_000L,
            currentBootCount = 4
        ) as FocusEvaluation.Completed

        assertEquals(expectedScheduledEnd, lateComplete.scheduledEndEpochMs)
        assertEquals(25 * 60_000L, lateComplete.focusedDurationMs)
    }

    @Test
    fun rebootRestoresSessionAndBreakFromEpochTimestamps() {
        val startEpoch = 5_000_000L
        val startElapsed = 900_000L
        val state = FocusSessionMath.createStartedState(
            existing = TimerStateEntity(),
            presetMinutes = 45,
            breakCount = 1,
            breakMinutesEach = 5,
            allowedStudyAppPackage = null,
            allowedStudyAppLabel = null,
            demoMode = false,
            nowEpochMs = startEpoch,
            nowElapsedMs = startElapsed,
            currentBootCount = 10
        )

        // Reboot occurred at +15m; new boot has bootCount = 11 and elapsedRealtime reset to 12s
        val afterRebootEpoch = startEpoch + 15 * 60_000L
        val afterRebootElapsed = 12_000L
        val eval = FocusSessionMath.evaluate(
            state = state,
            nowEpochMs = afterRebootEpoch,
            nowElapsedMs = afterRebootElapsed,
            currentBootCount = 11
        ) as FocusEvaluation.Running

        assertEquals(30 * 60_000L, eval.snapshot.focusRemainingMs)
        val rebuilt = eval.normalizedState
        assertNotNull(rebuilt)
        assertEquals(11, rebuilt!!.savedBootCount)
        assertEquals(afterRebootElapsed + 30 * 60_000L, rebuilt.sessionEndElapsedRealtimeMs)
    }

    @Test
    fun proofUnlockFollowsPresetAndDemoThresholdsWithoutCountingBreaks() {
        val startEpoch = 1_000_000L
        val startElapsed = 10_000L

        // 25m session always shows ADD PROOF
        val shortState = FocusSessionMath.createStartedState(
            TimerStateEntity(), 25, 0, 0, null, null, false, startEpoch, startElapsed, 1
        )
        val shortEval = FocusSessionMath.evaluate(shortState, startEpoch + 24 * 60_000L, startElapsed + 24 * 60_000L, 1) as FocusEvaluation.Running
        assertEquals(ProofButtonState.AddProof, shortEval.snapshot.proofButtonState)

        // 45m normal session unlocks at 25m focus elapsed
        val longState = FocusSessionMath.createStartedState(
            TimerStateEntity(), 45, 1, 5, null, null, false, startEpoch, startElapsed, 1
        )
        val lockedEval = FocusSessionMath.evaluate(longState, startEpoch + 10 * 60_000L, startElapsed + 10 * 60_000L, 1) as FocusEvaluation.Running
        assertEquals(ProofButtonState.LockedCountdown(15 * 60_000L), lockedEval.snapshot.proofButtonState)

        val readyEval = FocusSessionMath.evaluate(longState, startEpoch + 25 * 60_000L, startElapsed + 25 * 60_000L, 1) as FocusEvaluation.Running
        assertEquals(ProofButtonState.UploadReady, readyEval.snapshot.proofButtonState)

        // 45m demo session (60s) unlocks at 5s focus elapsed
        val demoState = FocusSessionMath.createStartedState(
            TimerStateEntity(), 45, 1, 5, null, null, true, startEpoch, startElapsed, 1
        )
        val demoLocked = FocusSessionMath.evaluate(demoState, startEpoch + 2_000L, startElapsed + 2_000L, 1) as FocusEvaluation.Running
        assertEquals(ProofButtonState.LockedCountdown(3_000L), demoLocked.snapshot.proofButtonState)

        val demoReady = FocusSessionMath.evaluate(demoState, startEpoch + 5_000L, startElapsed + 5_000L, 1) as FocusEvaluation.Running
        assertEquals(ProofButtonState.UploadReady, demoReady.snapshot.proofButtonState)
    }

    @Test(expected = IllegalArgumentException::class)
    fun breakBudgetRejectsMoreThanTwentyPercent() {
        assertEquals(5, SystemDConfig.maxTotalBreakMinutes(25))
        assertEquals(9, SystemDConfig.maxTotalBreakMinutes(45))
        assertEquals(12, SystemDConfig.maxTotalBreakMinutes(60))
        assertEquals(18, SystemDConfig.maxTotalBreakMinutes(90))
        // 6m exceeds 20% of 25m (5m)
        SystemDConfig.breakDurationMs(presetMinutes = 25, breakCount = 1, breakMinutesEach = 6, demoMode = false)
    }

    @Test
    fun demoBreakStaysWithinTwentyPercentOfDemoSession() {
        val demo25Break = SystemDConfig.breakDurationMs(25, 1, 5, demoMode = true)
        assertTrue(demo25Break <= SystemDConfig.maxTotalBreakMs(SystemDConfig.DEMO_SHORT_PRESET_MS))
        val demo45Break = SystemDConfig.breakDurationMs(45, 2, 4, demoMode = true)
        assertTrue(demo45Break * 2 <= SystemDConfig.maxTotalBreakMs(SystemDConfig.DEMO_LONG_PRESET_MS))
    }

    @Test
    fun normalModePausesAndResumesWithoutLosingFocusElapsedTime() {
        val startEpoch = 2_000_000L
        val startElapsed = 10_000L
        val started = FocusSessionMath.createStartedState(
            existing = TimerStateEntity(),
            presetMinutes = 25,
            breakCount = 0,
            breakMinutesEach = 0,
            allowedStudyAppPackage = null,
            allowedStudyAppLabel = null,
            demoMode = false,
            nowEpochMs = startEpoch,
            nowElapsedMs = startElapsed,
            currentBootCount = 2,
            isStrictMode = false
        )

        // Focus for 5 minutes -> 20 minutes left, pause at +5m
        val (pausedState, pausedEval) = FocusSessionMath.pauseFocus(
            state = started,
            nowEpochMs = startEpoch + 5 * 60_000L,
            nowElapsedMs = startElapsed + 5 * 60_000L,
            currentBootCount = 2
        )
        val pausedSnap = (pausedEval as FocusEvaluation.Running).snapshot
        assertTrue(pausedSnap.isPaused)
        assertFalse(pausedSnap.isStrictMode)
        assertEquals(20 * 60_000L, pausedSnap.focusRemainingMs)
        assertEquals(5 * 60_000L, pausedSnap.focusedElapsedMs)
        assertEquals(startElapsed + 5 * 60_000L + 13 * 60_000L, pausedSnap.nextTransitionElapsedMs)

        // Wall clock and elapsed advance by 12m while paused: remaining must remain frozen at 20m
        val stillPaused = FocusSessionMath.evaluate(
            state = pausedState,
            nowEpochMs = startEpoch + 17 * 60_000L,
            nowElapsedMs = startElapsed + 17 * 60_000L,
            currentBootCount = 2
        ) as FocusEvaluation.Running
        assertTrue(stillPaused.snapshot.isPaused)
        assertEquals(20 * 60_000L, stillPaused.snapshot.focusRemainingMs)

        // Resume -> new scheduled end is resume + 20m
        val resumeEpoch = startEpoch + 17 * 60_000L
        val resumeElapsed = startElapsed + 17 * 60_000L
        val (_, resumedEval) = FocusSessionMath.resumeFocus(
            state = pausedState,
            nowEpochMs = resumeEpoch,
            nowElapsedMs = resumeElapsed,
            currentBootCount = 2
        )
        val resumedSnap = (resumedEval as FocusEvaluation.Running).snapshot
        assertFalse(resumedSnap.isPaused)
        assertEquals(20 * 60_000L, resumedSnap.focusRemainingMs)
        assertEquals(resumeEpoch + 20 * 60_000L, resumedSnap.nextTransitionEpochMs)
        assertEquals(resumeElapsed + 20 * 60_000L, resumedSnap.nextTransitionElapsedMs)
    }

    @Test
    fun strictModeRejectsPauseAttempts() {
        val startEpoch = 5_000_000L
        val startElapsed = 20_000L
        val strictState = FocusSessionMath.createStartedState(
            existing = TimerStateEntity(),
            presetMinutes = 45,
            breakCount = 1,
            breakMinutesEach = 5,
            allowedStudyAppPackage = null,
            allowedStudyAppLabel = null,
            demoMode = false,
            nowEpochMs = startEpoch,
            nowElapsedMs = startElapsed,
            currentBootCount = 4,
            isStrictMode = true
        )

        val (afterAttemptState, eval) = FocusSessionMath.pauseFocus(
            state = strictState,
            nowEpochMs = startEpoch + 120_000L,
            nowElapsedMs = startElapsed + 120_000L,
            currentBootCount = 4
        )
        val snap = (eval as FocusEvaluation.Running).snapshot
        assertTrue(snap.isStrictMode)
        assertFalse(snap.isPaused)
        assertFalse(afterAttemptState.isPaused)
        assertEquals(43 * 60_000L, snap.focusRemainingMs)
    }

    @Test
    fun floatingPillAdaptsDistinctPalettesForMorningAfternoonEvening() {
        assertEquals(PillTimePeriod.MORNING, pillTimePeriodForHour(8))
        assertEquals(PillTimePeriod.AFTERNOON, pillTimePeriodForHour(14))
        assertEquals(PillTimePeriod.EVENING, pillTimePeriodForHour(21))
        assertEquals(PillTimePeriod.EVENING, pillTimePeriodForHour(2))

        val morning = floatingPillPaletteForHour(8)
        val afternoon = floatingPillPaletteForHour(14)
        val evening = floatingPillPaletteForHour(21)

        assertEquals(LockInColors.Card, morning.container)
        assertEquals(LockInColors.AfternoonStone, afternoon.container)
        assertEquals(LockInColors.Charcoal, evening.container)
        assertNotEquals(morning.container, afternoon.container)
        assertNotEquals(afternoon.container, evening.container)
        assertNotEquals(morning.container, evening.container)
    }

    @Test
    fun normalPauseLimitAccumulatesAcrossPausesWarnsAt2MinAndLogsIncompleteOnceOnTimeout() {
        val startEpoch = 10_000_000L
        val startElapsed = 100_000L
        val started = FocusSessionMath.createStartedState(
            existing = TimerStateEntity(),
            presetMinutes = 25,
            breakCount = 0,
            breakMinutesEach = 0,
            allowedStudyAppPackage = null,
            allowedStudyAppLabel = null,
            demoMode = false,
            nowEpochMs = startEpoch,
            nowElapsedMs = startElapsed,
            currentBootCount = 3,
            isStrictMode = false,
            pauseLimitMinutes = 10
        )

        // Pause #1 for 6 minutes, then resume -> 4 minutes pause budget remains
        val (paused1, _) = FocusSessionMath.pauseFocus(started, startEpoch + 60_000L, startElapsed + 60_000L, 3)
        val (resumed1, _) = FocusSessionMath.resumeFocus(paused1, startEpoch + 420_000L, startElapsed + 420_000L, 3)

        // Pause #2 -> at +1m59s (7m59s total used) still no warning; at +2m00s (2m left) warns
        val (paused2, _) = FocusSessionMath.pauseFocus(resumed1, startEpoch + 480_000L, startElapsed + 480_000L, 3)
        val beforeWarn = FocusSessionMath.evaluate(
            paused2,
            nowEpochMs = startEpoch + 480_000L + 119_000L,
            nowElapsedMs = startElapsed + 480_000L + 119_000L,
            currentBootCount = 3
        ) as FocusEvaluation.Running
        assertFalse(beforeWarn.snapshot.isPauseWarningActive)
        assertEquals(null, beforeWarn.justEnteredPauseWarning)

        val atWarn = FocusSessionMath.evaluate(
            paused2,
            nowEpochMs = startEpoch + 480_000L + 120_000L,
            nowElapsedMs = startElapsed + 480_000L + 120_000L,
            currentBootCount = 3
        ) as FocusEvaluation.Running
        assertTrue(atWarn.snapshot.isPauseWarningActive)
        assertEquals(2 * 60_000L, atWarn.snapshot.pauseRemainingMs)
        assertNotNull(atWarn.justEnteredPauseWarning)

        // Sleep past remaining 4 minutes -> wakes late, expires at scheduledExpiredEpochMs, stays paused & locked
        val paused2Normalized = atWarn.normalizedState ?: paused2
        val scheduledExpiry = startEpoch + 480_000L + 4 * 60_000L
        val lateWakeEval = FocusSessionMath.evaluate(
            paused2Normalized,
            nowEpochMs = scheduledExpiry + 90_000L,
            nowElapsedMs = startElapsed + 480_000L + 4 * 60_000L + 90_000L,
            currentBootCount = 3
        ) as FocusEvaluation.Running
        assertTrue(lateWakeEval.snapshot.isPaused)
        assertTrue(lateWakeEval.snapshot.isPauseExhausted)
        assertEquals(0L, lateWakeEval.snapshot.pauseRemainingMs)
        val expiredEvent = lateWakeEval.justExhaustedPauseLimit
        assertNotNull(expiredEvent)
        assertEquals(scheduledExpiry, expiredEvent!!.scheduledExpiredEpochMs)
        assertEquals(10, expiredEvent.pauseLimitMinutes)

        // Second evaluation on persisted normalized state does not re-emit expiration
        val afterPersisted = FocusSessionMath.evaluate(
            lateWakeEval.normalizedState!!,
            nowEpochMs = scheduledExpiry + 120_000L,
            nowElapsedMs = startElapsed + 480_000L + 4 * 60_000L + 120_000L,
            currentBootCount = 3
        ) as FocusEvaluation.Running
        assertTrue(afterPersisted.snapshot.isPauseExhausted)
        assertEquals(null, afterPersisted.justExhaustedPauseLimit)

        // Resume is refused once pause limit is exhausted
        val (_, resumeAttempt) = FocusSessionMath.resumeFocus(
            lateWakeEval.normalizedState!!,
            nowEpochMs = scheduledExpiry + 130_000L,
            nowElapsedMs = startElapsed + 480_000L + 4 * 60_000L + 130_000L,
            currentBootCount = 3
        )
        val resumeSnap = (resumeAttempt as FocusEvaluation.Running).snapshot
        assertTrue(resumeSnap.isPaused)
        assertTrue(resumeSnap.isPauseExhausted)
    }

    @Test
    fun demoPauseLimitUses10sLimitAnd5sWarning() {
        val started = FocusSessionMath.createStartedState(
            existing = TimerStateEntity(),
            presetMinutes = 25,
            breakCount = 0,
            breakMinutesEach = 0,
            allowedStudyAppPackage = null,
            allowedStudyAppLabel = null,
            demoMode = true,
            nowEpochMs = 1_000_000L,
            nowElapsedMs = 50_000L,
            currentBootCount = 1,
            isStrictMode = false,
            pauseLimitMinutes = 20
        )
        val (paused, _) = FocusSessionMath.pauseFocus(started, 1_002_000L, 52_000L, 1)
        val at5s = FocusSessionMath.evaluate(paused, 1_007_000L, 57_000L, 1) as FocusEvaluation.Running
        assertEquals(10_000L, at5s.snapshot.pauseLimitMs)
        assertEquals(5_000L, at5s.snapshot.pauseRemainingMs)
        assertTrue(at5s.snapshot.isPauseWarningActive)
        assertNotNull(at5s.justEnteredPauseWarning)

        val at10s = FocusSessionMath.evaluate(at5s.normalizedState!!, 1_012_000L, 62_000L, 1) as FocusEvaluation.Running
        assertTrue(at10s.snapshot.isPauseExhausted)
        assertNotNull(at10s.justExhaustedPauseLimit)
        assertEquals(20, at10s.justExhaustedPauseLimit!!.pauseLimitMinutes)
    }
}
