package com.krushi.systemd.sms

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.SmsManager
import android.util.Log
import com.krushi.systemd.LockInApplication
import com.krushi.systemd.service.FocusTimerCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Receives Android's asynchronous [SmsManager] send result so LockIn only marks an SMS
 * as sent after the OS confirms [Activity.RESULT_OK].
 */
class SmsSentReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext as LockInApplication
        val isDemo = intent?.getBooleanExtra(ParentSmsSender.EXTRA_IS_DEMO, false) ?: false
        val code = resultCode
        val now = app.deviceClock.nowEpochMs()

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (code == Activity.RESULT_OK) {
                    Log.i(FocusTimerCoordinator.LOG_TAG, "SMS_CONFIRMED_SENT demo=$isDemo at=$now")
                    app.repository.recordSmsSendConfirmed(isDemo = isDemo, confirmedEpochMs = now)
                } else {
                    val reason = mapFailureReason(code)
                    Log.w(FocusTimerCoordinator.LOG_TAG, "SMS_SEND_FAILED demo=$isDemo code=$code reason=$reason")
                    app.repository.recordSmsSendFailed(isDemo = isDemo, reason = reason, atEpochMs = now)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun mapFailureReason(code: Int): String = when (code) {
        SmsManager.RESULT_ERROR_NO_SERVICE -> "No mobile signal (no service)"
        SmsManager.RESULT_ERROR_RADIO_OFF -> "Radio off or Airplane mode enabled"
        SmsManager.RESULT_ERROR_NULL_PDU -> "Carrier PDU failure"
        SmsManager.RESULT_ERROR_GENERIC_FAILURE -> "SMS failed (carrier/generic error)"
        else -> "SMS not sent (error code $code)"
    }
}
