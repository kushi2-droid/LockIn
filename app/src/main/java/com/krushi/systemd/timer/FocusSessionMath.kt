package com.krushi.systemd.timer

import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.data.local.entity.TimerStateEntity
import java.util.Locale

sealed interface ProofButtonState {
    data object AddProof : ProofButtonState
    data class LockedCountdown(val remainingMs: Long) : ProofButtonState
    data object UploadReady : ProofButtonState
}

data class FocusTimerSnapshot(
    val isOnBreak: Boolean,
    val isStrictMode: Boolean = false,
    val isPaused: Boolean = false,
    val presetMinutes: Int,
    val totalFocusDurationMs: Long,
    val focusRemainingMs: Long,
    val focusedElapsedMs: Long,
    val breakRemainingMs: Long,
    val breaksRemaining: Int,
    val breakDurationMs: Long,
    val demoModeAtStart: Boolean,
    val allowedStudyAppPackage: String?,
    val allowedStudyAppLabel: String?,
    val nextTransitionEpochMs: Long,
    val nextTransitionElapsedMs: Long
) {
    val displayRemainingMs: Long
        get() = if (isOnBreak) breakRemainingMs else focusRemainingMs

    val proofButtonState: ProofButtonState
        get() {
            val thresholdMs = SystemDConfig.earlyProofFocusThresholdMs(presetMinutes, demoModeAtStart)
                ?: return ProofButtonState.AddProof
            val leftUntilUnlock = (thresholdMs - focusedElapsedMs).coerceAtLeast(0L)
            return if (leftUntilUnlock > 0L) {
                ProofButtonState.LockedCountdown(leftUntilUnlock)
            } else {
                ProofButtonState.UploadReady
            }
        }
}

sealed interface FocusEvaluation {
    data object Idle : FocusEvaluation
    data class Running(
        val snapshot: FocusTimerSnapshot,
        val normalizedState: TimerStateEntity? = null
    ) : FocusEvaluation

    data class Completed(
        val startedAtEpochMs: Long,
        val scheduledEndEpochMs: Long,
        val focusedDurationMs: Long
    ) : FocusEvaluation
}

/**
 * Pure timestamp-based timer engine. Computes every countdown and state transition directly
 * from saved timestamps (`sessionEnd*`, `breakEnd*`, `pausedFocusRemainingMs`) with zero tick counting.
 */
object FocusSessionMath {

    fun createStartedState(
        existing: TimerStateEntity,
        presetMinutes: Int,
        breakCount: Int,
        breakMinutesEach: Int,
        allowedStudyAppPackage: String?,
        allowedStudyAppLabel: String?,
        demoMode: Boolean,
        nowEpochMs: Long,
        nowElapsedMs: Long,
        currentBootCount: Int,
        isStrictMode: Boolean = false
    ): TimerStateEntity {
        val totalFocusMs = SystemDConfig.sessionDurationMs(presetMinutes, demoMode)
        val perBreakMs = SystemDConfig.breakDurationMs(
            presetMinutes = presetMinutes,
            breakCount = breakCount,
            breakMinutesEach = breakMinutesEach,
            demoMode = demoMode
        )
        return existing.copy(
            isSessionActive = true,
            presetMinutes = presetMinutes,
            totalFocusDurationMs = totalFocusMs,
            demoModeAtStart = demoMode,
            sessionStartEpochMs = nowEpochMs,
            sessionEndEpochMs = nowEpochMs + totalFocusMs,
            sessionEndElapsedRealtimeMs = nowElapsedMs + totalFocusMs,
            focusedAccumulatedMs = 0L,
            isOnBreak = false,
            breakEndEpochMs = 0L,
            breakEndElapsedRealtimeMs = 0L,
            pausedFocusRemainingMs = 0L,
            breaksRemaining = if (perBreakMs > 0L) breakCount else 0,
            breakLengthMinutes = if (perBreakMs > 0L) breakMinutesEach else 0,
            breakDurationMs = perBreakMs,
            savedBootCount = currentBootCount,
            allowedStudyAppPackage = allowedStudyAppPackage,
            allowedStudyAppLabel = allowedStudyAppLabel,
            isStrictMode = isStrictMode,
            isPaused = false
        )
    }

