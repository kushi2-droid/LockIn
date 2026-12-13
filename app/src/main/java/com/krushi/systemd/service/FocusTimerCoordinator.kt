package com.krushi.systemd.service

import android.content.Context
import android.util.Log
import com.krushi.systemd.LockInApplication
import com.krushi.systemd.timer.FocusEvaluation

object FocusTimerCoordinator {
    const val LOG_TAG = "LockInTimer"

    /**
     * Evaluates saved timer timestamps, handles scheduled completion or break->focus transitions,
     * reschedules transition wakeup alarm, and attempts to ensure [FocusTimerService] is running
     * when allowed by the OS. Never throws if background FGS start is blocked on Android 16.
     */
    suspend fun syncAndRecover(
        context: Context,
        sourceTag: String,
        allowServiceStart: Boolean
    ): FocusEvaluation {
        val app = context.applicationContext as LockInApplication
        app.repository.promotePendingRulesIfNeeded()
        val eval = app.repository.syncTimerState()
        val settings = app.repository.getSettings()
        when (eval) {
            FocusEvaluation.Idle -> {
                FocusAlarmScheduler.cancelTransitionWakeup(app)
                if (settings.dailyLimitMinutes > 0 && allowServiceStart) {
                    val started = FocusTimerService.tryStart(app)
                    if (!started) {
                        Log.w(
                            LOG_TAG,
                            "Background FGS start blocked in $sourceTag (daily limit monitor); will recover on next app open."
                        )
                    }
                }
            }

            is FocusEvaluation.Running -> {
                val snap = eval.snapshot
                Log.i(
                    LOG_TAG,
                    "TIMER_SYNC source=$sourceTag strict=${snap.isStrictMode} onBreak=${snap.isOnBreak} paused=${snap.isPaused} remainingMs=${snap.displayRemainingMs} nextTransitionEpochMs=${snap.nextTransitionEpochMs}"
                )
                if (snap.isPaused || snap.nextTransitionElapsedMs <= 0L) {
                    FocusAlarmScheduler.cancelTransitionWakeup(app)
                } else {
                    FocusAlarmScheduler.scheduleTransitionWakeup(
                        app,
                        snap.nextTransitionElapsedMs
                    )
                }
                if (allowServiceStart) {
                    val started = FocusTimerService.tryStart(app)
                    if (!started) {
                        Log.w(
                            LOG_TAG,
                            "Background FGS start blocked in $sourceTag; state & alarm saved, will recover on next app open."
                        )
                    }
                }
            }

            is FocusEvaluation.Completed -> {
                handleCompletedSession(app, eval, sourceTag)
                if (settings.dailyLimitMinutes > 0 && allowServiceStart) {
                    FocusTimerService.tryStart(app)
                }
            }
        }
        return eval
    }

    fun handleCompletedSession(
        context: Context,
        completed: FocusEvaluation.Completed,
        sourceTag: String
    ) {
        val app = context.applicationContext
        FocusAlarmScheduler.cancelTransitionWakeup(app)
        val now = System.currentTimeMillis()
        val lateMs = now - completed.scheduledEndEpochMs
        Log.i(
            LOG_TAG,
            "SESSION_COMPLETE source=$sourceTag scheduledEnd=${completed.scheduledEndEpochMs} actualNotify=$now lateMs=$lateMs"
        )
        FocusNotifications.postCompletedNotification(
            context = app,
            focusedDurationMs = completed.focusedDurationMs,
            postedEpochMs = now
        )
    }
}
