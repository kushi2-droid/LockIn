package com.krushi.systemd

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Scaffold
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
import com.krushi.systemd.ui.components.OneBitStatusBadge
import com.krushi.systemd.ui.components.SystemDTopBar
import com.krushi.systemd.ui.screens.PermissionChecklistScreen
import com.krushi.systemd.ui.screens.StageOneShellScreen
import com.krushi.systemd.ui.theme.SystemDColors
import com.krushi.systemd.ui.theme.SystemDTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SystemDTheme {
                SystemDStageOneRoot()
            }
        }
    }
}

@Composable
private fun SystemDStageOneRoot() {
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

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        refreshPermissions()
    }

    BackHandler(enabled = showChecklist && permissionState.canContinue) {
        showChecklist = false
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(SystemDColors.BgOled),
        containerColor = SystemDColors.BgOled,
        topBar = {
            SystemDTopBar(
                versionName = BuildConfig.VERSION_NAME,
                isDemoMode = demoMode,
                onVersionTap = {
                    val nextCount = versionTapCount + 1
                    if (nextCount >= SystemDConfig.DEMO_TAP_COUNT) {
                        demoMode = !demoMode
                        versionTapCount = 0
                    } else {
                        versionTapCount = nextCount
                    }
                },
                modifier = Modifier.statusBarsPadding(),
                rightSlot = {
                    if (!showChecklist && !permissionState.canContinue) {
                        OneBitStatusBadge(
                            text = "SETUP NEEDED",
                            backgroundColor = SystemDColors.HazardRed,
                            contentColor = SystemDColors.InkWhite
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(SystemDColors.BgOled)
                .padding(innerPadding)
        ) {
            if (showChecklist) {
                PermissionChecklistScreen(
                    state = permissionState,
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
                    onOpenPermissions = {
                        refreshPermissions()
                        showChecklist = true
                    }
                )
            }
        }
    }
}
