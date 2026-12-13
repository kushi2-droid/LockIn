package com.krushi.systemd.overlay

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.krushi.systemd.timer.EmergencyExitStatus
import com.krushi.systemd.timer.FocusSessionMath
import com.krushi.systemd.timer.FocusTimerSnapshot
import com.krushi.systemd.timer.ProofButtonState
import com.krushi.systemd.ui.components.EightSegmentBar
import com.krushi.systemd.ui.components.EmergencyExitControl
import com.krushi.systemd.ui.components.MatteCard
import com.krushi.systemd.ui.components.MattePrimaryButton
import com.krushi.systemd.ui.components.MatteSecondaryButton
import com.krushi.systemd.ui.components.MatteStatusTag
import com.krushi.systemd.ui.theme.LockInColors
import com.krushi.systemd.ui.theme.LockInDimens

/**
 * Full-screen Matte Hardware lock overlay shown during a Focus session when a blocked app opens
 * (design.md #8). Includes Strict-only proof button and 10-second Emergency Exit.
 */
@Composable
fun FocusLockOverlayView(
    blockedAppName: String,
    snapshot: FocusTimerSnapshot,
    activeTaskTitle: String?,
    emergencyStatus: EmergencyExitStatus,
    onReturnToFocus: () -> Unit,
    onUseBreak: () -> Unit,
    onEmergencyExit: () -> Unit
) {
    var proofStageNote by remember(blockedAppName, snapshot.isStrictMode) {
        mutableStateOf<String?>(null)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LockInColors.Matte)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = LockInDimens.ScreenPadding, vertical = 20.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(LockInDimens.SectionGap)
        ) {
            MatteStatusTag(
                text = if (snapshot.isStrictMode) "STRICT FOCUS LOCK" else "FOCUS LOCK",
                dotColor = LockInColors.Orange
            )

            Text(
                text = "BLOCKED: ${blockedAppName.uppercase()}",
                color = LockInColors.Ink,
                style = MaterialTheme.typography.headlineLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            MatteCard {
                Text(
                    text = if (snapshot.isPaused) "PAUSED (NORMAL) · MIN / SEC" else "MIN / SEC",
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
                    filledColor = if (snapshot.isPaused) LockInColors.Muted else LockInColors.Orange
                )
                if (snapshot.isPaused) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Timer is paused in Normal mode. Blocked apps stay locked.",
                        color = LockInColors.Muted,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            if (!activeTaskTitle.isNullOrBlank()) {
                MatteCard {
                    Text(
                        text = "CURRENT TASK",
                        color = LockInColors.Muted,
                        style = MaterialTheme.typography.labelSmall
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = activeTaskTitle,
                        color = LockInColors.Ink,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MattePrimaryButton(
                    text = "RETURN TO FOCUS",
                    onClick = onReturnToFocus
                )

                if (!snapshot.isPaused && snapshot.breaksRemaining > 0 && snapshot.breakDurationMs > 0L) {
                    val secs = FocusSessionMath.ceilSeconds(snapshot.breakDurationMs)
                    val label = if (secs >= 60L) "${secs / 60L}M" else "${secs}S"
                    MatteSecondaryButton(
                        text = "USE BREAK ($label)",
                        onClick = onUseBreak,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Proof button shown only during Strict sessions per rules.md & user specification.
                if (snapshot.isStrictMode) {
                    OverlayProofActionButton(
                        proofState = snapshot.proofButtonState,
                        onTapActive = {
                            proofStageNote = "Proof capture and verification will be added in Stage 6."
                        }
                    )
                    if (proofStageNote != null) {
                        MatteCard {
                            Text(
                                text = proofStageNote.orEmpty(),
                                color = LockInColors.Muted,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            EmergencyExitControl(
                status = emergencyStatus,
                onCompleted = onEmergencyExit
            )
        }
    }
}

@Composable
private fun OverlayProofActionButton(
    proofState: ProofButtonState,
    onTapActive: () -> Unit
) {
    when (proofState) {
        ProofButtonState.AddProof -> {
            MatteSecondaryButton(
                text = "ADD PROOF",
                onClick = onTapActive,
                modifier = Modifier.fillMaxWidth()
            )
        }

        is ProofButtonState.LockedCountdown -> {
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
