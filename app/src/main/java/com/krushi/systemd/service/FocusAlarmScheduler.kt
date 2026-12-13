package com.krushi.systemd.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

object FocusAlarmScheduler {
    private const val REQUEST_CODE_WAKEUP = 4001

    fun scheduleTransitionWakeup(context: Context, triggerElapsedRealtimeMs: Long) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val pendingIntent = buildPendingIntent(context)
        try {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                triggerElapsedRealtimeMs,
                pendingIntent
            )
        } catch (_: SecurityException) {
            // Do not crash if OEM restricts background alarms; foreground recovery catches up.
        } catch (_: IllegalStateException) {
            // Ignore safely.
        }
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
