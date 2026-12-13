package com.krushi.systemd.overlay

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.krushi.systemd.data.model.OvertimeLogic
import com.krushi.systemd.data.model.OvertimeWarningState
import com.krushi.systemd.timer.EmergencyExitStatus
import com.krushi.systemd.ui.components.EmergencyExitControl
import com.krushi.systemd.ui.components.MatteCard
import com.krushi.systemd.ui.components.MattePrimaryButton
import com.krushi.systemd.ui.components.MatteStatusTag
import com.krushi.systemd.ui.theme.LockInColors
import com.krushi.systemd.ui.theme.LockInDimens

/**
 * Full-screen red-bordered Matte Hardware overlay shown for 5 seconds at 8 minutes overtime
 * (design.md #10), before shrinking to the red warning floating pill.
 */
@Composable
fun OvertimeWarningOverlayView(
    blockedAppName: String,
    warningState: OvertimeWarningState,
    emergencyStatus: EmergencyExitStatus,
    onCloseToHome: () -> Unit,
    onEmergencyExit: () -> Unit,
    onEmergencyHoldChanged: (Boolean) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LockInColors.Matte)
            .border(LockInDimens.WarningBorder, LockInColors.Red)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = LockInDimens.ScreenPadding, vertical = 20.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(LockInDimens.SectionGap)) {
            MatteStatusTag(
                text = "OVERTIME WARNING",
                dotColor = LockInColors.Red,
                textColor = LockInColors.Red,
                borderColor = LockInColors.Red
            )

            Text(
                text = OvertimeLogic.buildWarningHeading(warningState),
                color = LockInColors.Red,
                style = MaterialTheme.typography.headlineLarge
            )

            MatteCard {
                Text(
                    text = "$blockedAppName is past today's limit",
                    color = LockInColors.Ink,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = if (warningState.showSmsCountdown) {
                        "Close this app before the countdown reaches 00:00."
                    } else {
                        "Overtime past your daily limit is running while you stay here."
                    },
                    color = LockInColors.Muted,
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            MattePrimaryButton(
                text = "CLOSE APP",
                onClick = onCloseToHome,
                containerColor = LockInColors.Red,
                contentColor = LockInColors.Card
            )
        }

        EmergencyExitControl(
            status = emergencyStatus,
            onCompleted = onEmergencyExit,
            onHoldingChanged = onEmergencyHoldChanged
        )
    }
}
