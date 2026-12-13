package com.krushi.systemd

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.permissions.PermissionChecker
import com.krushi.systemd.ui.screens.PermissionChecklistScreen
import com.krushi.systemd.ui.screens.StageOneShellScreen
import com.krushi.systemd.ui.theme.LockInColors
import com.krushi.systemd.ui.theme.LockInTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LockInTheme {
                LockInStageOneRoot()
            }
        }
    }
}

@Composable
private fun LockInStageOneRoot() {
    val context = LocalContext.current
    var permissionState by remember {
        mutableStateOf(PermissionChecker.inspect(context))
    }
    var showChecklist by rememberSaveable {
        mutableStateOf(!permissionState.canContinue)
    }
    var demoMode by rememberSaveable { mutableStateOf(false) }
    var versionTapCount by rememberSaveable { mutableIntStateOf(0) }

    val refreshPermissions = {
        permissionState = PermissionChecker.inspect(context)
    }

    val onVersionTap = {
        val nextCount = versionTapCount + 1
        if (nextCount >= SystemDConfig.DEMO_TAP_COUNT) {
            demoMode = !demoMode
            versionTapCount = 0
        } else {
            versionTapCount = nextCount
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        refreshPermissions()
    }

    BackHandler(enabled = showChecklist && permissionState.canContinue) {
        showChecklist = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(LockInColors.Matte)
    ) {
        if (showChecklist) {
            PermissionChecklistScreen(
                state = permissionState,
                versionName = BuildConfig.VERSION_NAME,
                isDemoMode = demoMode,
                onVersionTap = onVersionTap,
                onRefreshPermissions = refreshPermissions,
                onContinue = {
                    refreshPermissions()
                    if (permissionState.canContinue) {
                        showChecklist = false
                    }
                }
            )
        } else {
            StageOneShellScreen(
                permissionState = permissionState,
                versionName = BuildConfig.VERSION_NAME,
                isDemoMode = demoMode,
                onVersionTap = onVersionTap,
                onOpenPermissions = {
                    refreshPermissions()
                    showChecklist = true
                }
            )
        }
    }
}
