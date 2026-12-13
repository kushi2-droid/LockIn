package com.krushi.systemd.overlay

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.krushi.systemd.timer.EmergencyExitStatus
import com.krushi.systemd.timer.FocusSessionMath
import com.krushi.systemd.ui.components.EmergencyExitControl
import com.krushi.systemd.ui.components.MatteCard
import com.krushi.systemd.ui.components.MattePrimaryButton
import com.krushi.systemd.ui.components.MatteStatusTag
import com.krushi.systemd.ui.theme.LockInColors
import com.krushi.systemd.ui.theme.LockInDimens

/**
 * Full-screen Matte Hardware overlay shown when today's daily limit for blocked apps is used up
 * (design.md #9).
 */
@Composable
fun LimitReachedOverlayView(
    blockedAppName: String,
    usedMs: Long,
    limitMs: Long,
    overtimeMs: Long,
    allowUnlockAnyway: Boolean,
    emergencyStatus: EmergencyExitStatus,
    onCloseToHome: () -> Unit,
    onUnlockAnyway: () -> Unit,
    onEmergencyExit: () -> Unit
) {
    val rootModifier = Modifier
        .fillMaxSize()
        .background(LockInColors.Matte)
        .let { base ->
            if (!allowUnlockAnyway) base.border(LockInDimens.WarningBorder, LockInColors.Red) else base
        }
        .statusBarsPadding()
        .navigationBarsPadding()
        .padding(horizontal = LockInDimens.ScreenPadding, vertical = 20.dp)

    Column(
        modifier = rootModifier,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(LockInDimens.SectionGap)) {
            if (allowUnlockAnyway) {
                MatteStatusTag(
                    text = "DAILY LIMIT",
                    dotColor = LockInColors.Orange
                )

                Text(
                    text = "DAILY LIMIT OVER",
                    color = LockInColors.Ink,
                    style = MaterialTheme.typography.headlineLarge
                )
            } else {
                MatteStatusTag(
                    text = "OVERTIME LIMIT",
                    dotColor = LockInColors.Red,
                    textColor = LockInColors.Red,
                    borderColor = LockInColors.Red
                )

                Text(
                    text = "OVERTIME LIMIT OVER",
                    color = LockInColors.Red,
                    style = MaterialTheme.typography.headlineLarge
                )
            }

            MatteCard {
                Text(
                    text = "$blockedAppName is locked until midnight",
                    color = LockInColors.Ink,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = if (allowUnlockAnyway) {
                        "Used ${formatDurationLabel(usedMs)} of ${formatDurationLabel(limitMs)} daily limit today."
                    } else {
                        "Used ${formatDurationLabel(usedMs)} limit plus ${formatDurationLabel(overtimeMs)} overtime today."
                    },
                    color = LockInColors.Muted,
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            MattePrimaryButton(
                text = "CLOSE",
                onClick = onCloseToHome
            )

            if (allowUnlockAnyway) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = LockInDimens.MinTouchTarget)
                        .clickable(onClick = onUnlockAnyway),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Unlock anyway",
                        color = LockInColors.Muted,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            textDecoration = TextDecoration.Underline
                        ),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        EmergencyExitControl(
            status = emergencyStatus,
            onCompleted = onEmergencyExit
        )
    }
}

private fun formatDurationLabel(ms: Long): String {
    val totalSeconds = FocusSessionMath.ceilSeconds(ms)
    return if (totalSeconds >= 60L) {
        val mins = totalSeconds / 60L
        "${mins}m"
    } else {
        "${totalSeconds}s"
    }
}
