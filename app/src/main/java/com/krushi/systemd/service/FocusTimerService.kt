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
import com.krushi.systemd.overlay.FloatingPillController
import com.krushi.systemd.permissions.PermissionChecker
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
    private var powerManager: PowerManager? = null
    private var loopJob: Job? = null
    private val wakeSignal = Channel<Unit>(Channel.CONFLATED)

    private var currentSnapshot: FocusTimerSnapshot? = null
    private var lastScheduledTransitionElapsedMs: Long = -1L
    private var lastNotificationKey: String? = null

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            wakeSignal.trySend(Unit)
        }
    }

    override fun onCreate() {
        super.onCreate()
        app = applicationContext as LockInApplication
        pillController = FloatingPillController(this)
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
                }
                wakeSignal.trySend(Unit)
            }
        }

        lifecycleScope.launch {
            app.repository.observeTimerState().collectLatest {
                wakeSignal.trySend(Unit)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val startedForeground = startForegroundSafely(
            FocusNotifications.buildOngoingNotification(this, currentSnapshot)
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
                when (val eval = app.repository.syncTimerState()) {
                    FocusEvaluation.Idle -> {
                        FocusAlarmScheduler.cancelTransitionWakeup(this@FocusTimerService)
                        pillController.hide()
                        stopServiceCleanly()
                        break
                    }

                    is FocusEvaluation.Completed -> {
                        pillController.hide()
                        FocusTimerCoordinator.handleCompletedSession(
                            context = this@FocusTimerService,
                            completed = eval,
                            sourceTag = "FocusTimerService"
                        )
                        stopServiceCleanly()
                        break
                    }

                    is FocusEvaluation.Running -> {
                        val previousSnapshot = currentSnapshot
                        val snapshot = eval.snapshot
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

                        val isInteractive = powerManager?.isInteractive != false
                        if (isInteractive) {
                            updateOngoingNotificationIfNeeded(snapshot)
                            if (!app.isAppInForeground.value) {
                                pillController.showOrUpdate(snapshot)
                            } else {
                                pillController.hide()
                            }
                        } else {
                            pillController.hide()
                        }

                        val remaining = snapshot.displayRemainingMs.coerceAtLeast(1L)
                        val waitMs = if (snapshot.isPaused) {
                            60_000L
                        } else if (isInteractive) {
                            val mod = remaining % 1_000L
                            val untilNextSecond = if (mod == 0L) 1_000L else mod
                            (untilNextSecond + 25L).coerceAtMost(remaining + 25L)
                        } else {
                            remaining.coerceIn(1_000L, 60_000L)
                        }
                        withTimeoutOrNull(waitMs) {
                            wakeSignal.receive()
                        }
                    }
                }
            }
        }
    }

    private fun updateOngoingNotificationIfNeeded(snapshot: FocusTimerSnapshot) {
        val displaySeconds = FocusSessionMath.ceilSeconds(snapshot.displayRemainingMs)
        val key = "${snapshot.isOnBreak}:${snapshot.isPaused}:${snapshot.isStrictMode}:$displaySeconds:${snapshot.breaksRemaining}"
        if (key == lastNotificationKey) return
        lastNotificationKey = key

        if (!PermissionChecker.hasNotificationPermission(this)) return
        try {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            nm.notify(
                FocusNotifications.NOTIFICATION_ONGOING_ID,
                FocusNotifications.buildOngoingNotification(this, snapshot)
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

    override fun onDestroy() {
        loopJob?.cancel()
        runCatching { unregisterReceiver(screenReceiver) }
        pillController.hide()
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
