package com.krushi.systemd.service

import android.app.ForegroundServiceStartNotAllowedException
import android.app.KeyguardManager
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
import com.krushi.systemd.apps.AlwaysAllowedApps
import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.data.model.MonitorDecision
import com.krushi.systemd.logging.DebugMonitorLogger
import com.krushi.systemd.monitor.ForegroundAppMonitor
import com.krushi.systemd.overlay.ActiveLockOverlay
import com.krushi.systemd.overlay.FloatingPillController
import com.krushi.systemd.overlay.LockOverlayController
import com.krushi.systemd.permissions.PermissionChecker
import com.krushi.systemd.sms.ParentSmsSender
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
    private var keyguardManager: KeyguardManager? = null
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
    private var pinnedLockOverlay: ActiveLockOverlay? = null
    private var lastBouncedEntryTimestampMs: Long = 0L
    private var lastBouncedPackage: String? = null
    private var lastBounceElapsedMs: Long = 0L
    private var lastLoggedEntryTimestampMs: Long = 0L
    private var cachedLaunchers: Set<String> = emptySet()
    private var hasLoggedServiceStart: Boolean = false
    private var hasLoggedServiceStop: Boolean = false
    private var lastSystemUsageSyncElapsedMs: Long = 0L
    private var lastSystemUsageSyncDate: String? = null

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                lastSystemUsageSyncElapsedMs = 0L
                if (::foregroundMonitor.isInitialized) {
                    foregroundMonitor.resetTracking()
                }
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
            },
            onUserDismissed = {
                pinnedLockOverlay = null
                lastLoggedOverlayKey = null
            }
        )
        powerManager = getSystemService(PowerManager::class.java)
        keyguardManager = getSystemService(KeyguardManager::class.java)
        cachedLaunchers = AlwaysAllowedApps.resolveLaunchers(this)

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
                    pinnedLockOverlay = null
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

        if (!hasLoggedServiceStart) {
            hasLoggedServiceStart = true
            hasLoggedServiceStop = false
            DebugMonitorLogger.logLifecycleEvent(
                context = this,
                epochMs = app.deviceClock.nowEpochMs(),
                event = "SERVICE_START"
            )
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
                (eval as? FocusEvaluation.Running)?.justEnteredPauseWarning?.let { event ->
                    FocusTimerCoordinator.handlePauseWarning(this@FocusTimerService, event, "FocusTimerService")
                }
                (eval as? FocusEvaluation.Running)?.justExhaustedPauseLimit?.let { event ->
                    FocusTimerCoordinator.handlePauseLimitExhausted(this@FocusTimerService, event, "FocusTimerService")
                }
                val settings = app.repository.getSettings()
                val effectiveDemo = SystemDConfig.effectiveDemoMode(settings.demoMode)
                val dailyLimitActive = settings.dailyLimitMinutes > 0
                isDailyLimitMonitorActive = dailyLimitActive
                val nowElapsedLoop = app.deviceClock.nowElapsedMs()
                val proofBannerRemainingMs =
                    (app.proofVerifiedUntilElapsedMs.value - nowElapsedLoop).coerceAtLeast(0L)

                if (eval is FocusEvaluation.Completed) {
                    pinnedLockOverlay = null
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
                    if (pinnedLockOverlay is ActiveLockOverlay.FocusLock) {
                        pinnedLockOverlay = null
                    }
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
                        if (SystemDConfig.isDebugLogEnabled) {
                            Log.i(
                                FocusTimerCoordinator.LOG_TAG,
                                "$event source=FocusTimerService remainingFocusMs=${snapshot.focusRemainingMs}"
                            )
                        }
                        DebugMonitorLogger.logLifecycleEvent(
                            context = this@FocusTimerService,
                            epochMs = app.deviceClock.nowEpochMs(),
                            event = event
                        )
                    }
                    val pauseChanged = if (previousSnapshot == null) {
                        snapshot.isPaused
                    } else {
                        previousSnapshot.isPaused != snapshot.isPaused
                    }
                    if (pauseChanged) {
                        val pauseEvent = if (snapshot.isPaused) "PAUSE" else "RESUME"
                        if (SystemDConfig.isDebugLogEnabled) {
                            Log.i(
                                FocusTimerCoordinator.LOG_TAG,
                                "$pauseEvent source=FocusTimerService pauseRemainingMs=${snapshot.pauseRemainingMs}"
                            )
                        }
                        DebugMonitorLogger.logLifecycleEvent(
                            context = this@FocusTimerService,
                            epochMs = app.deviceClock.nowEpochMs(),
                            event = pauseEvent,
                            reason = "pauseRemainingMs=${snapshot.pauseRemainingMs}"
                        )
                    }
                    if (snapshot.isOnBreak && pinnedLockOverlay is ActiveLockOverlay.FocusLock) {
                        pinnedLockOverlay = null
                    }

                    if (snapshot.nextTransitionElapsedMs <= 0L) {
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
                    lastSystemUsageSyncElapsedMs = 0L
                    foregroundMonitor.resetTracking()
                    app.repository.flushPendingOvertime()
                    pinnedLockOverlay = null
                    pillController.hide()
                    lockOverlayController.hide()
                    overtimeFlashStartElapsedMs = 0L
                    isEmergencyExitHolding = false
                    updateOngoingNotificationIfNeeded(snapshot, dailyLimitActive)

                    val sleepUntilTransitionMs = snapshot?.nextTransitionElapsedMs
                        ?.takeIf { it > 0L }
                        ?.let { (it - app.deviceClock.nowElapsedMs()).coerceAtLeast(1L) }
                    if (sleepUntilTransitionMs != null) {
                        val waitMs = sleepUntilTransitionMs.coerceIn(250L, 60_000L)
                        withTimeoutOrNull(waitMs) {
                            wakeSignal.receive()
                        }
                    } else if (proofBannerRemainingMs > 0L) {
                        withTimeoutOrNull(proofBannerRemainingMs) {
                            wakeSignal.receive()
                        }
                    } else {
                        wakeSignal.receive()
                    }
                    continue
                }

                if (keyguardManager?.isKeyguardLocked == true) {
                    pinnedLockOverlay = null
                    clearOverlayIfActive()
                    pillController.hide()
                    DebugMonitorLogger.logStateChangeIfNeeded(
                        context = this@FocusTimerService,
                        epochMs = app.deviceClock.nowEpochMs(),
                        packageName = null,
                        className = null,
                        lockShown = false,
                        reason = "keyguard_locked"
                    )
                    updateOngoingNotificationIfNeeded(snapshot, dailyLimitActive)
                    withTimeoutOrNull(SystemDConfig.MONITOR_POLL_INTERVAL_MS) {
                        wakeSignal.receive()
                    }
                    continue
                }

                val nowMs = app.deviceClock.nowEpochMs()
                val nowElapsed = app.deviceClock.nowElapsedMs()
                val today = app.repository.todayDate()
                if (
                    dailyLimitActive &&
                    !effectiveDemo &&
                    (
                        lastSystemUsageSyncElapsedMs == 0L ||
                            lastSystemUsageSyncDate != today ||
                            (nowElapsed - lastSystemUsageSyncElapsedMs) >= SystemDConfig.SYSTEM_USAGE_RECONCILE_INTERVAL_MS
                        )
                ) {
                    FocusTimerCoordinator.syncDailyUsageFromSystemStats(this@FocusTimerService)
                    lastSystemUsageSyncElapsedMs = nowElapsed
                    lastSystemUsageSyncDate = today
                }
                val isHardBlockingShowing = lockOverlayController.isBlockingLockShowing
                val pollResult = foregroundMonitor.poll(
                    nowEpochMs = nowMs,
                    attributeElapsed = !isHardBlockingShowing && !app.isAppInForeground.value
                )

                val includeProofApps = app.isProofCaptureInProgress.value
                val alwaysAllowed = foregroundMonitor.alwaysAllowedPackages(
                    nowEpochMs = nowMs,
                    includeProofUploadApps = includeProofApps
                )

                val pollEval = if (pollResult != null) {
                    val fgPkg = pollResult.currentPackage
                    if (fgPkg != lastLoggedForegroundPkg) {
                        lastLoggedForegroundPkg = fgPkg
                        if (SystemDConfig.isDebugLogEnabled) {
                            Log.i(FocusTimerCoordinator.LOG_TAG, "FG_SWITCH pkg=$fgPkg")
                        }
                    }
                    val fgMeta = fgPkg?.let { foregroundMonitor.resolvePackageMetadata(it) }
                    app.repository.evaluateForegroundPoll(
                        foregroundPackage = fgPkg,
                        foregroundClassName = pollResult.currentClassName,
                        foregroundHasLauncherIcon = fgMeta?.hasLauncherIcon ?: false,
                        alwaysAllowedPackages = alwaysAllowed,
                        attributionDeltasMs = pollResult.attributionDeltasMs,
                        newlyResumedEntries = pollResult.newlyResumedEntries,
                        entryHasLauncherIcon = { pkg ->
                            foregroundMonitor.resolvePackageMetadata(pkg).hasLauncherIcon
                        }
                    )
                } else {
                    null
                }

                pollEval?.pauseWarningEvent?.let { event ->
                    FocusTimerCoordinator.handlePauseWarning(this@FocusTimerService, event, "FocusTimerService")
                }
                pollEval?.pauseExhaustedEvent?.let { event ->
                    FocusTimerCoordinator.handlePauseLimitExhausted(this@FocusTimerService, event, "FocusTimerService")
                }

                val decision = pollEval?.decision ?: MonitorDecision.AllowUnmonitored
                val currentPkg = pollResult?.currentPackage
                val currentCls = pollResult?.currentClassName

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
                            if (SystemDConfig.isDebugLogEnabled) {
                                Log.i(FocusTimerCoordinator.LOG_TAG, "OVERLAY_SHOW $overlayKey")
                            }
                        }
                        val appLabel = cachedOverlayAppLabel
                            ?: foregroundMonitor.resolvePackageMetadata(decision.packageName).label
                        val overlay = ActiveLockOverlay.FocusLock(
                            packageName = decision.packageName,
                            appName = appLabel,
                            snapshot = decision.snapshot,
                            activeTaskTitle = cachedOverlayTaskSummary,
                            emergencyStatus = decision.emergencyStatus
                        )
                        val entryTs = pollEval?.triggeredEntryTimestampMs ?: 0L
                        val entryCls = pollEval?.triggeredEntryClassName ?: currentCls
                        if (entryTs > 0L && entryTs != lastLoggedEntryTimestampMs) {
                            lastLoggedEntryTimestampMs = entryTs
                            DebugMonitorLogger.logEntryTrigger(
                                context = this@FocusTimerService,
                                epochMs = nowMs,
                                packageName = decision.packageName,
                                className = entryCls,
                                lockShown = true,
                                reason = if (decision.snapshot.isPaused) "focus_lock_paused" else "focus_lock"
                            )
                        }
                        val isNewEntry = entryTs > 0L && entryTs != lastBouncedEntryTimestampMs
                        val shouldBounceHome = isNewEntry ||
                            lastBouncedPackage != decision.packageName ||
                            (currentPkg == decision.packageName && (nowElapsed - lastBounceElapsedMs) >= 350L)
                        if (shouldBounceHome) {
                            if (isNewEntry) lastBouncedEntryTimestampMs = entryTs
                            lastBouncedPackage = decision.packageName
                            lastBounceElapsedMs = nowElapsed
                            lockOverlayController.sendHomeOnly()
                        }
                        pinnedLockOverlay = overlay
                        pillController.hide()
                        lockOverlayController.showOrUpdate(overlay)
                        DebugMonitorLogger.logStateChangeIfNeeded(
                            context = this@FocusTimerService,
                            epochMs = nowMs,
                            packageName = decision.packageName,
                            className = entryCls,
                            lockShown = true,
                            reason = if (decision.snapshot.isPaused) "focus_lock_paused" else "focus_lock"
                        )
                    }

                    is MonitorDecision.ShowLimitReached -> {
                        if (decision.shouldAttemptSms) {
                            FocusTimerCoordinator.dispatchSmsIfEligible(
                                context = this@FocusTimerService,
                                attemptEpochMs = nowMs,
                                smsKind = ParentSmsSender.SMS_KIND_OVERTIME
                            )
                        }
                        overtimeFlashStartElapsedMs = 0L
                        isEmergencyExitHolding = false
                        val overlayKey = "LimitReached:${decision.packageName}:${decision.allowUnlockAnyway}"
                        if (lastLoggedOverlayKey != overlayKey) {
                            lastLoggedOverlayKey = overlayKey
                            cachedOverlayAppLabel = foregroundMonitor.resolvePackageMetadata(decision.packageName).label
                            if (SystemDConfig.isDebugLogEnabled) {
                                Log.i(FocusTimerCoordinator.LOG_TAG, "OVERLAY_SHOW $overlayKey")
                            }
                        }
                        val appLabel = cachedOverlayAppLabel
                            ?: foregroundMonitor.resolvePackageMetadata(decision.packageName).label
                        val overlay = ActiveLockOverlay.LimitReached(
                            packageName = decision.packageName,
                            appName = appLabel,
                            usedMs = decision.usedMs,
                            limitMs = decision.limitMs,
                            overtimeMs = decision.overtimeMs,
                            allowUnlockAnyway = decision.allowUnlockAnyway,
                            emergencyStatus = decision.emergencyStatus
                        )
                        val reasonTag = if (decision.allowUnlockAnyway) "daily_limit_reached" else "overtime_limit_locked"
                        val entryTs = pollEval?.triggeredEntryTimestampMs ?: 0L
                        val entryCls = pollEval?.triggeredEntryClassName ?: currentCls
                        if (entryTs > 0L && entryTs != lastLoggedEntryTimestampMs) {
                            lastLoggedEntryTimestampMs = entryTs
                            DebugMonitorLogger.logEntryTrigger(
                                context = this@FocusTimerService,
                                epochMs = nowMs,
                                packageName = decision.packageName,
                                className = entryCls,
                                lockShown = true,
                                reason = reasonTag
                            )
                        }
                        val isNewEntry = entryTs > 0L && entryTs != lastBouncedEntryTimestampMs
                        val shouldBounceHome = isNewEntry ||
                            lastBouncedPackage != decision.packageName ||
                            (currentPkg == decision.packageName && (nowElapsed - lastBounceElapsedMs) >= 350L)
                        if (shouldBounceHome) {
                            if (isNewEntry) lastBouncedEntryTimestampMs = entryTs
                            lastBouncedPackage = decision.packageName
                            lastBounceElapsedMs = nowElapsed
                            lockOverlayController.sendHomeOnly()
                        }
                        pinnedLockOverlay = overlay
                        pillController.hide()
                        lockOverlayController.showOrUpdate(overlay)
                        DebugMonitorLogger.logStateChangeIfNeeded(
                            context = this@FocusTimerService,
                            epochMs = nowMs,
                            packageName = decision.packageName,
                            className = entryCls,
                            lockShown = true,
                            reason = reasonTag
                        )
                    }

                    is MonitorDecision.AllowOvertimeUnlocked -> {
                        pinnedLockOverlay = null
                        lastBouncedPackage = null
                        val warning = decision.warningState
                        val lockInOnTop = app.isAppInForeground.value || currentPkg == packageName
                        if (!warning.isOvertimeWarningActive) {
                            overtimeFlashCycleKey = null
                            overtimeFlashStartElapsedMs = 0L
                            overtimeFlashCompleted = false
                            isEmergencyExitHolding = false
                            clearOverlayIfActive()
                            val remainingVerified =
                                (app.proofVerifiedUntilElapsedMs.value - nowElapsed).coerceAtLeast(0L)
                            when {
                                lockInOnTop -> pillController.hide()
                                remainingVerified > 0L -> pillController.showVerified()
                                snapshot != null -> pillController.showOrUpdate(snapshot)
                                else -> pillController.hide()
                            }
                            DebugMonitorLogger.logStateChangeIfNeeded(
                                context = this@FocusTimerService,
                                epochMs = nowMs,
                                packageName = decision.packageName,
                                className = currentCls,
                                lockShown = false,
                                reason = "overtime_unlocked_counting"
                            )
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
                            if (!overtimeFlashCompleted) {
                                if (overtimeFlashStartElapsedMs == 0L) {
                                    overtimeFlashStartElapsedMs = nowElapsed
                                    if (SystemDConfig.isDebugLogEnabled) {
                                        Log.i(
                                            FocusTimerCoordinator.LOG_TAG,
                                            "OVERTIME_WARNING_SHOW pkg=${decision.packageName} overtimeMs=${decision.overtimeMs} demo=$effectiveDemo"
                                        )
                                    }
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
                                    DebugMonitorLogger.logStateChangeIfNeeded(
                                        context = this@FocusTimerService,
                                        epochMs = nowMs,
                                        packageName = decision.packageName,
                                        className = currentCls,
                                        lockShown = true,
                                        reason = "overtime_warning_5s"
                                    )
                                } else {
                                    overtimeFlashCompleted = true
                                    if (SystemDConfig.isDebugLogEnabled) {
                                        Log.i(
                                            FocusTimerCoordinator.LOG_TAG,
                                            "OVERTIME_WARNING_SHRINK pkg=${decision.packageName} overtimeMs=${decision.overtimeMs}"
                                        )
                                    }
                                    clearOverlayIfActive()
                                    pillController.showWarning(warning)
                                    DebugMonitorLogger.logStateChangeIfNeeded(
                                        context = this@FocusTimerService,
                                        epochMs = nowMs,
                                        packageName = decision.packageName,
                                        className = currentCls,
                                        lockShown = false,
                                        reason = "overtime_warning_pill"
                                    )
                                }
                            } else {
                                clearOverlayIfActive()
                                pillController.showWarning(warning)
                                DebugMonitorLogger.logStateChangeIfNeeded(
                                    context = this@FocusTimerService,
                                    epochMs = nowMs,
                                    packageName = decision.packageName,
                                    className = currentCls,
                                    lockShown = false,
                                    reason = "overtime_warning_pill"
                                )
                            }
                        }
                    }

                    MonitorDecision.AllowUnmonitored,
                    is MonitorDecision.AllowCountingDailyUsage -> {
                        overtimeFlashStartElapsedMs = 0L
                        isEmergencyExitHolding = false
                        val lockInOnTop = app.isAppInForeground.value || currentPkg == packageName
                        val pinned = pinnedLockOverlay
                        val isProtectedForeground = currentPkg != null && currentPkg !in cachedLaunchers
                        val activePinned = if (
                            pinned != null &&
                            !lockInOnTop &&
                            !isProtectedForeground &&
                            pollEval?.emergencyStatus?.isUnlocked != true &&
                            when (pinned) {
                                is ActiveLockOverlay.FocusLock -> snapshot != null && !snapshot.isOnBreak
                                is ActiveLockOverlay.LimitReached -> true
                                is ActiveLockOverlay.OvertimeWarning -> false
                            }
                        ) {
                            pinned
                        } else {
                            null
                        }

                        if (activePinned != null) {
                            val refreshed = when (activePinned) {
                                is ActiveLockOverlay.FocusLock -> activePinned.copy(
                                    snapshot = snapshot ?: activePinned.snapshot,
                                    emergencyStatus = pollEval?.emergencyStatus ?: activePinned.emergencyStatus
                                )
                                is ActiveLockOverlay.LimitReached -> activePinned.copy(
                                    emergencyStatus = pollEval?.emergencyStatus ?: activePinned.emergencyStatus
                                )
                                is ActiveLockOverlay.OvertimeWarning -> activePinned
                            }
                            pinnedLockOverlay = refreshed
                            pillController.hide()
                            lockOverlayController.showOrUpdate(refreshed)
                        } else {
                            pinnedLockOverlay = null
                            lastBouncedPackage = null
                            clearOverlayIfActive()
                            val remainingVerified =
                                (app.proofVerifiedUntilElapsedMs.value - nowElapsed).coerceAtLeast(0L)
                            when {
                                lockInOnTop -> pillController.hide()
                                remainingVerified > 0L -> pillController.showVerified()
                                snapshot != null -> pillController.showOrUpdate(snapshot)
                                else -> pillController.hide()
                            }
                            val unblockedReason = when {
                                pollEval?.emergencyStatus?.isUnlocked == true -> "emergency_exit"
                                snapshot?.isOnBreak == true -> "on_break"
                                decision is MonitorDecision.AllowCountingDailyUsage -> "counting_daily_limit"
                                currentPkg != null && currentPkg in alwaysAllowed -> "always_allowed"
                                else -> "unblocked"
                            }
                            DebugMonitorLogger.logStateChangeIfNeeded(
                                context = this@FocusTimerService,
                                epochMs = nowMs,
                                packageName = currentPkg,
                                className = currentCls,
                                lockShown = false,
                                reason = unblockedReason
                            )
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
            if (SystemDConfig.isDebugLogEnabled) {
                Log.i(FocusTimerCoordinator.LOG_TAG, "OVERLAY_HIDE prev=$lastLoggedOverlayKey")
            }
            lastLoggedOverlayKey = null
            cachedOverlayAppLabel = null
            cachedOverlayTaskSummary = null
        }
        lockOverlayController.hide()
    }

    private fun updateOngoingNotificationIfNeeded(
        snapshot: FocusTimerSnapshot?,
        dailyLimitActive: Boolean
    ) {
        val displaySeconds = snapshot?.let { FocusSessionMath.ceilSeconds(it.displayRemainingMs) } ?: -1L
        val pauseSeconds = snapshot?.let { FocusSessionMath.ceilSeconds(it.pauseRemainingMs) } ?: -1L
        val key = "${snapshot?.isOnBreak}:${snapshot?.isPaused}:${snapshot?.isPauseExhausted}:${snapshot?.isStrictMode}:$displaySeconds:$pauseSeconds:${snapshot?.breaksRemaining}:$dailyLimitActive"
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
            if (SystemDConfig.isDebugLogEnabled) {
                Log.w(FocusTimerCoordinator.LOG_TAG, "startForeground failed: ${e.javaClass.simpleName}")
            }
            false
        }
    }

    private fun stopServiceCleanly() {
        if (!hasLoggedServiceStop) {
            hasLoggedServiceStop = true
            hasLoggedServiceStart = false
            DebugMonitorLogger.logLifecycleEvent(
                context = this,
                epochMs = app.deviceClock.nowEpochMs(),
                event = "SERVICE_STOP"
            )
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (SystemDConfig.isDebugLogEnabled) {
            Log.i(FocusTimerCoordinator.LOG_TAG, "SERVICE_TASK_REMOVED")
        }
        if (currentSnapshot != null || isDailyLimitMonitorActive) {
            tryStart(applicationContext)
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if (!hasLoggedServiceStop) {
            hasLoggedServiceStop = true
            hasLoggedServiceStart = false
            DebugMonitorLogger.logLifecycleEvent(
                context = this,
                epochMs = app.deviceClock.nowEpochMs(),
                event = "SERVICE_STOP",
                reason = "onDestroy"
            )
        }
        loopJob?.cancel()
        runCatching { unregisterReceiver(screenReceiver) }
        pinnedLockOverlay = null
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
                if (SystemDConfig.isDebugLogEnabled) {
                    Log.w(
                        FocusTimerCoordinator.LOG_TAG,
                        "startForegroundService blocked/failed (fgsBlocked=$blockedByAndroid): ${e.javaClass.simpleName}"
                    )
                }
                false
            }
        }
    }
}