    fun pauseFocus(
        state: TimerStateEntity,
        nowEpochMs: Long,
        nowElapsedMs: Long,
        currentBootCount: Int
    ): Pair<TimerStateEntity, FocusEvaluation> {
        val eval = evaluate(state, nowEpochMs, nowElapsedMs, currentBootCount)
        if (eval !is FocusEvaluation.Running) return state to eval
        val activeState = eval.normalizedState ?: state
        val snap = eval.snapshot
        // Strict mode and break intervals cannot be paused.
        if (activeState.isStrictMode || snap.isOnBreak || snap.isPaused) {
            return activeState to eval
        }
        val focusRemaining = snap.focusRemainingMs
        if (focusRemaining <= 0L) {
            return activeState to FocusEvaluation.Completed(
                startedAtEpochMs = activeState.sessionStartEpochMs,
                scheduledEndEpochMs = activeState.sessionEndEpochMs,
                focusedDurationMs = snap.totalFocusDurationMs
            )
        }
        val pausedState = activeState.copy(
            isPaused = true,
            pausedFocusRemainingMs = focusRemaining,
            sessionEndEpochMs = 0L,
            sessionEndElapsedRealtimeMs = 0L,
            savedBootCount = currentBootCount
        )
        return pausedState to evaluate(pausedState, nowEpochMs, nowElapsedMs, currentBootCount)
    }

    fun resumeFocus(
        state: TimerStateEntity,
        nowEpochMs: Long,
        nowElapsedMs: Long,
        currentBootCount: Int
    ): Pair<TimerStateEntity, FocusEvaluation> {
        val eval = evaluate(state, nowEpochMs, nowElapsedMs, currentBootCount)
        if (eval !is FocusEvaluation.Running) return state to eval
        val activeState = eval.normalizedState ?: state
        if (!activeState.isPaused || activeState.isOnBreak) return activeState to eval

        val resumeFocusRemaining = activeState.pausedFocusRemainingMs.coerceAtLeast(0L)
        if (resumeFocusRemaining <= 0L) {
            return activeState to FocusEvaluation.Completed(
                startedAtEpochMs = activeState.sessionStartEpochMs,
                scheduledEndEpochMs = nowEpochMs,
                focusedDurationMs = activeState.totalFocusDurationMs
            )
        }
        val resumedState = activeState.copy(
            isPaused = false,
            pausedFocusRemainingMs = 0L,
            sessionEndEpochMs = nowEpochMs + resumeFocusRemaining,
            sessionEndElapsedRealtimeMs = nowElapsedMs + resumeFocusRemaining,
            savedBootCount = currentBootCount
        )
        return resumedState to evaluate(resumedState, nowEpochMs, nowElapsedMs, currentBootCount)
    }

    fun startBreak(
        state: TimerStateEntity,
        nowEpochMs: Long,
        nowElapsedMs: Long,
        currentBootCount: Int
    ): Pair<TimerStateEntity, FocusEvaluation> {
        val eval = evaluate(state, nowEpochMs, nowElapsedMs, currentBootCount)
        if (eval !is FocusEvaluation.Running) return state to eval
        val activeState = eval.normalizedState ?: state
        val snap = eval.snapshot
        if (snap.isPaused || snap.isOnBreak || snap.breaksRemaining <= 0 || snap.breakDurationMs <= 0L) {
            return activeState to eval
        }
        val focusRemaining = snap.focusRemainingMs
        if (focusRemaining <= 0L) {
            return activeState to FocusEvaluation.Completed(
                startedAtEpochMs = activeState.sessionStartEpochMs,
                scheduledEndEpochMs = activeState.sessionEndEpochMs,
                focusedDurationMs = snap.totalFocusDurationMs
            )
        }

        val breakEndEpoch = nowEpochMs + snap.breakDurationMs
        val breakEndElapsed = nowElapsedMs + snap.breakDurationMs
        val projectedSessionEndEpoch = breakEndEpoch + focusRemaining
        val projectedSessionEndElapsed = breakEndElapsed + focusRemaining

        val breakState = activeState.copy(
            isOnBreak = true,
            breaksRemaining = activeState.breaksRemaining - 1,
            pausedFocusRemainingMs = focusRemaining,
            breakEndEpochMs = breakEndEpoch,
            breakEndElapsedRealtimeMs = breakEndElapsed,
            sessionEndEpochMs = projectedSessionEndEpoch,
            sessionEndElapsedRealtimeMs = projectedSessionEndElapsed,
            savedBootCount = currentBootCount
        )
        return breakState to evaluate(breakState, nowEpochMs, nowElapsedMs, currentBootCount)
    }

