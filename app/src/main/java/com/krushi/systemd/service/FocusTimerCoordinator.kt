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
        val eval = app.repository.syncTimerState()
        when (eval) {
            FocusEvaluation.Idle -> {
                FocusAlarmScheduler.cancelTransitionWakeup(app)
            }

            is FocusEvaluation.Running -> {
                FocusAlarmScheduler.scheduleTransitionWakeup(
                    app,
                    eval.snapshot.nextTransitionElapsedMs
                )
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
                FocusAlarmScheduler.cancelTransitionWakeup(app)
                val now = System.currentTimeMillis()
                val lateMs = now - eval.scheduledEndEpochMs
                Log.i(
                    LOG_TAG,
                    "SESSION_COMPLETE source=$sourceTag scheduledEnd=${eval.scheduledEndEpochMs} actualNotify=$now lateMs=$lateMs"
                )
                FocusNotifications.postCompletedNotification(
                    context = app,
                    focusedDurationMs = eval.focusedDurationMs,
                    postedEpochMs = now
                )
            }
        }
        return eval
    }
}
