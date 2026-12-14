package com.krushi.systemd.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.krushi.systemd.apps.InstalledAppInfo
import com.krushi.systemd.data.local.entity.TaskEntity
import com.krushi.systemd.data.model.RuleMode
import com.krushi.systemd.permissions.PermissionChecklistState
import com.krushi.systemd.ui.components.MatteCard
import com.krushi.systemd.ui.components.MatteDivider
import com.krushi.systemd.ui.components.MatteScreenHeader
import com.krushi.systemd.ui.state.AppRuleRowUi
import com.krushi.systemd.ui.state.FocusUiState
import com.krushi.systemd.ui.state.RulesUiState
import com.krushi.systemd.ui.state.TaskListTab
import com.krushi.systemd.ui.state.TasksUiState
import com.krushi.systemd.ui.theme.LockInColors
import com.krushi.systemd.ui.theme.LockInDimens

enum class HomeTab(
    val tabLabel: String,
    val screenHeading: String
) {
    FOCUS("FOCUS", "01 / FOCUS"),
    TASKS("TASKS", "02 / TASKS & PROOF"),
    REALITY("REALITY", "03 / REALITY"),
    RULES("RULES", "04 / RULES")
}

@Composable
fun LockInHomeScreen(
    permissionState: PermissionChecklistState,
    focusState: FocusUiState,
    tasksState: TasksUiState,
    rulesState: RulesUiState,
    versionName: String,
    isDemoMode: Boolean,
    onVersionTap: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenFocusSetup: () -> Unit,
    onCloseFocusSetup: () -> Unit,
    onSelectPreset: (Int) -> Unit,
    onSelectBreakCount: (Int) -> Unit,
    onAdjustBreakMinutes: (Int) -> Unit,
    onSelectPauseLimit: (Int) -> Unit,
    onSelectStudyApp: (InstalledAppInfo?) -> Unit,
    onQuickTaskTitleChange: (String) -> Unit,
    onAddQuickTask: () -> Unit,
    onStartFocusSession: (Boolean) -> Unit,
    onPauseFocus: () -> Unit,
    onResumeFocus: () -> Unit,
    onUseBreak: () -> Unit,
    onEndBreakEarly: () -> Unit,
    onSelectTaskTab: (TaskListTab) -> Unit,
    onTaskDraftChange: (String) -> Unit,
    onAddTask: () -> Unit,
    onToggleTaskDone: (Long) -> Unit,
    onToggleTaskSession: (Long) -> Unit,
    onStartTaskEdit: (TaskEntity) -> Unit,
    onTaskEditDraftChange: (String) -> Unit,
    onSaveTaskEdit: () -> Unit,
    onCancelTaskEdit: () -> Unit,
    onDeleteTask: (Long) -> Unit,
    onSelectRuleMode: (RuleMode) -> Unit,
    onSetDailyLimitMinutes: (Int) -> Unit,
    onToggleAppBlocked: (AppRuleRowUi, Boolean) -> Unit,
    onRulesSearchChange: (String) -> Unit,
    onSaveParentAlertSettings: (String, String, String, Boolean, Int) -> Unit,
    onShareDebugLogs: () -> Unit,
    onDeleteDebugLogs: () -> Unit,
    onOpenProofCapture: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showParentAlert by rememberSaveable { mutableStateOf(false) }

    if (focusState.isSetupOpen) {
        SessionSetupScreen(
            uiState = focusState,
            versionName = versionName,
            onVersionTap = onVersionTap,
            onBack = onCloseFocusSetup,
            onSelectPreset = onSelectPreset,
            onSelectBreakCount = onSelectBreakCount,
            onAdjustBreakMinutes = onAdjustBreakMinutes,
            onSelectPauseLimit = onSelectPauseLimit,
            onSelectStudyApp = onSelectStudyApp,
            onQuickTaskTitleChange = onQuickTaskTitleChange,
            onAddQuickTask = onAddQuickTask,
            onToggleTaskForSession = onToggleTaskSession,
            onStartSession = onStartFocusSession,
            modifier = modifier
        )
        return
    }

    if (showParentAlert) {
        ParentAlertScreen(
            uiState = rulesState,
            versionName = versionName,
            isDemoMode = isDemoMode,
            onVersionTap = onVersionTap,
            onBack = { showParentAlert = false },
            onSaveParentAlertSettings = onSaveParentAlertSettings
        )
        return
    }

    var selectedTab by rememberSaveable { mutableStateOf(HomeTab.FOCUS) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(LockInColors.Matte)
            .statusBarsPadding()
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when (selectedTab) {
                HomeTab.FOCUS -> {
                    FocusScreen(
                        uiState = focusState,
                        rulesState = rulesState,
                        permissionState = permissionState,
                        versionName = versionName,
                        onVersionTap = onVersionTap,
                        onOpenPermissions = onOpenPermissions,
                        onOpenSetup = onOpenFocusSetup,
                        onPauseFocus = onPauseFocus,
                        onResumeFocus = onResumeFocus,
                        onUseBreak = onUseBreak,
                        onEndBreakEarly = onEndBreakEarly,
                        onToggleTaskDone = onToggleTaskDone,
                        onOpenProofCapture = onOpenProofCapture
                    )
                }

                HomeTab.TASKS -> {
                    TasksScreen(
                        uiState = tasksState,
                        versionName = versionName,
                        isDemoMode = isDemoMode,
                        onVersionTap = onVersionTap,
                        onSelectTab = onSelectTaskTab,
                        onDraftChange = onTaskDraftChange,
                        onAddTask = onAddTask,
                        onToggleDone = onToggleTaskDone,
                        onToggleSession = onToggleTaskSession,
                        onStartEdit = onStartTaskEdit,
                        onEditDraftChange = onTaskEditDraftChange,
                        onSaveEdit = onSaveTaskEdit,
                        onCancelEdit = onCancelTaskEdit,
                        onDeleteTask = onDeleteTask,
                        onSubmitNewProof = onOpenProofCapture
                    )
                }

                HomeTab.REALITY -> {
                    RealityPlaceholderContent(
                        versionName = versionName,
                        isDemoMode = isDemoMode,
                        onVersionTap = onVersionTap
                    )
                }

                HomeTab.RULES -> {
                    RulesScreen(
                        uiState = rulesState,
                        permissionState = permissionState,
                        versionName = versionName,
                        isDemoMode = isDemoMode,
                        onVersionTap = onVersionTap,
                        onSelectRuleMode = onSelectRuleMode,
                        onSetDailyLimitMinutes = onSetDailyLimitMinutes,
                        onToggleAppBlocked = onToggleAppBlocked,
                        onSearchQueryChange = onRulesSearchChange,
                        onOpenPermissions = onOpenPermissions,
                        onOpenParentAlert = { showParentAlert = true },
                        onShareDebugLogs = onShareDebugLogs,
                        onDeleteDebugLogs = onDeleteDebugLogs
                    )
                }
            }
        }

        // Bottom 4-tab bar (>= 48dp touch target)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(LockInColors.Card)
                .navigationBarsPadding()
        ) {
            MatteDivider()
            Row(modifier = Modifier.fillMaxWidth()) {
                HomeTab.entries.forEach { tab ->
                    val selected = tab == selectedTab
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = LockInDimens.MinTouchTarget)
                            .clickable { selectedTab = tab },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .background(if (selected) LockInColors.Orange else LockInColors.Card)
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = LockInDimens.MinTouchTarget)
                                .padding(horizontal = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = tab.tabLabel,
                                color = if (selected) LockInColors.Ink else LockInColors.Muted,
                                style = MaterialTheme.typography.labelSmall,
                                textAlign = TextAlign.Center,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RealityPlaceholderContent(
    versionName: String,
    isDemoMode: Boolean,
    onVersionTap: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = LockInDimens.ScreenPadding, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(LockInDimens.SectionGap)
    ) {
        MatteScreenHeader(
            title = HomeTab.REALITY.screenHeading,
            versionName = versionName,
            isDemoMode = isDemoMode,
            onVersionTap = onVersionTap
        )

        MatteCard {
            Text(
                text = "WAKING YEARS & REPORT",
                color = LockInColors.Ink,
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = "Waking-years projection, daily averages, and PNG/PDF report export will be built in Stage 7.",
                color = LockInColors.Muted,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}
