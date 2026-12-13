package com.krushi.systemd.timer

import android.content.Context
import android.os.SystemClock
import android.provider.Settings

interface DeviceClock {
    fun nowEpochMs(): Long
    fun nowElapsedMs(): Long
    fun bootCount(): Int
}

class AndroidDeviceClock(context: Context) : DeviceClock {
    private val appContext = context.applicationContext

    override fun nowEpochMs(): Long = System.currentTimeMillis()

    override fun nowElapsedMs(): Long = SystemClock.elapsedRealtime()

    override fun bootCount(): Int =
        runCatching {
            Settings.Global.getInt(appContext.contentResolver, Settings.Global.BOOT_COUNT, -1)
        }.getOrDefault(-1)
}
