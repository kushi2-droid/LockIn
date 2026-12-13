package com.krushi.systemd.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class FocusWakeupReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                FocusTimerCoordinator.syncAndRecover(
                    context = context,
                    sourceTag = "FocusWakeupReceiver",
                    allowServiceStart = true
                )
            } finally {
                pendingResult.finish()
            }
        }
    }
}
