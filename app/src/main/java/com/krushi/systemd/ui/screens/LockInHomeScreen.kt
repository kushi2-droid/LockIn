package com.krushi.systemd.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.data.local.entity.TaskEntity
import com.krushi.systemd.data.model.RuleMode
import com.krushi.systemd.permissions.PermissionChecklistState
import com.krushi.systemd.ui.components.EightSegmentBar
import com.krushi.systemd.ui.components.MatteCard
import com.krushi.systemd.ui.components.MatteDivider
import com.krushi.systemd.ui.components.MatteScreenHeader
import com.krushi.systemd.ui.components.MatteSecondaryButton
import com.krushi.systemd.ui.components.MatteStatusTag
import com.krushi.systemd.ui.state.AppRuleRowUi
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
    tasksState: TasksUiState,
    rulesState: RulesUiState,
    versionName: String,
    isDemoMode: Boolean,
    onVersionTap: () -> Unit,
    onOpenPermissions: () -> Unit,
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
    modifier: Modifier = Modifier
) {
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
                    FocusPlaceholderContent(
                        permissionState = permissionState,
                        tasksState = tasksState,
                        rulesState = rulesState,
                        versionName = versionName,
                        isDemoMode = isDemoMode,
                        onVersionTap = onVersionTap,
                        onOpenPermissions = onOpenPermissions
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
                        onDeleteTask = onDeleteTask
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
                        onOpenPermissions = onOpenPermissions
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
private fun FocusPlaceholderContent(
    permissionState: PermissionChecklistState,
    tasksState: TasksUiState,
    rulesState: RulesUiState,
    versionName: String,
    isDemoMode: Boolean,
    onVersionTap: () -> Unit,
    onOpenPermissions: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = LockInDimens.ScreenPadding, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(LockInDimens.SectionGap)
    ) {
        MatteScreenHeader(
            title = HomeTab.FOCUS.screenHeading,
            versionName = versionName,
            isDemoMode = isDemoMode,
            onVersionTap = onVersionTap
        )

        if (!permissionState.allRecommendedGranted) {
            MatteCard(
                borderColor = if (permissionState.canContinue) LockInColors.Line else LockInColors.Red
            ) {
                MatteStatusTag(
                    text = if (permissionState.canContinue) {
                        "OPTIONAL PERMISSIONS SKIPPED (${permissionState.optionalGrantedCount}/${PermissionChecklistState.OPTIONAL_TOTAL})"
                    } else {
                        "REQUIRED PERMISSIONS MISSING"
                    },
                    dotColor = if (permissionState.canContinue) LockInColors.Orange else LockInColors.Red
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = if (permissionState.canContinue) {
                        "Notifications or battery exemption can be enabled later in Setup."
                    } else {
                        "Usage Access or Display Over Other Apps was turned off. Re-grant both before locking apps."
                    },
                    color = LockInColors.Muted,
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(modifier = Modifier.height(12.dp))
                MatteSecondaryButton(
                    text = "OPEN SETUP CHECKLIST",
                    onClick = onOpenPermissions,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        MatteCard {
            Text(
                text = "MIN / SEC",
                color = LockInColors.Muted,
                style = MaterialTheme.typography.labelSmall
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "25:00",
                color = LockInColors.Ink,
                style = MaterialTheme.typography.displayLarge
            )
            Spacer(modifier = Modifier.height(14.dp))
            EightSegmentBar(
                elapsed = 0L,
                total = SystemDConfig.MIN_SESSION_MINUTES * 60L
            )
            Spacer(modifier = Modifier.height(14.dp))
            MatteStatusTag(
                text = "${rulesState.ruleMode.name} · ${rulesState.blockedCount} APPS BLOCKED",
                dotColor = LockInColors.Orange
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Session tasks ready: ${tasksState.sessionCounts.formatLabel()}. Focus timer service, session setup, and floating pill will be built in Stage 3.",
                color = LockInColors.Muted,
                style = MaterialTheme.typography.bodySmall
            )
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
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Waking-years projection, daily averages, and PNG/PDF report export will be built in Stage 7.",
                color = LockInColors.Muted,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}
