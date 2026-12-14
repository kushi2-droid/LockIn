package com.krushi.systemd.service

import android.app.ForegroundServiceStartNotAllowedException
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.krushi.systemd.LockInApplication
import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.data.model.MonitorDecision
import com.krushi.systemd.monitor.ForegroundAppMonitor
import com.krushi.systemd.overlay.ActiveLockOverlay
import com.krushi.systemd.overlay.FloatingPillController
import com.krushi.systemd.overlay.LockOverlayController
import com.krushi.systemd.permissions.PermissionChecker
import com.krushi.systemd.sms.ParentSmsSender
import com.krushi.systemd.sms.SmsDispatchResult
import com.krushi.systemd.timer.EmergencyExitMath
import com.krushi.systemd.timer.FocusEvaluation
import com.krushi.systemd.timer.FocusSessionMath
import com.krushi.systemd.timer.FocusTimerSnapshot
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class FocusTimerService : LifecycleService() {

    private lateinit var app: LockInApplication
    private lateinit var pillController: FloatingPillController
    private lateinit var lockOverlayController: LockOverlayController
    private lateinit var foregroundMonitor: ForegroundAppMonitor
    private var powerManager: PowerManager? = null
    private var loopJob: Job? = null
    private val wakeSignal = Channel<Unit>(Channel.CONFLATED)

    private var currentSnapshot: FocusTimerSnapshot? = null
    private var isDailyLimitMonitorActive: Boolean = false
    private var lastScheduledTransitionElapsedMs: Long = -1L
    private var lastNotificationKey: String? = null
    private var lastLoggedForegroundPkg: String? = null
    private var lastLoggedOverlayKey: String? = null
    private var cachedOverlayAppLabel: String? = null
    private var cachedOverlayTaskSummary: String? = null
    private var overtimeFlashCycleKey: String? = null
    private var overtimeFlashStartElapsedMs: Long = 0L
    private var overtimeFlashCompleted: Boolean = false
    private var isEmergencyExitHolding: Boolean = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF && ::foregroundMonitor.isInitialized) {
                foregroundMonitor.resetTracking()
            }
            wakeSignal.trySend(Unit)
        }
    }

    override fun onCreate() {
        super.onCreate()
        app = applicationContext as LockInApplication
        pillController = FloatingPillController(this)
        foregroundMonitor = ForegroundAppMonitor(this, app.installedAppsProvider)
        lockOverlayController = LockOverlayController(
            context = this,
            onUseBreak = {
                lifecycleScope.launch {
                    app.repository.startBreak()
                    FocusTimerCoordinator.syncAndRecover(
                        context = this@FocusTimerService,
                        sourceTag = "OverlayUseBreak",
                        allowServiceStart = false
                    )
                    wakeSignal.trySend(Unit)
                }
            },
            onUnlockAnyway = {
                lifecycleScope.launch {
                    app.repository.unlockDailyLimitAnyway()
                    lockOverlayController.hide()
                    wakeSignal.trySend(Unit)
                }
            },
            onEmergencyExit = {
                lifecycleScope.launch {
                    val status = app.repository.triggerEmergencyExit()
                    if (status.isUnlocked) {
                        FocusTimerCoordinator.syncAndRecover(
                            context = this@FocusTimerService,
                            sourceTag = "EmergencyExit",
                            allowServiceStart = false
                        )
                    }
                    lockOverlayController.hide()
                    wakeSignal.trySend(Unit)
                }
            },
            onEmergencyHoldChanged = { holding ->
                isEmergencyExitHolding = holding
                wakeSignal.trySend(Unit)
            }
        )
        powerManager = getSystemService(PowerManager::class.java)

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        ContextCompat.registerReceiver(
            this,
            screenReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        lifecycleScope.launch {
            app.isAppInForeground.collectLatest { inForeground ->
                if (inForeground) {
                    pillController.hide()
                    lockOverlayController.hide()
                    overtimeFlashStartElapsedMs = 0L
                    isEmergencyExitHolding = false
                }
                wakeSignal.trySend(Unit)
            }
        }

        lifecycleScope.launch {
            app.repository.observeTimerState().collectLatest {
                wakeSignal.trySend(Unit)
            }
        }

        lifecycleScope.launch {
            app.repository.observeSettings().collectLatest {
                wakeSignal.trySend(Unit)
            }
        }

        lifecycleScope.launch {
            app.isProofCaptureInProgress.collectLatest {
                wakeSignal.trySend(Unit)
            }
        }

        lifecycleScope.launch {
            app.proofVerifiedUntilElapsedMs.collectLatest {
                wakeSignal.trySend(Unit)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val startedForeground = startForegroundSafely(
            FocusNotifications.buildOngoingNotification(
                context = this,
                snapshot = currentSnapshot,
                dailyLimitActive = currentSnapshot == null
            )
        )
        if (!startedForeground) {
            stopSelf()
            return START_NOT_STICKY
        }

        ensureLoopRunning()
        wakeSignal.trySend(Unit)
        return START_STICKY
    }

    private fun ensureLoopRunning() {
        if (loopJob?.isActive == true) return
        loopJob = lifecycleScope.launch {
            while (true) {
                var eval = app.repository.syncTimerState()
                val settings = app.repository.getSettings()
                val effectiveDemo = SystemDConfig.effectiveDemoMode(settings.demoMode)
                val dailyLimitActive = settings.dailyLimitMinutes > 0
                isDailyLimitMonitorActive = dailyLimitActive
                val nowElapsedLoop = app.deviceClock.nowElapsedMs()
                val proofBannerRemainingMs =
                    (app.proofVerifiedUntilElapsedMs.value - nowElapsedLoop).coerceAtLeast(0L)

                if (eval is FocusEvaluation.Completed) {
                    pillController.hide()
                    lockOverlayController.hide()
                    currentSnapshot = null
                    FocusTimerCoordinator.handleCompletedSession(
                        context = this@FocusTimerService,
                        completed = eval,
                        sourceTag = "FocusTimerService"
                    )
                    if (!dailyLimitActive && proofBannerRemainingMs <= 0L) {
                        app.repository.flushPendingOvertime()
                        stopServiceCleanly()
                        break
                    }
                    eval = FocusEvaluation.Idle
                }

                if (eval is FocusEvaluation.Idle) {
                    currentSnapshot = null
                    if (lastScheduledTransitionElapsedMs != 0L) {
                        lastScheduledTransitionElapsedMs = 0L
                        FocusAlarmScheduler.cancelTransitionWakeup(this@FocusTimerService)
                    }
                    if (!dailyLimitActive && proofBannerRemainingMs <= 0L) {
                        app.repository.flushPendingOvertime()
                        pillController.hide()
                        lockOverlayController.hide()
                        stopServiceCleanly()
                        break
                    }
                }

                val snapshot = (eval as? FocusEvaluation.Running)?.snapshot
                if (snapshot != null) {
                    val previousSnapshot = currentSnapshot
                    currentSnapshot = snapshot
                    if (previousSnapshot != null && previousSnapshot.isOnBreak != snapshot.isOnBreak) {
                        val event = if (snapshot.isOnBreak) "BREAK_START" else "BREAK_END"
                        Log.i(
                            FocusTimerCoordinator.LOG_TAG,
                            "$event source=FocusTimerService remainingFocusMs=${snapshot.focusRemainingMs}"
                        )
                    }

                    if (snapshot.isPaused || snapshot.nextTransitionElapsedMs <= 0L) {
                        if (lastScheduledTransitionElapsedMs != 0L) {
                            lastScheduledTransitionElapsedMs = 0L
                            FocusAlarmScheduler.cancelTransitionWakeup(this@FocusTimerService)
                        }
                    } else if (lastScheduledTransitionElapsedMs != snapshot.nextTransitionElapsedMs) {
                        lastScheduledTransitionElapsedMs = snapshot.nextTransitionElapsedMs
                        FocusAlarmScheduler.scheduleTransitionWakeup(
                            this@FocusTimerService,
                            snapshot.nextTransitionElapsedMs
                        )
                    }
                }

                val isInteractive = powerManager?.isInteractive != false
                if (!isInteractive) {
                    foregroundMonitor.resetTracking()
                    app.repository.flushPendingOvertime()
                    pillController.hide()
                    lockOverlayController.hide()
                    overtimeFlashStartElapsedMs = 0L
                    isEmergencyExitHolding = false
                    updateOngoingNotificationIfNeeded(snapshot, dailyLimitActive)

                    if (snapshot != null && !snapshot.isPaused) {
                        val remaining = snapshot.displayRemainingMs.coerceAtLeast(1L)
                        val waitMs = remaining.coerceIn(1_000L, 60_000L)
                        withTimeoutOrNull(waitMs) {
                            wakeSignal.receive()
                        }
                    } else {
                        wakeSignal.receive()
                    }
                    continue
                }

                val nowMs = app.deviceClock.nowEpochMs()
                val isHardBlockingShowing = lockOverlayController.isBlockingLockShowing
                val pollResult = foregroundMonitor.poll(
                    nowEpochMs = nowMs,
                    attributeElapsed = !isHardBlockingShowing && !app.isAppInForeground.value
                )

                val decision = if (pollResult != null) {
                    val fgPkg = pollResult.currentPackage
                    if (fgPkg != lastLoggedForegroundPkg) {
                        lastLoggedForegroundPkg = fgPkg
                        Log.i(FocusTimerCoordinator.LOG_TAG, "FG_SWITCH pkg=$fgPkg")
                    }
                    val fgMeta = fgPkg?.let { foregroundMonitor.resolvePackageMetadata(it) }
                    app.repository.evaluateForegroundAndRecordUsage(
                        foregroundPackage = fgPkg,
                        foregroundHasLauncherIcon = fgMeta?.hasLauncherIcon ?: false,
                        alwaysAllowedPackages = foregroundMonitor.alwaysAllowedPackages(
                            nowEpochMs = nowMs,
                            includeProofUploadApps = app.isProofCaptureInProgress.value
                        ),
                        attributionDeltasMs = pollResult.attributionDeltasMs
                    )
                } else {
                    MonitorDecision.AllowUnmonitored
                }

                when (decision) {
                    is MonitorDecision.ShowFocusLock -> {
                        overtimeFlashStartElapsedMs = 0L
                        isEmergencyExitHolding = false
                        val overlayKey = "FocusLock:${decision.packageName}"
                        val overlayChanged = lastLoggedOverlayKey != overlayKey
                        if (overlayChanged) {
                            lastLoggedOverlayKey = overlayKey
                            cachedOverlayAppLabel = foregroundMonitor.resolvePackageMetadata(decision.packageName).label
                            cachedOverlayTaskSummary = app.repository.getSessionTaskSummary()
                            Log.i(FocusTimerCoordinator.LOG_TAG, "OVERLAY_SHOW $overlayKey")
                        }
                        val appLabel = cachedOverlayAppLabel
                            ?: foregroundMonitor.resolvePackageMetadata(decision.packageName).label
                        val activeTaskTitle = cachedOverlayTaskSummary
                        pillController.hide()
                        lockOverlayController.showOrUpdate(
                            ActiveLockOverlay.FocusLock(
                                packageName = decision.packageName,
                                appName = appLabel,
                                snapshot = decision.snapshot,
                                activeTaskTitle = activeTaskTitle,
                                emergencyStatus = decision.emergencyStatus
                            )
                        )
                    }

                    is MonitorDecision.ShowLimitReached -> {
                        if (decision.shouldAttemptSms) {
                            attemptParentSmsDispatch(nowMs)
                        }
                        overtimeFlashStartElapsedMs = 0L
                        isEmergencyExitHolding = false
                        val overlayKey = "LimitReached:${decision.packageName}:${decision.allowUnlockAnyway}"
                        if (lastLoggedOverlayKey != overlayKey) {
                            lastLoggedOverlayKey = overlayKey
                            cachedOverlayAppLabel = foregroundMonitor.resolvePackageMetadata(decision.packageName).label
                            Log.i(FocusTimerCoordinator.LOG_TAG, "OVERLAY_SHOW $overlayKey")
                        }
                        val appLabel = cachedOverlayAppLabel
                            ?: foregroundMonitor.resolvePackageMetadata(decision.packageName).label
                        pillController.hide()
                        lockOverlayController.showOrUpdate(
                            ActiveLockOverlay.LimitReached(
                                packageName = decision.packageName,
                                appName = appLabel,
                                usedMs = decision.usedMs,
                                limitMs = decision.limitMs,
                                overtimeMs = decision.overtimeMs,
                                allowUnlockAnyway = decision.allowUnlockAnyway,
                                emergencyStatus = decision.emergencyStatus
                            )
                        )
                    }

                    is MonitorDecision.AllowOvertimeUnlocked -> {
                        val warning = decision.warningState
                        val lockInOnTop = app.isAppInForeground.value ||
                            pollResult?.currentPackage == packageName
                        if (!warning.isOvertimeWarningActive) {
                            overtimeFlashCycleKey = null
                            overtimeFlashStartElapsedMs = 0L
                            overtimeFlashCompleted = false
                            isEmergencyExitHolding = false
                            clearOverlayIfActive()
                            val remainingVerified =
                                (app.proofVerifiedUntilElapsedMs.value - app.deviceClock.nowElapsedMs()).coerceAtLeast(0L)
                            when {
                                lockInOnTop -> pillController.hide()
                                remainingVerified > 0L -> pillController.showVerified()
                                snapshot != null -> pillController.showOrUpdate(snapshot)
                                else -> pillController.hide()
                            }
                        } else if (lockInOnTop) {
                            overtimeFlashStartElapsedMs = 0L
                            isEmergencyExitHolding = false
                            clearOverlayIfActive()
                            pillController.hide()
                        } else {
                            val cycleKey = "${app.repository.todayDate()}:$effectiveDemo"
                            if (overtimeFlashCycleKey != cycleKey) {
                                overtimeFlashCycleKey = cycleKey
                                overtimeFlashStartElapsedMs = 0L
                                overtimeFlashCompleted = false
                            }
                            val nowElapsed = app.deviceClock.nowElapsedMs()
                            if (!overtimeFlashCompleted) {
                                if (overtimeFlashStartElapsedMs == 0L) {
                                    overtimeFlashStartElapsedMs = nowElapsed
                                    Log.i(
                                        FocusTimerCoordinator.LOG_TAG,
                                        "OVERTIME_WARNING_SHOW pkg=${decision.packageName} overtimeMs=${decision.overtimeMs} demo=$effectiveDemo"
                                    )
                                }
                                val flashElapsed = (nowElapsed - overtimeFlashStartElapsedMs).coerceAtLeast(0L)
                                if (flashElapsed < SystemDConfig.OVERTIME_WARNING_FLASH_MS || isEmergencyExitHolding) {
                                    val overlayKey = "OvertimeWarning:${decision.packageName}"
                                    if (lastLoggedOverlayKey != overlayKey) {
                                        lastLoggedOverlayKey = overlayKey
                                        cachedOverlayAppLabel = foregroundMonitor.resolvePackageMetadata(decision.packageName).label
                                    }
                                    val appLabel = cachedOverlayAppLabel
                                        ?: foregroundMonitor.resolvePackageMetadata(decision.packageName).label
                                    val timer = app.repository.getTimerState()
                                    val emergencyStatus = EmergencyExitMath.evaluate(
                                        state = timer,
                                        nowEpochMs = nowMs,
                                        nowElapsedMs = nowElapsed,
                                        currentBootCount = app.deviceClock.bootCount()
                                    )
                                    pillController.hide()
                                    lockOverlayController.showOrUpdate(
                                        ActiveLockOverlay.OvertimeWarning(
                                            packageName = decision.packageName,
                                            appName = appLabel,
                                            warningState = warning,
                                            emergencyStatus = emergencyStatus
                                        )
                                    )
                                } else {
                                    overtimeFlashCompleted = true
                                    Log.i(
                                        FocusTimerCoordinator.LOG_TAG,
                                        "OVERTIME_WARNING_SHRINK pkg=${decision.packageName} overtimeMs=${decision.overtimeMs}"
                                    )
                                    clearOverlayIfActive()
                                    pillController.showWarning(warning)
                                }
                            } else {
                                clearOverlayIfActive()
                                pillController.showWarning(warning)
                            }
                        }
                    }

                    MonitorDecision.AllowUnmonitored,
                    is MonitorDecision.AllowCountingDailyUsage -> {
                        overtimeFlashStartElapsedMs = 0L
                        isEmergencyExitHolding = false
                        clearOverlayIfActive()
                        val lockInOnTop = app.isAppInForeground.value ||
                            pollResult?.currentPackage == packageName
                        val remainingVerified =
                            (app.proofVerifiedUntilElapsedMs.value - app.deviceClock.nowElapsedMs()).coerceAtLeast(0L)
                        when {
                            lockInOnTop -> pillController.hide()
                            remainingVerified > 0L -> pillController.showVerified()
                            snapshot != null -> pillController.showOrUpdate(snapshot)
                            else -> pillController.hide()
                        }
                    }
                }

                updateOngoingNotificationIfNeeded(snapshot, dailyLimitActive)

                val hasUsagePermission = PermissionChecker.hasUsageStatsPermission(this@FocusTimerService)
                val shouldPollFast = hasUsagePermission &&
                    (dailyLimitActive || (snapshot != null && !snapshot.isOnBreak))
                val proofVerifiedLeftMs =
                    (app.proofVerifiedUntilElapsedMs.value - app.deviceClock.nowElapsedMs()).coerceAtLeast(0L)
                val waitMs = when {
                    proofVerifiedLeftMs > 0L -> proofVerifiedLeftMs.coerceAtMost(SystemDConfig.MONITOR_POLL_INTERVAL_MS)
                    shouldPollFast -> SystemDConfig.MONITOR_POLL_INTERVAL_MS
                    snapshot != null && !snapshot.isPaused -> {
                        val remaining = snapshot.displayRemainingMs.coerceAtLeast(1L)
                        val mod = remaining % 1_000L
                        val untilNextSecond = if (mod == 0L) 1_000L else mod
                        (untilNextSecond + 25L).coerceAtMost(remaining + 25L)
                    }
                    snapshot != null -> 60_000L
                    else -> 60_000L
                }
                withTimeoutOrNull(waitMs) {
                    wakeSignal.receive()
                }
            }
        }
    }

    private fun clearOverlayIfActive() {
        if (lastLoggedOverlayKey != null) {
            Log.i(FocusTimerCoordinator.LOG_TAG, "OVERLAY_HIDE prev=$lastLoggedOverlayKey")
            lastLoggedOverlayKey = null
            cachedOverlayAppLabel = null
            cachedOverlayTaskSummary = null
        }
        lockOverlayController.hide()
    }

    private suspend fun attemptParentSmsDispatch(attemptEpochMs: Long) {
        val req = app.repository.tryAcquireSmsDispatch() ?: return
        Log.i(
            FocusTimerCoordinator.LOG_TAG,
            "SMS_DISPATCH demo=${req.isDemo} subId=${req.preferredSubscriptionId}"
        )
        when (
            val result = ParentSmsSender.dispatchSms(
                context = this@FocusTimerService,
                destinationPhone = req.phoneNumber,
                message = req.message,
                savedSubId = req.preferredSubscriptionId,
                isDemo = req.isDemo,
                attemptEpochMs = attemptEpochMs
            )
        ) {
            is SmsDispatchResult.DispatchedPendingConfirmation -> {
                Log.i(
                    FocusTimerCoordinator.LOG_TAG,
                    "SMS_QUEUED demo=${req.isDemo} usedSubId=${result.usedSubscriptionId}"
                )
            }

            is SmsDispatchResult.FailedImmediately -> {
                Log.w(
                    FocusTimerCoordinator.LOG_TAG,
                    "SMS_FAILED_IMMEDIATE demo=${req.isDemo} reason=${result.reason}"
                )
                app.repository.recordSmsSendFailed(
                    isDemo = req.isDemo,
                    reason = result.reason,
                    atEpochMs = attemptEpochMs
                )
            }
        }
    }

    private fun updateOngoingNotificationIfNeeded(
        snapshot: FocusTimerSnapshot?,
        dailyLimitActive: Boolean
    ) {
        val displaySeconds = snapshot?.let { FocusSessionMath.ceilSeconds(it.displayRemainingMs) } ?: -1L
        val key = "${snapshot?.isOnBreak}:${snapshot?.isPaused}:${snapshot?.isStrictMode}:$displaySeconds:${snapshot?.breaksRemaining}:$dailyLimitActive"
        if (key == lastNotificationKey) return
        lastNotificationKey = key

        if (!PermissionChecker.hasNotificationPermission(this)) return
        try {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            nm.notify(
                FocusNotifications.NOTIFICATION_ONGOING_ID,
                FocusNotifications.buildOngoingNotification(this, snapshot, dailyLimitActive)
            )
        } catch (_: SecurityException) {
            // Safe ignore if notification permission is missing.
        }
    }

    private fun startForegroundSafely(notification: android.app.Notification): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    FocusNotifications.NOTIFICATION_ONGOING_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(
                    FocusNotifications.NOTIFICATION_ONGOING_ID,
                    notification
                )
            }
            true
        } catch (e: Exception) {
            Log.w(FocusTimerCoordinator.LOG_TAG, "startForeground failed: ${e.javaClass.simpleName}")
            false
        }
    }

    private fun stopServiceCleanly() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        Log.i(FocusTimerCoordinator.LOG_TAG, "SERVICE_TASK_REMOVED")
        if (currentSnapshot != null || isDailyLimitMonitorActive) {
            tryStart(applicationContext)
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        loopJob?.cancel()
        runCatching { unregisterReceiver(screenReceiver) }
        lockOverlayController.hide()
        pillController.hide()
        if (::foregroundMonitor.isInitialized) {
            foregroundMonitor.resetTracking()
        }
        super.onDestroy()
    }

    companion object {
        fun tryStart(context: Context): Boolean {
            val appContext = context.applicationContext
            val intent = Intent(appContext, FocusTimerService::class.java)
            return try {
                ContextCompat.startForegroundService(appContext, intent)
                true
            } catch (e: Exception) {
                val blockedByAndroid = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    e is ForegroundServiceStartNotAllowedException
                Log.w(
                    FocusTimerCoordinator.LOG_TAG,
                    "startForegroundService blocked/failed (fgsBlocked=$blockedByAndroid): ${e.javaClass.simpleName}"
                )
                false
            }
        }
    }
}
