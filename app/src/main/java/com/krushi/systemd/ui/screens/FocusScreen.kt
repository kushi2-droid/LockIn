package com.krushi.systemd.ui.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.krushi.systemd.data.local.entity.FocusSessionLogEntity
import com.krushi.systemd.permissions.PermissionChecklistState
import com.krushi.systemd.timer.FocusEvaluation
import com.krushi.systemd.timer.FocusSessionMath
import com.krushi.systemd.timer.FocusTimerSnapshot
import com.krushi.systemd.timer.ProofButtonState
import com.krushi.systemd.ui.components.EightSegmentBar
import com.krushi.systemd.ui.components.MatteCard
import com.krushi.systemd.ui.components.MatteCheckBox
import com.krushi.systemd.ui.components.MatteDivider
import com.krushi.systemd.ui.components.MattePrimaryButton
import com.krushi.systemd.ui.components.MatteScreenHeader
import com.krushi.systemd.ui.components.MatteSecondaryButton
import com.krushi.systemd.ui.components.MatteStatusTag
import com.krushi.systemd.ui.state.FocusUiState
import com.krushi.systemd.ui.state.RulesUiState
import com.krushi.systemd.ui.theme.LockInColors
import com.krushi.systemd.ui.theme.LockInDimens
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun FocusScreen(
    uiState: FocusUiState,
    rulesState: RulesUiState,
    permissionState: PermissionChecklistState,
    versionName: String,
    onVersionTap: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenSetup: () -> Unit,
    onPauseFocus: () -> Unit,
    onResumeFocus: () -> Unit,
    onUseBreak: () -> Unit,
    onEndBreakEarly: () -> Unit,
    onToggleTaskDone: (Long) -> Unit,
    onOpenProofCapture: () -> Unit,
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
                title = "01 / FOCUS",
                versionName = versionName,
                isDemoMode = uiState.demoMode,
                onVersionTap = onVersionTap
            )
        }

        if (!permissionState.allRecommendedGranted) {
            item(key = "perm_banner") {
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
                        text = when {
                            !permissionState.canContinue ->
                                "Usage Access or Display Over Other Apps is turned off. Re-grant both in Setup."
                            !permissionState.notificationsGranted ->
                                "Notifications are off — session-complete alerts won't appear when the screen is off."
                            else ->
                                "Battery exemption improves timer reliability when the screen is off."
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
        }

        when (val eval = uiState.evaluation) {
            is FocusEvaluation.Running -> {
                val snapshot = eval.snapshot
                item(key = "running_timer") {
                    RunningTimerCard(snapshot = snapshot)
                }

                item(key = "running_status") {
                    RunningStatusCard(
                        snapshot = snapshot,
                        onPauseFocus = onPauseFocus,
                        onResumeFocus = onResumeFocus,
                        onUseBreak = onUseBreak,
                        onEndBreakEarly = onEndBreakEarly
                    )
                }

                item(key = "session_tasks") {
                    MatteCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "SESSION TASKS",
                                color = LockInColors.Ink,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = uiState.sessionCounts.formatLabel().uppercase(),
                                color = LockInColors.Muted,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }

                        if (uiState.sessionTasks.isEmpty()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "No tasks selected for this session.",
                                color = LockInColors.Muted,
                                style = MaterialTheme.typography.bodySmall
                            )
                        } else {
                            Spacer(modifier = Modifier.height(8.dp))
                            uiState.sessionTasks.forEach { task ->
                                MatteDivider()
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onToggleTaskDone(task.id) }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    MatteCheckBox(
                                        checked = task.isDone,
                                        onToggle = { onToggleTaskDone(task.id) }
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

                if (snapshot.isStrictMode) {
                    item(key = "proof_button") {
                        FocusProofActionButton(
                            proofState = snapshot.proofButtonState,
                            onTapActive = onOpenProofCapture
                        )
                    }
                }
            }

            else -> {
                item(key = "idle_card") {
                    IdleSummaryCard(
                        uiState = uiState,
                        rulesState = rulesState
                    )
                }

                item(key = "start_button") {
                    MattePrimaryButton(
                        text = "START SESSION",
                        onClick = onOpenSetup
                    )
                }
            }
        }
    }
}

@Composable
private fun RunningTimerCard(snapshot: FocusTimerSnapshot) {
    val modeTag = if (snapshot.isStrictMode) "STRICT" else "NORMAL"
    val eyebrow = when {
        snapshot.isOnBreak -> "BREAK · MIN / SEC"
        snapshot.isPaused -> "PAUSED ($modeTag) · MIN / SEC"
        else -> "$modeTag · MIN / SEC"
    }
    val barColor = when {
        snapshot.isOnBreak -> LockInColors.Green
        snapshot.isPaused -> LockInColors.Muted
        else -> LockInColors.Orange
    }
    MatteCard {
        Text(
            text = eyebrow,
            color = LockInColors.Muted,
            style = MaterialTheme.typography.labelSmall
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = FocusSessionMath.formatMmSs(snapshot.displayRemainingMs),
            color = LockInColors.Ink,
            style = MaterialTheme.typography.displayLarge
        )
        Spacer(modifier = Modifier.height(14.dp))
        EightSegmentBar(
            elapsed = snapshot.focusedElapsedMs,
            total = snapshot.totalFocusDurationMs,
            filledColor = barColor
        )
    }
}

@Composable
private fun RunningStatusCard(
    snapshot: FocusTimerSnapshot,
    onPauseFocus: () -> Unit,
    onResumeFocus: () -> Unit,
    onUseBreak: () -> Unit,
    onEndBreakEarly: () -> Unit
) {
    val breaksText = when (snapshot.breaksRemaining) {
        0 -> "No breaks left"
        1 -> "1 break left"
        else -> "${snapshot.breaksRemaining} breaks left"
    }
    val tagText = when {
        snapshot.isOnBreak -> "ON BREAK"
        snapshot.isPaused -> "PAUSED · NORMAL"
        snapshot.isStrictMode -> "LOCKED · STRICT"
        else -> "LOCKED · NORMAL"
    }
    val dotColor = when {
        snapshot.isOnBreak -> LockInColors.Green
        snapshot.isPaused -> LockInColors.Muted
        else -> LockInColors.Orange
    }

    MatteCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            MatteStatusTag(
                text = tagText,
                dotColor = dotColor
            )
            Text(
                text = breaksText.uppercase(),
                color = LockInColors.Ink,
                style = MaterialTheme.typography.labelSmall
            )
        }

        if (!snapshot.allowedStudyAppPackage.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Study app allowed: ${snapshot.allowedStudyAppLabel ?: snapshot.allowedStudyAppPackage}",
                color = LockInColors.Muted,
                style = MaterialTheme.typography.bodySmall
            )
        }

        if (snapshot.isStrictMode && !snapshot.isOnBreak) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Strict mode: timer runs until 00:00 (longer sessions can end early after verified proof).",
                color = LockInColors.Muted,
                style = MaterialTheme.typography.bodySmall
            )
        }

        if (snapshot.isOnBreak) {
            Spacer(modifier = Modifier.height(12.dp))
            MatteSecondaryButton(
                text = "END BREAK EARLY",
                onClick = onEndBreakEarly,
                modifier = Modifier.fillMaxWidth()
            )
        } else if (snapshot.isPaused) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = when {
                    snapshot.isPauseExhausted ->
                        "Pause limit over (${FocusSessionMath.formatMmSs(snapshot.pauseLimitMs)}) — logged incomplete. Blocked apps stay locked."
                    snapshot.isPauseWarningActive ->
                        "Warning: pause limit ends in ${FocusSessionMath.formatMmSs(snapshot.pauseRemainingMs)}."
                    else ->
                        "Pause time left: ${FocusSessionMath.formatMmSs(snapshot.pauseRemainingMs)} of ${FocusSessionMath.formatMmSs(snapshot.pauseLimitMs)}."
                },
                color = if (snapshot.isPauseWarningActive || snapshot.isPauseExhausted) {
                    LockInColors.Red
                } else {
                    LockInColors.Muted
                },
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(modifier = Modifier.height(12.dp))
            MattePrimaryButton(
                text = if (snapshot.isPauseExhausted) "PAUSED · APPS LOCKED" else "RESUME FOCUS",
                enabled = !snapshot.isPauseExhausted,
                onClick = onResumeFocus
            )
        } else {
            if (!snapshot.isStrictMode && snapshot.pauseLimitMs > 0L) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Pause time left: ${FocusSessionMath.formatMmSs(snapshot.pauseRemainingMs)} of ${FocusSessionMath.formatMmSs(snapshot.pauseLimitMs)}",
                    color = LockInColors.Muted,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (!snapshot.isStrictMode) {
                Spacer(modifier = Modifier.height(12.dp))
                MatteSecondaryButton(
                    text = "PAUSE TIMER",
                    onClick = onPauseFocus,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (snapshot.breaksRemaining > 0 && snapshot.breakDurationMs > 0L) {
                Spacer(modifier = Modifier.height(10.dp))
                val breakLabel = formatBreakDurationShort(snapshot.breakDurationMs)
                MatteSecondaryButton(
                    text = "USE BREAK ($breakLabel)",
                    onClick = onUseBreak,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun IdleSummaryCard(
    uiState: FocusUiState,
    rulesState: RulesUiState
) {
    MatteCard {
        MatteStatusTag(
            text = "IDLE · READY",
            dotColor = LockInColors.Line,
            textColor = LockInColors.Muted
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "No focus session running.",
            color = LockInColors.Ink,
            style = MaterialTheme.typography.titleMedium
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Rules: ${rulesState.ruleMode.name.lowercase()} (${rulesState.blockedCount} apps blocked)  |  Session tasks: ${uiState.sessionCounts.formatLabel()}",
            color = LockInColors.Muted,
            style = MaterialTheme.typography.bodySmall
        )
        if (uiState.latestSessionLog != null) {
            Spacer(modifier = Modifier.height(12.dp))
            MatteDivider()
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = formatLastSessionLine(uiState.latestSessionLog),
                color = LockInColors.Ink,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun FocusProofActionButton(
    proofState: ProofButtonState,
    onTapActive: () -> Unit
) {
    when (proofState) {
        ProofButtonState.AddProof -> {
            MattePrimaryButton(
                text = "ADD PROOF",
                onClick = onTapActive
            )
        }

        is ProofButtonState.LockedCountdown -> {
            // Disabled grey button per design.md ("Upload proof in 12:00")
            Button(
                onClick = {},
                enabled = false,
                shape = MaterialTheme.shapes.small,
                colors = ButtonDefaults.buttonColors(
                    disabledContainerColor = LockInColors.Line,
                    disabledContentColor = LockInColors.Muted
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = LockInDimens.PrimaryButtonHeight)
            ) {
                Text(
                    text = "UPLOAD PROOF IN ${FocusSessionMath.formatMmSs(proofState.remainingMs)}",
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        ProofButtonState.UploadReady -> {
            MattePrimaryButton(
                text = "UPLOAD PROOF",
                onClick = onTapActive
            )
        }
    }
}

private fun formatBreakDurationShort(durationMs: Long): String {
    val totalSeconds = FocusSessionMath.ceilSeconds(durationMs)
    return if (totalSeconds >= 60L) {
        "${totalSeconds / 60L}M"
    } else {
        "${totalSeconds}S"
    }
}

private fun formatLastSessionLine(log: FocusSessionLogEntity): String {
    val formatter = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())
    val endClock = formatter.format(Instant.ofEpochMilli(log.endedAtEpochMs))
    val durationLabel = if (log.focusedDurationMs >= 60_000L) {
        "${log.focusedDurationMs / 60_000L}m"
    } else {
        "${log.focusedDurationMs / 1_000L}s"
    }
    return "Last session: $durationLabel completed (scheduled end $endClock)"
}
