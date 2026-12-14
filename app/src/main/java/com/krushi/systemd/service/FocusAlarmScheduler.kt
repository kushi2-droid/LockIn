package com.krushi.systemd.service

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.krushi.systemd.config.SystemDConfig

object FocusAlarmScheduler {
    private const val REQUEST_CODE_WAKEUP = 4001

    fun scheduleTransitionWakeup(context: Context, triggerElapsedRealtimeMs: Long) {
        if (triggerElapsedRealtimeMs <= 0L) {
            cancelTransitionWakeup(context)
            return
        }
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val pendingIntent = buildPendingIntent(context)
        try {
            val canUseExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                alarmManager.canScheduleExactAlarms()
            if (canUseExact) {
                try {
                    scheduleExactWakeup(alarmManager, triggerElapsedRealtimeMs, pendingIntent)
                    if (SystemDConfig.isDebugLogEnabled) {
                        Log.i(
                            FocusTimerCoordinator.LOG_TAG,
                            "ALARM_SCHEDULED exact=true triggerElapsedMs=$triggerElapsedRealtimeMs"
                        )
                    }
                    return
                } catch (_: SecurityException) {
                    // Fall back to inexact allow-while-idle below.
                }
            }
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                triggerElapsedRealtimeMs,
                pendingIntent
            )
            if (SystemDConfig.isDebugLogEnabled) {
                Log.i(
                    FocusTimerCoordinator.LOG_TAG,
                    "ALARM_SCHEDULED exact=false triggerElapsedMs=$triggerElapsedRealtimeMs"
                )
            }
        } catch (e: SecurityException) {
            if (SystemDConfig.isDebugLogEnabled) {
                Log.w(
                    FocusTimerCoordinator.LOG_TAG,
                    "ALARM_SCHEDULE_BLOCKED ${e.javaClass.simpleName}"
                )
            }
        } catch (_: IllegalStateException) {
            // Ignore safely.
        }
    }

    @SuppressLint("MissingPermission") // Only called when pre-API-31 or canScheduleExactAlarms() is true, inside SecurityException fallback.
    private fun scheduleExactWakeup(
        alarmManager: AlarmManager,
        triggerElapsedRealtimeMs: Long,
        pendingIntent: PendingIntent
    ) {
        alarmManager.setExactAndAllowWhileIdle(
            AlarmManager.ELAPSED_REALTIME_WAKEUP,
            triggerElapsedRealtimeMs,
            pendingIntent
        )
    }

    fun cancelTransitionWakeup(context: Context) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val pendingIntent = buildPendingIntent(context)
        try {
            alarmManager.cancel(pendingIntent)
        } catch (_: Exception) {
            // Ignore safely.
        }
    }

    private fun buildPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, FocusWakeupReceiver::class.java)
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_WAKEUP,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
