package com.krushi.systemd.service

import android.content.Context
import android.util.Log
import com.krushi.systemd.LockInApplication
import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.logging.DebugMonitorLogger
import com.krushi.systemd.monitor.TodayBlockedUsageReader
import com.krushi.systemd.sms.ParentSmsSender
import com.krushi.systemd.sms.SmsDispatchResult
import com.krushi.systemd.timer.FocusEvaluation
import com.krushi.systemd.timer.PauseLimitExhaustedEvent
import com.krushi.systemd.timer.PauseWarningEvent

object FocusTimerCoordinator {
    const val LOG_TAG = "LockInTimer"

    /**
     * Evaluates saved timer timestamps, handles scheduled completion, break->focus transitions,
     * pause warnings/exhaustion, reschedules transition wakeup alarm, and attempts to ensure
     * [FocusTimerService] is running when allowed by the OS. Never throws on Android 16 FGS limits.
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
        if (settings.dailyLimitMinutes > 0 && !SystemDConfig.effectiveDemoMode(settings.demoMode)) {
            syncDailyUsageFromSystemStats(app)
        }
        when (eval) {
            FocusEvaluation.Idle -> {
                FocusAlarmScheduler.cancelTransitionWakeup(app)
                if (settings.dailyLimitMinutes > 0 && allowServiceStart) {
                    val started = FocusTimerService.tryStart(app)
                    if (!started && SystemDConfig.isDebugLogEnabled) {
                        Log.w(
                            LOG_TAG,
                            "Background FGS start blocked in $sourceTag (daily limit monitor); will recover on next app open."
                        )
                    }
                }
            }

            is FocusEvaluation.Running -> {
                val snap = eval.snapshot
                if (SystemDConfig.isDebugLogEnabled) {
                    Log.i(
                        LOG_TAG,
                        "TIMER_SYNC source=$sourceTag strict=${snap.isStrictMode} onBreak=${snap.isOnBreak} paused=${snap.isPaused} pauseExhausted=${snap.isPauseExhausted} remainingMs=${snap.displayRemainingMs} pauseRemainingMs=${snap.pauseRemainingMs} nextTransitionEpochMs=${snap.nextTransitionEpochMs}"
                    )
                }
                eval.justEnteredPauseWarning?.let { event ->
                    handlePauseWarning(app, event, sourceTag)
                }
                eval.justExhaustedPauseLimit?.let { event ->
                    handlePauseLimitExhausted(app, event, sourceTag)
                }

                if (snap.nextTransitionElapsedMs <= 0L) {
                    FocusAlarmScheduler.cancelTransitionWakeup(app)
                } else {
                    FocusAlarmScheduler.scheduleTransitionWakeup(
                        app,
                        snap.nextTransitionElapsedMs
                    )
                }
                if (allowServiceStart) {
                    val started = FocusTimerService.tryStart(app)
                    if (!started && SystemDConfig.isDebugLogEnabled) {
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

    suspend fun syncDailyUsageFromSystemStats(context: Context) {
        val app = context.applicationContext as LockInApplication
        val nowEpochMs = app.deviceClock.nowEpochMs()
        app.repository.reconcileDailyUsageWithSystemStats { ruleMode, rulesByPackage ->
            TodayBlockedUsageReader.readTodayBlockedUsageMs(
                context = app,
                appsProvider = app.installedAppsProvider,
                ruleMode = ruleMode,
                rulesByPackage = rulesByPackage,
                nowEpochMs = nowEpochMs
            )
        }
    }

    fun handlePauseWarning(
        context: Context,
        event: PauseWarningEvent,
        sourceTag: String
    ) {
        val app = context.applicationContext as LockInApplication
        val now = app.deviceClock.nowEpochMs()
        val lateMs = now - event.scheduledWarningEpochMs
        if (SystemDConfig.isDebugLogEnabled) {
            Log.i(
                LOG_TAG,
                "PAUSE_WARNING source=$sourceTag scheduled=${event.scheduledWarningEpochMs} actual=$now lateMs=$lateMs remainingPauseMs=${event.pauseRemainingMs}"
            )
        }
        DebugMonitorLogger.logLifecycleEvent(
            context = app,
            epochMs = now,
            event = "PAUSE_WARNING",
            reason = "source=$sourceTag lateMs=$lateMs"
        )
        FocusNotifications.postPauseWarningNotification(
            context = app,
            pauseRemainingMs = event.pauseRemainingMs,
            postedEpochMs = now
        )
    }

    suspend fun handlePauseLimitExhausted(
        context: Context,
        event: PauseLimitExhaustedEvent,
        sourceTag: String
    ) {
        val app = context.applicationContext as LockInApplication
        val now = app.deviceClock.nowEpochMs()
        val lateMs = now - event.scheduledExpiredEpochMs
        if (SystemDConfig.isDebugLogEnabled) {
            Log.i(
                LOG_TAG,
                "PAUSE_LIMIT_EXCEEDED source=$sourceTag scheduled=${event.scheduledExpiredEpochMs} actual=$now lateMs=$lateMs pauseLimitMinutes=${event.pauseLimitMinutes}"
            )
        }
        DebugMonitorLogger.logLifecycleEvent(
            context = app,
            epochMs = now,
            event = "PAUSE_LIMIT_EXCEEDED",
            reason = "source=$sourceTag lateMs=$lateMs"
        )
        FocusNotifications.postPauseLimitExpiredNotification(
            context = app,
            pauseLimitMinutes = event.pauseLimitMinutes,
            postedEpochMs = now
        )
        dispatchSmsIfEligible(
            context = app,
            attemptEpochMs = now,
            smsKind = ParentSmsSender.SMS_KIND_PAUSE,
            pauseLimitMinutes = event.pauseLimitMinutes
        )
    }

    suspend fun dispatchSmsIfEligible(
        context: Context,
        attemptEpochMs: Long,
        smsKind: String,
        pauseLimitMinutes: Int = 0
    ) {
        val app = context.applicationContext as LockInApplication
        val req = if (smsKind == ParentSmsSender.SMS_KIND_PAUSE) {
            app.repository.tryAcquirePauseSmsDispatch(pauseLimitMinutes)
        } else {
            app.repository.tryAcquireSmsDispatch()
        } ?: return

        val kindToken = req.smsKind.lowercase()
        if (SystemDConfig.isDebugLogEnabled) {
            Log.i(
                LOG_TAG,
                "SMS_DISPATCH kind=$kindToken demo=${req.isDemo} subId=${req.preferredSubscriptionId}"
            )
        }
        DebugMonitorLogger.logSmsEvent(
            context = app,
            epochMs = attemptEpochMs,
            event = "SMS_DISPATCH",
            smsKind = kindToken
        )

        when (
            val result = ParentSmsSender.dispatchSms(
                context = app,
                destinationPhone = req.phoneNumber,
                message = req.message,
                savedSubId = req.preferredSubscriptionId,
                isDemo = req.isDemo,
                attemptEpochMs = attemptEpochMs,
                smsKind = req.smsKind
            )
        ) {
            is SmsDispatchResult.DispatchedPendingConfirmation -> {
                if (SystemDConfig.isDebugLogEnabled) {
                    Log.i(
                        LOG_TAG,
                        "SMS_QUEUED kind=$kindToken demo=${req.isDemo} usedSubId=${result.usedSubscriptionId}"
                    )
                }
                DebugMonitorLogger.logSmsEvent(
                    context = app,
                    epochMs = attemptEpochMs,
                    event = "SMS_QUEUED",
                    smsKind = kindToken,
                    reason = "subId=${result.usedSubscriptionId}"
                )
            }

            is SmsDispatchResult.FailedImmediately -> {
                if (SystemDConfig.isDebugLogEnabled) {
                    Log.w(
                        LOG_TAG,
                        "SMS_FAILED_IMMEDIATE kind=$kindToken demo=${req.isDemo} reason=${result.reason}"
                    )
                }
                DebugMonitorLogger.logSmsEvent(
                    context = app,
                    epochMs = attemptEpochMs,
                    event = "SMS_FAILED",
                    smsKind = kindToken,
                    reason = result.reason
                )
                app.repository.recordSmsSendFailed(
                    isDemo = req.isDemo,
                    reason = result.reason,
                    atEpochMs = attemptEpochMs,
                    smsKind = req.smsKind
                )
            }
        }
    }

    fun handleCompletedSession(
        context: Context,
        completed: FocusEvaluation.Completed,
        sourceTag: String
    ) {
        val app = context.applicationContext as LockInApplication
        FocusAlarmScheduler.cancelTransitionWakeup(app)
        val now = app.deviceClock.nowEpochMs()
        val lateMs = now - completed.scheduledEndEpochMs
        if (SystemDConfig.isDebugLogEnabled) {
            Log.i(
                LOG_TAG,
                "SESSION_COMPLETE source=$sourceTag scheduledEnd=${completed.scheduledEndEpochMs} actualNotify=$now lateMs=$lateMs"
            )
        }
        DebugMonitorLogger.logLifecycleEvent(
            context = app,
            epochMs = now,
            event = "SESSION_COMPLETE",
            reason = "source=$sourceTag lateMs=$lateMs"
        )
        FocusNotifications.postCompletedNotification(
            context = app,
            focusedDurationMs = completed.focusedDurationMs,
            postedEpochMs = now
        )
    }
}