    fun endBreakEarly(
        state: TimerStateEntity,
        nowEpochMs: Long,
        nowElapsedMs: Long,
        currentBootCount: Int
    ): Pair<TimerStateEntity, FocusEvaluation> {
        val eval = evaluate(state, nowEpochMs, nowElapsedMs, currentBootCount)
        if (eval !is FocusEvaluation.Running) return state to eval
        val activeState = eval.normalizedState ?: state
        if (!activeState.isOnBreak) return activeState to eval

        val resumeFocusRemaining = activeState.pausedFocusRemainingMs.coerceAtLeast(0L)
        if (resumeFocusRemaining <= 0L) {
            return activeState to FocusEvaluation.Completed(
                startedAtEpochMs = activeState.sessionStartEpochMs,
                scheduledEndEpochMs = nowEpochMs,
                focusedDurationMs = activeState.totalFocusDurationMs
            )
        }

        val resumedState = activeState.copy(
            isOnBreak = false,
            pausedFocusRemainingMs = 0L,
            breakEndEpochMs = 0L,
            breakEndElapsedRealtimeMs = 0L,
            sessionEndEpochMs = nowEpochMs + resumeFocusRemaining,
            sessionEndElapsedRealtimeMs = nowElapsedMs + resumeFocusRemaining,
            savedBootCount = currentBootCount
        )
        return resumedState to evaluate(resumedState, nowEpochMs, nowElapsedMs, currentBootCount)
    }

    fun clearSessionState(existing: TimerStateEntity): TimerStateEntity =
        existing.copy(
            isSessionActive = false,
            totalFocusDurationMs = 0L,
            sessionStartEpochMs = 0L,
            sessionEndEpochMs = 0L,
            sessionEndElapsedRealtimeMs = 0L,
            focusedAccumulatedMs = 0L,
            isOnBreak = false,
            breakEndEpochMs = 0L,
            breakEndElapsedRealtimeMs = 0L,
            pausedFocusRemainingMs = 0L,
            breaksRemaining = 0,
            breakLengthMinutes = 0,
            breakDurationMs = 0L,
            savedBootCount = -1,
            allowedStudyAppPackage = null,
            allowedStudyAppLabel = null,
            isStrictMode = false,
            isPaused = false
        )

