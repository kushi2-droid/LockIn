package com.krushi.systemd.timer

import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.data.local.entity.FocusSessionLogEntity
import com.krushi.systemd.data.local.entity.TimerStateEntity
import java.time.Instant
import java.time.ZoneId

data class EmergencyExitStatus(
    val isUnlocked: Boolean,
    val unlockRemainingMs: Long,
    val isOnCooldown: Boolean,
    val cooldownRemainingMs: Long
) {
    val canActivate: Boolean
        get() = !isUnlocked && !isOnCooldown
}

/**
 * Pure timestamp-based Emergency Exit engine:
 * Hold 10s -> 5m temporary unlock -> 5m cooldown after unlock expires.
 * Never counts overtime and logs any active focus session as incomplete.
 */
object EmergencyExitMath {

    fun evaluate(
        state: TimerStateEntity,
        nowEpochMs: Long,
        nowElapsedMs: Long,
        currentBootCount: Int
    ): EmergencyExitStatus {
        val rebooted = state.emergencyBootCount >= 0 &&
            currentBootCount >= 0 &&
            state.emergencyBootCount != currentBootCount

        val unlockRemaining = remainingMs(
            untilEpoch = state.emergencyExitUntilEpochMs,
            untilElapsed = state.emergencyExitUntilElapsedMs,
            nowEpochMs = nowEpochMs,
            nowElapsedMs = nowElapsedMs,
            rebooted = rebooted
        )

        if (unlockRemaining > 0L) {
            return EmergencyExitStatus(
                isUnlocked = true,
                unlockRemainingMs = unlockRemaining,
                isOnCooldown = false,
                cooldownRemainingMs = 0L
            )
        }

        val cooldownRemaining = remainingMs(
            untilEpoch = state.emergencyCooldownUntilEpochMs,
            untilElapsed = state.emergencyCooldownUntilElapsedMs,
            nowEpochMs = nowEpochMs,
            nowElapsedMs = nowElapsedMs,
            rebooted = rebooted
        )

        return EmergencyExitStatus(
            isUnlocked = false,
            unlockRemainingMs = 0L,
            isOnCooldown = cooldownRemaining > 0L,
            cooldownRemainingMs = cooldownRemaining
        )
    }

    fun activateEmergencyExit(
        state: TimerStateEntity,
        nowEpochMs: Long,
        nowElapsedMs: Long,
        currentBootCount: Int
    ): Pair<TimerStateEntity, FocusSessionLogEntity?> {
        val status = evaluate(state, nowEpochMs, nowElapsedMs, currentBootCount)
        if (!status.canActivate) {
            return state to null
        }

        val unlockUntilEpoch = nowEpochMs + SystemDConfig.EMERGENCY_EXIT_UNLOCK_MS
        val unlockUntilElapsed = nowElapsedMs + SystemDConfig.EMERGENCY_EXIT_UNLOCK_MS
        val cooldownUntilEpoch = unlockUntilEpoch + SystemDConfig.EMERGENCY_EXIT_COOLDOWN_MS
        val cooldownUntilElapsed = unlockUntilElapsed + SystemDConfig.EMERGENCY_EXIT_COOLDOWN_MS

        var incompleteLog: FocusSessionLogEntity? = null
        val clearedOrBase = if (state.isSessionActive) {
            if (!state.pauseExhaustedLogged) {
                val focusEval = FocusSessionMath.evaluate(state, nowEpochMs, nowElapsedMs, currentBootCount)
                val focusedElapsedMs = when (focusEval) {
                    is FocusEvaluation.Running -> focusEval.snapshot.focusedElapsedMs
                    is FocusEvaluation.Completed -> focusEval.focusedDurationMs
                    FocusEvaluation.Idle -> state.focusedAccumulatedMs
                }
                val logDate = Instant.ofEpochMilli(nowEpochMs)
                    .atZone(ZoneId.systemDefault())
                    .toLocalDate()
                    .toString()
                incompleteLog = FocusSessionLogEntity(
                    date = logDate,
                    startedAtEpochMs = state.sessionStartEpochMs,
                    endedAtEpochMs = nowEpochMs,
                    focusedDurationMs = focusedElapsedMs,
                    completed = false,
                    endedByProof = false,
                    endedByEmergencyExit = true
                )
            }
            FocusSessionMath.clearSessionState(state)
        } else {
            state
        }

        val updated = clearedOrBase.copy(
            emergencyExitUntilEpochMs = unlockUntilEpoch,
            emergencyExitUntilElapsedMs = unlockUntilElapsed,
            emergencyCooldownUntilEpochMs = cooldownUntilEpoch,
            emergencyCooldownUntilElapsedMs = cooldownUntilElapsed,
            emergencyBootCount = currentBootCount
        )
        return updated to incompleteLog
    }

    private fun remainingMs(
        untilEpoch: Long,
        untilElapsed: Long,
        nowEpochMs: Long,
        nowElapsedMs: Long,
        rebooted: Boolean
    ): Long {
        if (untilEpoch <= 0L && untilElapsed <= 0L) return 0L
        val raw = if (rebooted || untilElapsed <= 0L) {
            untilEpoch - nowEpochMs
        } else {
            untilElapsed - nowElapsedMs
        }
        return raw.coerceAtLeast(0L)
    }
}
