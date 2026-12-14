package com.krushi.systemd.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.krushi.systemd.apps.InstalledAppInfo
import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.ui.components.MatteCard
import com.krushi.systemd.ui.components.MatteCheckBox
import com.krushi.systemd.ui.components.MatteDivider
import com.krushi.systemd.ui.components.MattePrimaryButton
import com.krushi.systemd.ui.components.MatteScreenHeader
import com.krushi.systemd.ui.components.MatteSecondaryButton
import com.krushi.systemd.ui.components.MatteSegmentedToggle
import com.krushi.systemd.ui.components.MatteTextField
import com.krushi.systemd.ui.state.FocusUiState
import com.krushi.systemd.ui.theme.LockInColors
import com.krushi.systemd.ui.theme.LockInDimens

@Composable
fun SessionSetupScreen(
    uiState: FocusUiState,
    versionName: String,
    onVersionTap: () -> Unit,
    onBack: () -> Unit,
    onSelectPreset: (Int) -> Unit,
    onSelectBreakCount: (Int) -> Unit,
    onAdjustBreakMinutes: (Int) -> Unit,
    onSelectPauseLimit: (Int) -> Unit,
    onSelectStudyApp: (InstalledAppInfo?) -> Unit,
    onQuickTaskTitleChange: (String) -> Unit,
    onAddQuickTask: () -> Unit,
    onToggleTaskForSession: (Long) -> Unit,
    onStartSession: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val draft = uiState.setupDraft
    var showAppPicker by rememberSaveable { mutableStateOf(false) }
    var showModeChoiceDialog by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(LockInColors.Matte)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = LockInDimens.ScreenPadding, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(LockInDimens.SectionGap)
        ) {
            item(key = "header") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    // No "01 /" number on Session Setup per design.md
                    MatteScreenHeader(
                        title = "SESSION SETUP",
                        versionName = versionName,
                        isDemoMode = uiState.demoMode,
                        onVersionTap = onVersionTap
                    )
                    MatteSecondaryButton(
                        text = "BACK TO FOCUS",
                        onClick = onBack
                    )
                }
            }

            item(key = "duration") {
                MatteCard {
                    Text(
                        text = "DURATION (MINUTES)",
                        color = LockInColors.Ink,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    MatteSegmentedToggle(
                        options = SystemDConfig.SESSION_PRESETS_MINUTES.map { it to "$it" },
                        selected = draft.presetMinutes,
                        onSelect = onSelectPreset
                    )
                    if (uiState.demoMode) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Demo mode: 25m = 15s, 45/60/90m = 60s. Breaks min 1s.",
                            color = LockInColors.Muted,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            item(key = "breaks") {
                MatteCard {
                    Text(
                        text = "BREAKS (MAX ${draft.maxTotalBreakMinutes}M TOTAL)",
                        color = LockInColors.Ink,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    MatteSegmentedToggle(
                        options = listOf(0 to "0", 1 to "1", 2 to "2", 3 to "3"),
                        selected = draft.breakCount,
                        onSelect = onSelectBreakCount
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    if (draft.breakCount == 0) {
                        Text(
                            text = "No breaks selected for this session.",
                            color = LockInColors.Muted,
                            style = MaterialTheme.typography.bodySmall
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${draft.breakCount} x ${draft.breakMinutesEach} min (${draft.totalBreakMinutes}m total)",
                                color = LockInColors.Ink,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                MatteSecondaryButton(
                                    text = "-1M",
                                    enabled = draft.breakMinutesEach > 1,
                                    onClick = { onAdjustBreakMinutes(-1) }
                                )
                                MatteSecondaryButton(
                                    text = "+1M",
                                    enabled = draft.breakMinutesEach < draft.maxBreakMinutesEach,
                                    onClick = { onAdjustBreakMinutes(1) }
                                )
                            }
                        }
                    }
                }
            }

            item(key = "pause_limit") {
                MatteCard {
                    Text(
                        text = "PAUSE LIMIT (NORMAL MODE)",
                        color = LockInColors.Ink,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    MatteSegmentedToggle(
                        options = SystemDConfig.PAUSE_LIMIT_PRESETS_MINUTES.map { it to "${it}M" },
                        selected = draft.pauseLimitMinutes,
                        onSelect = onSelectPauseLimit
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = if (uiState.demoMode) {
                            "Demo mode: 10s total pause limit, 5s warning. Normal mode uses ${draft.pauseLimitMinutes}m total (locked once started)."
                        } else {
                            "All pauses in Normal mode share this ${draft.pauseLimitMinutes}m total limit; locked once started."
                        },
                        color = LockInColors.Muted,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            item(key = "study_app") {
                MatteCard {
                    Text(
                        text = "ALLOWED STUDY APP",
                        color = LockInColors.Ink,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = draft.allowedStudyAppLabel ?: "None (optional — allow one study app for this session)",
                        color = LockInColors.Muted,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MatteSecondaryButton(
                            text = "CHOOSE APP",
                            onClick = { showAppPicker = true },
                            modifier = Modifier.weight(1f)
                        )
                        if (draft.allowedStudyAppPackage != null) {
                            MatteSecondaryButton(
                                text = "CLEAR",
                                onClick = { onSelectStudyApp(null) },
                                contentColor = LockInColors.Muted
                            )
                        }
                    }
                }
            }

            item(key = "tasks_card") {
                MatteCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "TODAY'S TASKS",
                            color = LockInColors.Ink,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "${uiState.sessionTasks.size} SELECTED",
                            color = LockInColors.Muted,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MatteTextField(
                            value = draft.quickTaskTitle,
                            onValueChange = onQuickTaskTitleChange,
                            placeholder = "Add task for session...",
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { onAddQuickTask() }),
                            modifier = Modifier.weight(1f)
                        )
                        MatteSecondaryButton(
                            text = "ADD",
                            enabled = draft.quickTaskTitle.isNotBlank(),
                            onClick = onAddQuickTask
                        )
                    }

                    if (uiState.todayTasks.isEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "No tasks yet. Add one above or pick from Today.",
                            color = LockInColors.Muted,
                            style = MaterialTheme.typography.bodySmall
                        )
                    } else {
                        Spacer(modifier = Modifier.height(10.dp))
                        uiState.todayTasks.forEach { task ->
                            MatteDivider()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onToggleTaskForSession(task.id) }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                MatteCheckBox(
                                    checked = task.selectedForSession,
                                    onToggle = { onToggleTaskForSession(task.id) }
                                )
                                Text(
                                    text = task.title,
                                    color = if (task.isDone) LockInColors.Muted else LockInColors.Ink,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        textDecoration = if (task.isDone) {
                                            TextDecoration.LineThrough
                                        } else {
                                            TextDecoration.None
                                        }
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(LockInColors.Card)
        ) {
            MatteDivider()
            Column(
                modifier = Modifier.padding(horizontal = LockInDimens.ScreenPadding, vertical = 12.dp)
            ) {
                MattePrimaryButton(
                    text = "START",
                    onClick = { showModeChoiceDialog = true }
                )
            }
        }
    }

    if (showModeChoiceDialog) {
        SessionModeChoiceDialog(
            onDismiss = { showModeChoiceDialog = false },
            onSelectMode = { isStrict ->
                showModeChoiceDialog = false
                onStartSession(isStrict)
            }
        )
    }

    if (showAppPicker) {
        StudyAppPickerDialog(
            apps = uiState.studyAppCandidates,
            onDismiss = { showAppPicker = false },
            onSelect = { selected ->
                onSelectStudyApp(selected)
                showAppPicker = false
            }
        )
    }
}

@Composable
private fun StudyAppPickerDialog(
    apps: List<InstalledAppInfo>,
    onDismiss: () -> Unit,
    onSelect: (InstalledAppInfo?) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(apps, query) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) apps
        else apps.filter {
            it.label.contains(trimmed, ignoreCase = true) ||
                it.packageName.contains(trimmed, ignoreCase = true)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = LockInColors.Card,
        titleContentColor = LockInColors.Ink,
        title = {
            Text(
                text = "ALLOWED STUDY APP",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MatteTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "Search apps..."
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp)
                ) {
                    item(key = "none_option") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = LockInDimens.MinTouchTarget)
                                .clickable { onSelect(null) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "None (no study app exception)",
                                color = LockInColors.Muted,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        MatteDivider()
                    }
                    items(filtered, key = { it.packageName }) { app ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = LockInDimens.MinTouchTarget)
                                .clickable { onSelect(app) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = app.label,
                                color = LockInColors.Ink,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        MatteDivider()
                    }
                }
            }
        },
        confirmButton = {
            MatteSecondaryButton(
                text = "CLOSE",
                onClick = onDismiss
            )
        }
    )
}

@Composable
private fun SessionModeChoiceDialog(
    onDismiss: () -> Unit,
    onSelectMode: (Boolean) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = LockInColors.Card,
        titleContentColor = LockInColors.Ink,
        title = {
            Text(
                text = "CHOOSE FOCUS MODE",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MatteCard(
                    containerColor = LockInColors.Matte,
                    borderColor = LockInColors.Line
                ) {
                    Text(
                        text = "NORMAL MODE",
                        color = LockInColors.Ink,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Allows you to pause and resume the focus timer during the session.",
                        color = LockInColors.Muted,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    MatteSecondaryButton(
                        text = "START NORMAL",
                        onClick = { onSelectMode(false) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                MatteCard(
                    containerColor = LockInColors.Matte,
                    borderColor = LockInColors.Orange
                ) {
                    Text(
                        text = "STRICT MODE",
                        color = LockInColors.Ink,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Cannot pause or turn off early. Runs until 00:00 (only accepted proof ends longer sessions early).",
                        color = LockInColors.Muted,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    MattePrimaryButton(
                        text = "START STRICT",
                        onClick = { onSelectMode(true) }
                    )
                }
            }
        },
        confirmButton = {
            MatteSecondaryButton(
                text = "CANCEL",
                onClick = onDismiss
            )
        }
    )
}