    fun evaluate(
        state: TimerStateEntity,
        nowEpochMs: Long,
        nowElapsedMs: Long,
        currentBootCount: Int
    ): FocusEvaluation {
        if (!state.isSessionActive) return FocusEvaluation.Idle

        val totalFocusMs = state.totalFocusDurationMs.takeIf { it > 0L }
            ?: SystemDConfig.sessionDurationMs(state.presetMinutes, state.demoModeAtStart)

        val rebooted = state.savedBootCount >= 0 &&
            currentBootCount >= 0 &&
            state.savedBootCount != currentBootCount

        if (state.isPaused && !state.isStrictMode && !state.isOnBreak) {
            val pausedRemaining = state.pausedFocusRemainingMs.coerceIn(0L, totalFocusMs)
            if (pausedRemaining <= 0L) {
                return FocusEvaluation.Completed(
                    startedAtEpochMs = state.sessionStartEpochMs,
                    scheduledEndEpochMs = nowEpochMs,
                    focusedDurationMs = totalFocusMs
                )
            }
            val focusedElapsed = (totalFocusMs - pausedRemaining).coerceIn(0L, totalFocusMs)
            val normalized = if (rebooted) state.copy(savedBootCount = currentBootCount) else null
            return FocusEvaluation.Running(
                snapshot = FocusTimerSnapshot(
                    isOnBreak = false,
                    isStrictMode = false,
                    isPaused = true,
                    presetMinutes = state.presetMinutes,
                    totalFocusDurationMs = totalFocusMs,
                    focusRemainingMs = pausedRemaining,
                    focusedElapsedMs = focusedElapsed,
                    breakRemainingMs = 0L,
                    breaksRemaining = state.breaksRemaining,
                    breakDurationMs = state.breakDurationMs,
                    demoModeAtStart = state.demoModeAtStart,
                    allowedStudyAppPackage = state.allowedStudyAppPackage,
                    allowedStudyAppLabel = state.allowedStudyAppLabel,
                    nextTransitionEpochMs = 0L,
                    nextTransitionElapsedMs = 0L
                ),
                normalizedState = normalized
            )
        }

        if (!state.isOnBreak) {
            val rawRemaining = if (rebooted) {
                state.sessionEndEpochMs - nowEpochMs
            } else {
                state.sessionEndElapsedRealtimeMs - nowElapsedMs
            }

            if (rawRemaining <= 0L) {
                return FocusEvaluation.Completed(
                    startedAtEpochMs = state.sessionStartEpochMs,
                    scheduledEndEpochMs = state.sessionEndEpochMs,
                    focusedDurationMs = totalFocusMs
                )
            }

            val focusRemaining = rawRemaining.coerceIn(0L, totalFocusMs)
            val focusedElapsed = (totalFocusMs - focusRemaining).coerceIn(0L, totalFocusMs)

            val rebuiltState = if (rebooted) {
                state.copy(
                    sessionEndElapsedRealtimeMs = nowElapsedMs + focusRemaining,
                    savedBootCount = currentBootCount
                )
            } else {
                null
            }

            val nextElapsed = rebuiltState?.sessionEndElapsedRealtimeMs ?: state.sessionEndElapsedRealtimeMs
            return FocusEvaluation.Running(
                snapshot = FocusTimerSnapshot(
                    isOnBreak = false,
                    isStrictMode = state.isStrictMode,
                    isPaused = false,
                    presetMinutes = state.presetMinutes,
                    totalFocusDurationMs = totalFocusMs,
                    focusRemainingMs = focusRemaining,
                    focusedElapsedMs = focusedElapsed,
                    breakRemainingMs = 0L,
                    breaksRemaining = state.breaksRemaining,
                    breakDurationMs = state.breakDurationMs,
                    demoModeAtStart = state.demoModeAtStart,
                    allowedStudyAppPackage = state.allowedStudyAppPackage,
                    allowedStudyAppLabel = state.allowedStudyAppLabel,
                    nextTransitionEpochMs = state.sessionEndEpochMs,
                    nextTransitionElapsedMs = nextElapsed
                ),
                normalizedState = rebuiltState
            )
        }

        // On break (or break ended while the phone slept / powered off)
        val rawBreakRemaining = if (rebooted) {
            state.breakEndEpochMs - nowEpochMs
        } else {
            state.breakEndElapsedRealtimeMs - nowElapsedMs
        }

        if (rawBreakRemaining > 0L) {
            val breakRemaining = if (state.breakDurationMs > 0L) {
                rawBreakRemaining.coerceAtMost(state.breakDurationMs)
            } else {
                rawBreakRemaining
            }
            val pausedFocusRemaining = state.pausedFocusRemainingMs.coerceIn(0L, totalFocusMs)
            val focusedElapsed = (totalFocusMs - pausedFocusRemaining).coerceIn(0L, totalFocusMs)

            val rebuiltState = if (rebooted) {
                val rebuiltBreakElapsed = nowElapsedMs + breakRemaining
                state.copy(
                    breakEndElapsedRealtimeMs = rebuiltBreakElapsed,
                    sessionEndElapsedRealtimeMs = rebuiltBreakElapsed + pausedFocusRemaining,
                    savedBootCount = currentBootCount
                )
            } else {
                null
            }

            val nextElapsed = rebuiltState?.breakEndElapsedRealtimeMs ?: state.breakEndElapsedRealtimeMs
            return FocusEvaluation.Running(
                snapshot = FocusTimerSnapshot(
                    isOnBreak = true,
                    isStrictMode = state.isStrictMode,
                    isPaused = false,
                    presetMinutes = state.presetMinutes,
                    totalFocusDurationMs = totalFocusMs,
                    focusRemainingMs = pausedFocusRemaining,
                    focusedElapsedMs = focusedElapsed,
                    breakRemainingMs = breakRemaining,
                    breaksRemaining = state.breaksRemaining,
                    breakDurationMs = state.breakDurationMs,
                    demoModeAtStart = state.demoModeAtStart,
                    allowedStudyAppPackage = state.allowedStudyAppPackage,
                    allowedStudyAppLabel = state.allowedStudyAppLabel,
                    nextTransitionEpochMs = state.breakEndEpochMs,
                    nextTransitionElapsedMs = nextElapsed
                ),
                normalizedState = rebuiltState
            )
        }

        // Break ended at state.breakEndEpochMs; compute scheduled focus end and remaining focus time
        val pausedFocusRemaining = state.pausedFocusRemainingMs.coerceIn(0L, totalFocusMs)
        val scheduledFocusEndEpochMs = state.breakEndEpochMs + pausedFocusRemaining
        val overdueSinceBreakMs = -rawBreakRemaining
        val rawFocusRemainingAfterBreak = pausedFocusRemaining - overdueSinceBreakMs

        if (rawFocusRemainingAfterBreak <= 0L) {
            return FocusEvaluation.Completed(
                startedAtEpochMs = state.sessionStartEpochMs,
                scheduledEndEpochMs = scheduledFocusEndEpochMs,
                focusedDurationMs = totalFocusMs
            )
        }

        val focusRemaining = rawFocusRemainingAfterBreak.coerceIn(0L, totalFocusMs)
        val focusedElapsed = (totalFocusMs - focusRemaining).coerceIn(0L, totalFocusMs)
        val scheduledFocusEndElapsedMs = if (rebooted) {
            nowElapsedMs + focusRemaining
        } else {
            state.breakEndElapsedRealtimeMs + pausedFocusRemaining
        }

        val resumedState = state.copy(
            isOnBreak = false,
            pausedFocusRemainingMs = 0L,
            breakEndEpochMs = 0L,
            breakEndElapsedRealtimeMs = 0L,
            sessionEndEpochMs = scheduledFocusEndEpochMs,
            sessionEndElapsedRealtimeMs = scheduledFocusEndElapsedMs,
            savedBootCount = if (currentBootCount >= 0) currentBootCount else state.savedBootCount
        )

        return FocusEvaluation.Running(
            snapshot = FocusTimerSnapshot(
                isOnBreak = false,
                isStrictMode = state.isStrictMode,
                isPaused = false,
                presetMinutes = state.presetMinutes,
                totalFocusDurationMs = totalFocusMs,
                focusRemainingMs = focusRemaining,
                focusedElapsedMs = focusedElapsed,
                breakRemainingMs = 0L,
                breaksRemaining = state.breaksRemaining,
                breakDurationMs = state.breakDurationMs,
                demoModeAtStart = state.demoModeAtStart,
                allowedStudyAppPackage = state.allowedStudyAppPackage,
                allowedStudyAppLabel = state.allowedStudyAppLabel,
                nextTransitionEpochMs = scheduledFocusEndEpochMs,
                nextTransitionElapsedMs = scheduledFocusEndElapsedMs
            ),
            normalizedState = resumedState
        )
    }

    fun ceilSeconds(remainingMs: Long): Long =
        if (remainingMs <= 0L) 0L else (remainingMs + 999L) / 1000L

    fun formatMmSs(remainingMs: Long): String {
        val totalSeconds = ceilSeconds(remainingMs)
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}
