package com.krushi.systemd.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import com.krushi.systemd.MainActivity
import com.krushi.systemd.R
import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.permissions.PermissionChecker
import com.krushi.systemd.timer.FocusSessionMath
import com.krushi.systemd.timer.FocusTimerSnapshot

object FocusNotifications {
    const val CHANNEL_ONGOING = "lockin_focus_ongoing"
    const val CHANNEL_COMPLETE = "lockin_focus_complete"
    const val NOTIFICATION_ONGOING_ID = 3001
    const val NOTIFICATION_COMPLETE_ID = 3002
    const val NOTIFICATION_PAUSE_ALERT_ID = 3003

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ONGOING) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ONGOING,
                    "Active Focus Timer",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Shows the active LockIn focus session or break status."
                    setShowBadge(false)
                }
            )
        }
        if (manager.getNotificationChannel(CHANNEL_COMPLETE) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_COMPLETE,
                    "Session Complete",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Alerts when a LockIn focus session finishes."
                }
            )
        }
    }

    fun buildOngoingNotification(
        context: Context,
        snapshot: FocusTimerSnapshot?,
        dailyLimitActive: Boolean = false
    ): Notification {
        ensureChannels(context)
        val contentIntent = mainPendingIntent(context, requestCode = 101)
        val title = when {
            snapshot == null && dailyLimitActive -> "LockIn · Daily limit monitor"
            snapshot == null -> "LockIn · Focus timer active"
            snapshot.isOnBreak -> "LockIn · Break (${FocusSessionMath.formatMmSs(snapshot.breakRemainingMs)})"
            snapshot.isPaused && snapshot.isPauseExhausted -> "LockIn · Pause limit ended"
            snapshot.isPaused -> "LockIn · Paused (${FocusSessionMath.formatMmSs(snapshot.focusRemainingMs)})"
            else -> "LockIn · Focus (${FocusSessionMath.formatMmSs(snapshot.focusRemainingMs)})"
        }
        val modeLabel = if (snapshot?.isStrictMode == true) "Strict" else "Normal"
        val text = when {
            snapshot == null && dailyLimitActive -> "Watching blocked apps against today's limit"
            snapshot == null -> "Checking saved session state"
            snapshot.isOnBreak -> "Apps unlocked until break ends"
            snapshot.isPaused && snapshot.isPauseExhausted -> "Session logged incomplete · Blocked apps locked"
            snapshot.isPaused -> "Pause left: ${FocusSessionMath.formatMmSs(snapshot.pauseRemainingMs)} · Tap to resume"
            else -> "$modeLabel mode · ${snapshot.breaksRemaining} break(s) left"
        }

        return NotificationCompat.Builder(context, CHANNEL_ONGOING)
            .setSmallIcon(R.drawable.ic_notification_hourglass)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(contentIntent)
            .build()
    }

    fun postCompletedNotification(
        context: Context,
        focusedDurationMs: Long,
        postedEpochMs: Long
    ) {
        if (!PermissionChecker.hasNotificationPermission(context)) {
            if (SystemDConfig.isDebugLogEnabled) {
                Log.w(
                    FocusTimerCoordinator.LOG_TAG,
                    "SESSION_COMPLETE_NOTIFY_SKIPPED reason=POST_NOTIFICATIONS_DENIED"
                )
            }
            return
        }
        ensureChannels(context)
        val minutes = (focusedDurationMs / 60_000L).toInt()
        val body = if (minutes >= 1) {
            "$minutes-minute focus session finished. Blocked apps unlocked."
        } else {
            "Demo focus session finished. Blocked apps unlocked."
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_COMPLETE)
            .setSmallIcon(R.drawable.ic_notification_hourglass)
            .setContentTitle("LockIn · Focus session complete")
            .setContentText(body)
            .setWhen(postedEpochMs)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(mainPendingIntent(context, requestCode = 102))
            .build()
        try {
            context.getSystemService(NotificationManager::class.java)
                ?.notify(NOTIFICATION_COMPLETE_ID, notification)
        } catch (_: SecurityException) {
            // Safe fallback if notification permission was revoked concurrently.
        }
    }

    fun postPauseWarningNotification(
        context: Context,
        pauseRemainingMs: Long,
        postedEpochMs: Long
    ) {
        if (!PermissionChecker.hasNotificationPermission(context)) return
        ensureChannels(context)
        val remainingFormatted = FocusSessionMath.formatMmSs(pauseRemainingMs)
        val notification = NotificationCompat.Builder(context, CHANNEL_COMPLETE)
            .setSmallIcon(R.drawable.ic_notification_hourglass)
            .setContentTitle("LockIn · Pause limit warning")
            .setContentText("$remainingFormatted of pause time left before blocked apps stay locked.")
            .setWhen(postedEpochMs)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(mainPendingIntent(context, requestCode = 103))
            .build()
        try {
            context.getSystemService(NotificationManager::class.java)
                ?.notify(NOTIFICATION_PAUSE_ALERT_ID, notification)
        } catch (_: SecurityException) {
            // Ignore safely.
        }
    }

    fun postPauseLimitExpiredNotification(
        context: Context,
        pauseLimitMinutes: Int,
        postedEpochMs: Long
    ) {
        if (!PermissionChecker.hasNotificationPermission(context)) return
        ensureChannels(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_COMPLETE)
            .setSmallIcon(R.drawable.ic_notification_hourglass)
            .setContentTitle("LockIn · Pause limit ended")
            .setContentText("Pause limit ($pauseLimitMinutes min) ran out. Session logged incomplete; apps stay locked.")
            .setWhen(postedEpochMs)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(mainPendingIntent(context, requestCode = 104))
            .build()
        try {
            context.getSystemService(NotificationManager::class.java)
                ?.notify(NOTIFICATION_PAUSE_ALERT_ID, notification)
        } catch (_: SecurityException) {
            // Ignore safely.
        }
    }

    private fun mainPendingIntent(context: Context, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
