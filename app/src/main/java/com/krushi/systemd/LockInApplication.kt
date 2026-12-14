package com.krushi.systemd

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.krushi.systemd.apps.InstalledAppsProvider
import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.data.local.LockInDatabase
import com.krushi.systemd.data.repository.LockInRepository
import com.krushi.systemd.service.FocusTimerCoordinator
import com.krushi.systemd.timer.AndroidDeviceClock
import com.krushi.systemd.timer.DeviceClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class LockInApplication : Application() {

    val deviceClock: DeviceClock by lazy { AndroidDeviceClock(this) }
    val database: LockInDatabase by lazy { LockInDatabase.getInstance(this) }
    val repository: LockInRepository by lazy {
        LockInRepository(database = database, deviceClock = deviceClock)
    }
    val installedAppsProvider: InstalledAppsProvider by lazy { InstalledAppsProvider(this) }

    private val _isAppInForeground = MutableStateFlow(false)
    val isAppInForeground: StateFlow<Boolean> = _isAppInForeground.asStateFlow()

    private val _isProofCaptureInProgress = MutableStateFlow(false)
    val isProofCaptureInProgress: StateFlow<Boolean> = _isProofCaptureInProgress.asStateFlow()

    private val _proofVerifiedUntilElapsedMs = MutableStateFlow(0L)
    val proofVerifiedUntilElapsedMs: StateFlow<Long> = _proofVerifiedUntilElapsedMs.asStateFlow()

    fun setProofCaptureInProgress(active: Boolean) {
        _isProofCaptureInProgress.value = active
    }

    fun triggerProofVerifiedBanner() {
        _proofVerifiedUntilElapsedMs.value = deviceClock.nowElapsedMs() + SystemDConfig.PROOF_VERIFIED_BANNER_MS
    }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val processObserver = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) {
            _isAppInForeground.value = true
            appScope.launch {
                FocusTimerCoordinator.syncAndRecover(
                    context = this@LockInApplication,
                    sourceTag = "ProcessForeground",
                    allowServiceStart = true
                )
            }
        }

        override fun onStop(owner: LifecycleOwner) {
            _isAppInForeground.value = false
        }
    }

    override fun onCreate() {
        super.onCreate()
        ProcessLifecycleOwner.get().lifecycle.addObserver(processObserver)
        appScope.launch {
            repository.ensureDefaults()
        }
    }
}
