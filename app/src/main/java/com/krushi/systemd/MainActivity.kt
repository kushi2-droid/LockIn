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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.data.local.entity.AppSettingsEntity
import com.krushi.systemd.permissions.PermissionChecker
import com.krushi.systemd.ui.screens.LockInHomeScreen
import com.krushi.systemd.ui.screens.PermissionChecklistScreen
import com.krushi.systemd.ui.state.FocusViewModel
import com.krushi.systemd.ui.state.RulesViewModel
import com.krushi.systemd.ui.state.TasksViewModel
import com.krushi.systemd.ui.theme.LockInColors
import com.krushi.systemd.ui.theme.LockInTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LockInTheme {
                LockInRoot()
            }
        }
    }
}

@Composable
private fun LockInRoot() {
    val context = LocalContext.current
    val app = context.applicationContext as LockInApplication
    val scope = rememberCoroutineScope()

    val focusViewModel: FocusViewModel = viewModel(
        factory = FocusViewModel.Factory(
            appContext = app,
            repository = app.repository,
            deviceClock = app.deviceClock,
            appsProvider = app.installedAppsProvider
        )
    )
    val tasksViewModel: TasksViewModel = viewModel(
        factory = TasksViewModel.Factory(app.repository)
    )
    val rulesViewModel: RulesViewModel = viewModel(
        factory = RulesViewModel.Factory(app, app.repository, app.installedAppsProvider)
    )

    val settings by app.repository.observeSettings().collectAsStateWithLifecycle(
        initialValue = AppSettingsEntity()
    )
    val focusState by focusViewModel.uiState.collectAsStateWithLifecycle()
    val tasksState by tasksViewModel.uiState.collectAsStateWithLifecycle()
    val rulesState by rulesViewModel.uiState.collectAsStateWithLifecycle()

    var permissionState by remember {
        mutableStateOf(PermissionChecker.inspect(context))
    }
    var showChecklist by rememberSaveable {
        mutableStateOf(!permissionState.canContinue)
    }
    var versionTapCount by rememberSaveable { mutableIntStateOf(0) }

    val refreshPermissions = {
        permissionState = PermissionChecker.inspect(context)
    }

    val onVersionTap: () -> Unit = {
        if (SystemDConfig.isDemoBuildEnabled) {
            val nextCount = versionTapCount + 1
            if (nextCount >= SystemDConfig.DEMO_TAP_COUNT) {
                val nextDemo = !settings.demoMode
                versionTapCount = 0
                scope.launch {
                    app.repository.setDemoMode(nextDemo)
                }
            } else {
                versionTapCount = nextCount
            }
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        refreshPermissions()
        focusViewModel.refreshOnResume()
        tasksViewModel.refreshDate()
        rulesViewModel.refreshInstalledApps()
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
                isDemoMode = SystemDConfig.effectiveDemoMode(settings.demoMode),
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
            LockInHomeScreen(
                permissionState = permissionState,
                focusState = focusState,
                tasksState = tasksState,
                rulesState = rulesState,
                versionName = BuildConfig.VERSION_NAME,
                isDemoMode = SystemDConfig.effectiveDemoMode(settings.demoMode),
                onVersionTap = onVersionTap,
                onOpenPermissions = {
                    refreshPermissions()
                    showChecklist = true
                },
                onOpenFocusSetup = focusViewModel::openSetup,
                onCloseFocusSetup = focusViewModel::closeSetup,
                onSelectPreset = focusViewModel::selectPreset,
                onSelectBreakCount = focusViewModel::selectBreakCount,
                onAdjustBreakMinutes = focusViewModel::adjustBreakMinutes,
                onSelectStudyApp = focusViewModel::selectStudyApp,
                onQuickTaskTitleChange = focusViewModel::onQuickTaskTitleChange,
                onAddQuickTask = focusViewModel::addQuickTaskForSession,
                onStartFocusSession = focusViewModel::startSession,
                onPauseFocus = focusViewModel::pauseFocus,
                onResumeFocus = focusViewModel::resumeFocus,
                onUseBreak = focusViewModel::useBreak,
                onEndBreakEarly = focusViewModel::endBreakEarly,
                onSelectTaskTab = tasksViewModel::selectTab,
                onTaskDraftChange = tasksViewModel::onDraftTitleChange,
                onAddTask = tasksViewModel::addTask,
                onToggleTaskDone = tasksViewModel::toggleTaskDone,
                onToggleTaskSession = tasksViewModel::toggleTaskForSession,
                onStartTaskEdit = tasksViewModel::startEditing,
                onTaskEditDraftChange = tasksViewModel::onEditDraftChange,
                onSaveTaskEdit = tasksViewModel::saveEdit,
                onCancelTaskEdit = tasksViewModel::cancelEditing,
                onDeleteTask = tasksViewModel::deleteTask,
                onSelectRuleMode = rulesViewModel::setRuleMode,
                onSetDailyLimitMinutes = rulesViewModel::setDailyLimitMinutes,
                onToggleAppBlocked = rulesViewModel::setAppBlocked,
                onRulesSearchChange = rulesViewModel::onSearchQueryChange,
                onSaveParentAlertSettings = rulesViewModel::saveParentAlertSettings
            )
        }
    }
}
