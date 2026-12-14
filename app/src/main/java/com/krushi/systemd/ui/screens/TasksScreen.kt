package com.krushi.systemd.ui.screens

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.krushi.systemd.data.local.entity.TaskEntity
import com.krushi.systemd.ui.components.MatteCard
import com.krushi.systemd.ui.components.MatteCheckBox
import com.krushi.systemd.ui.components.MatteDivider
import com.krushi.systemd.ui.components.MattePrimaryButton
import com.krushi.systemd.ui.components.MatteScreenHeader
import com.krushi.systemd.ui.components.MatteSecondaryButton
import com.krushi.systemd.ui.components.MatteSegmentedToggle
import com.krushi.systemd.ui.components.MatteStatusTag
import com.krushi.systemd.ui.components.MatteTextField
import com.krushi.systemd.ui.state.TaskListTab
import com.krushi.systemd.ui.state.TasksUiState
import com.krushi.systemd.ui.theme.LockInColors
import com.krushi.systemd.ui.theme.LockInDimens
import java.util.Date

@Composable
fun TasksScreen(
    uiState: TasksUiState,
    versionName: String,
    isDemoMode: Boolean,
    onVersionTap: () -> Unit,
    onSelectTab: (TaskListTab) -> Unit,
    onDraftChange: (String) -> Unit,
    onAddTask: () -> Unit,
    onToggleDone: (Long) -> Unit,
    onToggleSession: (Long) -> Unit,
    onStartEdit: (TaskEntity) -> Unit,
    onEditDraftChange: (String) -> Unit,
    onSaveEdit: () -> Unit,
    onCancelEdit: () -> Unit,
    onDeleteTask: (Long) -> Unit,
    onSubmitNewProof: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(LockInColors.Matte),
        contentPadding = PaddingValues(horizontal = LockInDimens.ScreenPadding, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(LockInDimens.SectionGap)
    ) {
        item(key = "header") {
            MatteScreenHeader(
                title = "02 / TASKS & PROOF",
                versionName = versionName,
                isDemoMode = isDemoMode,
                onVersionTap = onVersionTap
            )
        }

        item(key = "view_toggle") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MatteSegmentedToggle(
                    options = listOf(
                        TaskListTab.TODAY to "TODAY",
                        TaskListTab.SESSION to "SESSION"
                    ),
                    selected = uiState.activeTab,
                    onSelect = onSelectTab
                )

                MatteCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${uiState.activeTab.label} · ${uiState.activeCounts.formatLabel().uppercase()}",
                            color = LockInColors.Ink,
                            style = MaterialTheme.typography.titleMedium
                        )
                        MatteStatusTag(
                            text = uiState.activeCounts.formatLabel().uppercase(),
                            dotColor = if (uiState.activeCounts.total > 0 && uiState.activeCounts.done == uiState.activeCounts.total) {
                                LockInColors.Green
                            } else {
                                LockInColors.Orange
                            }
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Today: ${uiState.todayCounts.formatLabel()}  |  Session: ${uiState.sessionCounts.formatLabel()}",
                        color = LockInColors.Muted,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        item(key = "add_task") {
            MatteCard {
                Text(
                    text = "ADD TASK",
                    color = LockInColors.Ink,
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MatteTextField(
                        value = uiState.draftTitle,
                        onValueChange = onDraftChange,
                        placeholder = "Add a study task...",
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { onAddTask() }),
                        modifier = Modifier.weight(1f)
                    )
                    MatteSecondaryButton(
                        text = "ADD",
                        enabled = uiState.draftTitle.isNotBlank(),
                        onClick = onAddTask
                    )
                }
                if (uiState.activeTab == TaskListTab.SESSION) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Tasks added on this tab are automatically selected for the session.",
                        color = LockInColors.Muted,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        if (uiState.visibleTasks.isEmpty()) {
            item(key = "empty_tasks") {
                MatteCard {
                    Text(
                        text = if (uiState.activeTab == TaskListTab.TODAY) {
                            "No tasks on today's list yet. Add a task above; unfinished tasks stay for tomorrow."
                        } else {
                            "No tasks selected for the session yet. Switch to Today to pick tasks or add one directly here."
                        },
                        color = LockInColors.Muted,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        } else {
            items(
                items = uiState.visibleTasks,
                key = { it.id }
            ) { task ->
                TaskRowCard(
                    task = task,
                    onToggleDone = { onToggleDone(task.id) },
                    onToggleSession = { onToggleSession(task.id) },
                    onEdit = { onStartEdit(task) },
                    onDelete = { onDeleteTask(task.id) }
                )
            }
        }

        item(key = "proof_vault") {
            MatteCard {
                Text(
                    text = "PROOF VAULT",
                    color = LockInColors.Ink,
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(modifier = Modifier.height(10.dp))
                MattePrimaryButton(
                    text = "SUBMIT NEW PROOF",
                    onClick = onSubmitNewProof
                )
                Spacer(modifier = Modifier.height(12.dp))
                if (uiState.proofRecords.isEmpty()) {
                    Text(
                        text = "No verified proofs yet. Submit a live photo or PDF of your notes.",
                        color = LockInColors.Muted,
                        style = MaterialTheme.typography.bodySmall
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        uiState.proofRecords.forEachIndexed { index, record ->
                            if (index > 0) {
                                MatteDivider()
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(LockInDimens.StatusDotSize)
                                            .clip(CircleShape)
                                            .background(LockInColors.Green)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Verified",
                                        color = LockInColors.Ink,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = record.taskTitle,
                                        color = LockInColors.Ink,
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = formatProofTime(record.verifiedAtEpochMs),
                                    color = LockInColors.Muted,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (uiState.editingTask != null) {
        AlertDialog(
            onDismissRequest = onCancelEdit,
            containerColor = LockInColors.Card,
            titleContentColor = LockInColors.Ink,
            title = {
                Text(
                    text = "EDIT TASK",
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                MatteTextField(
                    value = uiState.editDraftTitle,
                    onValueChange = onEditDraftChange,
                    placeholder = "Task title",
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onSaveEdit() })
                )
            },
            confirmButton = {
                MatteSecondaryButton(
                    text = "SAVE",
                    enabled = uiState.editDraftTitle.isNotBlank(),
                    onClick = onSaveEdit
                )
            },
            dismissButton = {
                MatteSecondaryButton(
                    text = "CANCEL",
                    onClick = onCancelEdit,
                    contentColor = LockInColors.Muted
                )
            }
        )
    }
}

@Composable
private fun TaskRowCard(
    task: TaskEntity,
    onToggleDone: () -> Unit,
    onToggleSession: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    MatteCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MatteCheckBox(
                checked = task.isDone,
                onToggle = onToggleDone
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = task.title,
                color = if (task.isDone) LockInColors.Muted else LockInColors.Ink,
                style = MaterialTheme.typography.bodyLarge.copy(
                    textDecoration = if (task.isDone) TextDecoration.LineThrough else TextDecoration.None
                ),
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onToggleDone)
                    .padding(vertical = 8.dp)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        MatteDivider()
        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SessionToggleChip(
                selected = task.selectedForSession,
                onClick = onToggleSession,
                modifier = Modifier.weight(1f)
            )
            MatteSecondaryButton(
                text = "EDIT",
                onClick = onEdit
            )
            MatteSecondaryButton(
                text = "DELETE",
                onClick = onDelete,
                contentColor = LockInColors.Muted
            )
        }
    }
}

@Composable
private fun SessionToggleChip(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = LockInDimens.MinTouchTarget)
            .clip(MaterialTheme.shapes.small)
            .background(if (selected) LockInColors.Charcoal else LockInColors.Matte)
            .border(
                width = LockInDimens.HairlineBorder,
                color = if (selected) LockInColors.Charcoal else LockInColors.Line,
                shape = MaterialTheme.shapes.small
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(LockInDimens.StatusDotSize)
                .clip(CircleShape)
                .background(if (selected) LockInColors.Orange else LockInColors.Muted)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = if (selected) "IN SESSION" else "+ SESSION",
            color = if (selected) LockInColors.Card else LockInColors.Ink,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1
        )
    }
}

private fun formatProofTime(epochMs: Long): String =
    runCatching {
        DateFormat.format("MMM d, HH:mm", Date(epochMs)).toString()
    }.getOrDefault("Verified")
