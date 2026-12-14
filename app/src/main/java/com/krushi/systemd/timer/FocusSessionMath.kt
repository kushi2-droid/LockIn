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
    val nextTransitionElapsedMs: Long,
    val pauseLimitMinutes: Int = SystemDConfig.DEFAULT_PAUSE_LIMIT_MINUTES,
    val pauseLimitMs: Long = 0L,
    val pauseUsedMs: Long = 0L,
    val pauseRemainingMs: Long = 0L,
    val isPauseWarningActive: Boolean = false,
    val isPauseExhausted: Boolean = false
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

data class PauseWarningEvent(
    val pauseRemainingMs: Long,
    val scheduledWarningEpochMs: Long
)

data class PauseLimitExhaustedEvent(
    val startedAtEpochMs: Long,
    val scheduledExpiredEpochMs: Long,
    val focusedDurationMs: Long,
    val pauseLimitMinutes: Int
)

sealed interface FocusEvaluation {
    data object Idle : FocusEvaluation
    data class Running(
        val snapshot: FocusTimerSnapshot,
        val normalizedState: TimerStateEntity? = null,
        val justEnteredPauseWarning: PauseWarningEvent? = null,
        val justExhaustedPauseLimit: PauseLimitExhaustedEvent? = null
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
        isStrictMode: Boolean = false,
        pauseLimitMinutes: Int = SystemDConfig.DEFAULT_PAUSE_LIMIT_MINUTES
    ): TimerStateEntity {
        val totalFocusMs = SystemDConfig.sessionDurationMs(presetMinutes, demoMode)
        val perBreakMs = SystemDConfig.breakDurationMs(
            presetMinutes = presetMinutes,
            breakCount = breakCount,
            breakMinutesEach = breakMinutesEach,
            demoMode = demoMode
        )
        val effectivePauseLimitMs = if (isStrictMode) {
            0L
        } else {
            SystemDConfig.pauseLimitThresholdMs(pauseLimitMinutes, demoMode)
        }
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
            isPaused = false,
            pauseLimitMinutes = pauseLimitMinutes,
            pauseLimitMs = effectivePauseLimitMs,
            pausedAccumulatedMs = 0L,
            pauseStartEpochMs = 0L,
            pauseStartElapsedRealtimeMs = 0L,
            pauseWarningNotified = false,
            pauseExhausted = false,
            pauseExhaustedLogged = false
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
        // Strict mode, break intervals, already paused, or exhausted pause limit cannot pause cleanly again.
        if (activeState.isStrictMode || snap.isOnBreak || snap.isPaused || activeState.pauseExhausted) {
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
        val limitMs = effectivePauseLimitMs(activeState)
        if (activeState.pausedAccumulatedMs >= limitMs && limitMs > 0L) {
            val exhaustedState = activeState.copy(
                isPaused = true,
                pausedFocusRemainingMs = focusRemaining,
                sessionEndEpochMs = 0L,
                sessionEndElapsedRealtimeMs = 0L,
                pauseStartEpochMs = nowEpochMs,
                pauseStartElapsedRealtimeMs = nowElapsedMs,
                pauseExhausted = true,
                savedBootCount = currentBootCount
            )
            return exhaustedState to evaluate(exhaustedState, nowEpochMs, nowElapsedMs, currentBootCount)
        }
        val pausedState = activeState.copy(
            isPaused = true,
            pausedFocusRemainingMs = focusRemaining,
            sessionEndEpochMs = 0L,
            sessionEndElapsedRealtimeMs = 0L,
            pauseStartEpochMs = nowEpochMs,
            pauseStartElapsedRealtimeMs = nowElapsedMs,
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
        if (activeState.pauseExhausted || eval.snapshot.isPauseExhausted) {
            return activeState to eval
        }

        val resumeFocusRemaining = activeState.pausedFocusRemainingMs.coerceAtLeast(0L)
        if (resumeFocusRemaining <= 0L) {
            return activeState to FocusEvaluation.Completed(
                startedAtEpochMs = activeState.sessionStartEpochMs,
                scheduledEndEpochMs = nowEpochMs,
                focusedDurationMs = activeState.totalFocusDurationMs
            )
        }
        val totalPausedSoFar = eval.snapshot.pauseUsedMs
        val resumedState = activeState.copy(
            isPaused = false,
            pausedFocusRemainingMs = 0L,
            pausedAccumulatedMs = totalPausedSoFar,
            pauseStartEpochMs = 0L,
            pauseStartElapsedRealtimeMs = 0L,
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
            isPaused = false,
            pauseLimitMinutes = SystemDConfig.DEFAULT_PAUSE_LIMIT_MINUTES,
            pauseLimitMs = 0L,
            pausedAccumulatedMs = 0L,
            pauseStartEpochMs = 0L,
            pauseStartElapsedRealtimeMs = 0L,
            pauseWarningNotified = false,
            pauseExhausted = false,
            pauseExhaustedLogged = false
        )

    private fun effectivePauseLimitMs(state: TimerStateEntity): Long =
        state.pauseLimitMs.takeIf { it > 0L }
            ?: SystemDConfig.pauseLimitThresholdMs(state.pauseLimitMinutes, state.demoModeAtStart)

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

        val pauseLimitMs = effectivePauseLimitMs(state)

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

            if (state.pauseExhausted) {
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
                        nextTransitionElapsedMs = 0L,
                        pauseLimitMinutes = state.pauseLimitMinutes,
                        pauseLimitMs = pauseLimitMs,
                        pauseUsedMs = pauseLimitMs,
                        pauseRemainingMs = 0L,
                        isPauseWarningActive = false,
                        isPauseExhausted = true
                    ),
                    normalizedState = normalized
                )
            }

            val currentPauseDelta = if (state.pauseStartEpochMs > 0L) {
                if (rebooted) {
                    (nowEpochMs - state.pauseStartEpochMs).coerceAtLeast(0L)
                } else {
                    (nowElapsedMs - state.pauseStartElapsedRealtimeMs).coerceAtLeast(0L)
                }
            } else {
                0L
            }
            val totalPausedUsed = (state.pausedAccumulatedMs + currentPauseDelta).coerceAtLeast(0L)
            val warnBeforeMs = SystemDConfig.pauseWarningBeforeEndMs(state.demoModeAtStart)
            val warnAtTotalMs = (pauseLimitMs - warnBeforeMs).coerceAtLeast(0L)

            if (pauseLimitMs > 0L && totalPausedUsed >= pauseLimitMs) {
                val remainingBeforeThisPause = (pauseLimitMs - state.pausedAccumulatedMs).coerceAtLeast(0L)
                val scheduledExpireEpoch = if (state.pauseStartEpochMs > 0L) {
                    state.pauseStartEpochMs + remainingBeforeThisPause
                } else {
                    nowEpochMs
                }
                val exhaustedState = state.copy(
                    pausedAccumulatedMs = pauseLimitMs,
                    pauseExhausted = true,
                    pauseWarningNotified = true,
                    savedBootCount = if (currentBootCount >= 0) currentBootCount else state.savedBootCount
                )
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
                        nextTransitionElapsedMs = 0L,
                        pauseLimitMinutes = state.pauseLimitMinutes,
                        pauseLimitMs = pauseLimitMs,
                        pauseUsedMs = pauseLimitMs,
                        pauseRemainingMs = 0L,
                        isPauseWarningActive = false,
                        isPauseExhausted = true
                    ),
                    normalizedState = exhaustedState,
                    justExhaustedPauseLimit = PauseLimitExhaustedEvent(
                        startedAtEpochMs = state.sessionStartEpochMs,
                        scheduledExpiredEpochMs = scheduledExpireEpoch,
                        focusedDurationMs = focusedElapsed,
                        pauseLimitMinutes = state.pauseLimitMinutes
                    )
                )
            }

            val pauseRemaining = (pauseLimitMs - totalPausedUsed).coerceAtLeast(0L)
            val isWarnActive = pauseLimitMs > 0L && totalPausedUsed >= warnAtTotalMs
            var warnEvent: PauseWarningEvent? = null
            var updatedState: TimerStateEntity? = null

            val normalizedBase = if (rebooted && state.pauseStartEpochMs > 0L) {
                state.copy(
                    pauseStartElapsedRealtimeMs = nowElapsedMs - currentPauseDelta,
                    savedBootCount = currentBootCount
                )
            } else if (rebooted) {
                state.copy(savedBootCount = currentBootCount)
            } else {
                null
            }

            if (isWarnActive && !state.pauseWarningNotified) {
                val untilWarnAtStart = (warnAtTotalMs - state.pausedAccumulatedMs).coerceAtLeast(0L)
                val scheduledWarnEpoch = if (state.pauseStartEpochMs > 0L) {
                    state.pauseStartEpochMs + untilWarnAtStart
                } else {
                    nowEpochMs
                }
                warnEvent = PauseWarningEvent(
                    pauseRemainingMs = pauseRemaining,
                    scheduledWarningEpochMs = scheduledWarnEpoch
                )
                updatedState = (normalizedBase ?: state).copy(pauseWarningNotified = true)
            } else {
                updatedState = normalizedBase
            }

            val untilNextBoundaryMs = if (!isWarnActive && warnAtTotalMs > totalPausedUsed) {
                (warnAtTotalMs - totalPausedUsed).coerceAtLeast(1L)
            } else {
                pauseRemaining.coerceAtLeast(1L)
            }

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
                    nextTransitionEpochMs = nowEpochMs + untilNextBoundaryMs,
                    nextTransitionElapsedMs = nowElapsedMs + untilNextBoundaryMs,
                    pauseLimitMinutes = state.pauseLimitMinutes,
                    pauseLimitMs = pauseLimitMs,
                    pauseUsedMs = totalPausedUsed,
                    pauseRemainingMs = pauseRemaining,
                    isPauseWarningActive = isWarnActive,
                    isPauseExhausted = false
                ),
                normalizedState = updatedState,
                justEnteredPauseWarning = warnEvent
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
                    nextTransitionElapsedMs = nextElapsed,
                    pauseLimitMinutes = state.pauseLimitMinutes,
                    pauseLimitMs = pauseLimitMs,
                    pauseUsedMs = state.pausedAccumulatedMs,
                    pauseRemainingMs = (pauseLimitMs - state.pausedAccumulatedMs).coerceAtLeast(0L),
                    isPauseWarningActive = false,
                    isPauseExhausted = state.pauseExhausted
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
