package com.krushi.systemd

import android.app.Application
import com.krushi.systemd.apps.InstalledAppsProvider
import com.krushi.systemd.data.local.LockInDatabase
import com.krushi.systemd.data.repository.LockInRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class LockInApplication : Application() {
    val database: LockInDatabase by lazy { LockInDatabase.getInstance(this) }
    val repository: LockInRepository by lazy { LockInRepository(database) }
    val installedAppsProvider: InstalledAppsProvider by lazy { InstalledAppsProvider(this) }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        appScope.launch {
            repository.ensureDefaults()
        }
    }
}
