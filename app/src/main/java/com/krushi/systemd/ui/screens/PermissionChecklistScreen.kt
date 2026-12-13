package com.krushi.systemd.ui.screens

import android.Manifest
import android.app.Activity
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import com.krushi.systemd.permissions.PermissionChecker
import com.krushi.systemd.permissions.PermissionChecklistState
import com.krushi.systemd.ui.components.EightSegmentBar
import com.krushi.systemd.ui.components.OneBitCard
import com.krushi.systemd.ui.components.OneBitPrimaryButton
import com.krushi.systemd.ui.components.OneBitSecondaryButton
import com.krushi.systemd.ui.components.OneBitStatusBadge
import com.krushi.systemd.ui.theme.SystemDColors
import com.krushi.systemd.ui.theme.SystemDDimens

@Composable
fun PermissionChecklistScreen(
    state: PermissionChecklistState,
    onRefreshPermissions: () -> Unit,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = context as? Activity
    var askedNotificationOnce by rememberSaveable { mutableStateOf(false) }
    var actionFeedback by remember { mutableStateOf<String?>(null) }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        askedNotificationOnce = true
        onRefreshPermissions()
        if (!granted) {
            val canShowRationale = activity?.let {
                ActivityCompat.shouldShowRequestPermissionRationale(
                    it,
                    Manifest.permission.POST_NOTIFICATIONS
                )
            } ?: false
            if (!canShowRationale) {
                actionFeedback = "Notification permission denied. Use App Settings to enable it later."
            }
        } else {
            actionFeedback = null
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SystemDColors.BgOled)
            .padding(horizontal = SystemDDimens.ScreenPadding)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = "SETUP // PERMISSIONS",
            color = SystemDColors.InkWhite,
            style = MaterialTheme.typography.headlineLarge
        )

        Text(
            text = "Grant Usage Access and Display Over Other Apps to continue. Notifications and battery exemption are optional and can be enabled later.",
            color = SystemDColors.MutedGrey,
            style = MaterialTheme.typography.bodyMedium
        )

        OneBitCard(
            borderColor = if (state.canContinue) SystemDColors.AcidLime else SystemDColors.InkWhite
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "REQUIRED: ${state.requiredGrantedCount}/${PermissionChecklistState.REQUIRED_TOTAL}",
                    color = SystemDColors.InkWhite,
                    style = MaterialTheme.typography.labelLarge
                )
                Text(
                    text = "OPTIONAL: ${state.optionalGrantedCount}/${PermissionChecklistState.OPTIONAL_TOTAL}",
                    color = SystemDColors.MutedGrey,
                    style = MaterialTheme.typography.labelMedium
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            EightSegmentBar(
                elapsed = state.requiredGrantedCount.toLong(),
                total = PermissionChecklistState.REQUIRED_TOTAL.toLong(),
                fillColor = if (state.canContinue) SystemDColors.AcidLime else SystemDColors.InkWhite,
                borderColor = if (state.canContinue) SystemDColors.AcidLime else SystemDColors.InkWhite
            )
        }

        // Honest friction notice per SKILL.md
        OneBitCard(borderColor = SystemDColors.SubtleGrey) {
            Text(
                text = "FRICTION, NOT A SECURITY LOCK",
                color = SystemDColors.InkWhite,
                style = MaterialTheme.typography.labelLarge
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "LockIn runs offline on your phone and adds deliberate friction to distracting apps. You can still force-stop or uninstall it anytime. SMS and Camera are not requested here — only when you turn on parent alerts or capture proof.",
                color = SystemDColors.MutedGrey,
                style = MaterialTheme.typography.bodySmall
            )
        }

        Text(
            text = "REQUIRED TO CONTINUE",
            color = SystemDColors.InkWhite,
            style = MaterialTheme.typography.labelLarge
        )

        PermissionRowCard(
            title = "USAGE ACCESS",
            description = "Detects when a blocked app opens in the foreground and measures daily screen time.",
            isGranted = state.usageAccessGranted,
            isRequired = true,
            actionLabel = if (state.usageAccessGranted) "SETTINGS" else "GRANT",
            onAction = {
                actionFeedback = null
                if (!PermissionChecker.openUsageAccessSettings(context)) {
                    actionFeedback = "Could not open Usage Access settings on this device."
                }
            }
        )

        PermissionRowCard(
            title = "DISPLAY OVER OTHER APPS",
            description = "Shows the full-screen lock shield and the movable floating timer pill.",
            isGranted = state.overlayGranted,
            isRequired = true,
            actionLabel = if (state.overlayGranted) "SETTINGS" else "GRANT",
            onAction = {
                actionFeedback = null
                if (!PermissionChecker.openOverlaySettings(context)) {
                    actionFeedback = "Could not open overlay settings on this device."
                }
            }
        )

        Spacer(modifier = Modifier.height(2.dp))

        Text(
            text = "OPTIONAL (CAN SKIP FOR NOW)",
            color = SystemDColors.MutedGrey,
            style = MaterialTheme.typography.labelLarge
        )

        PermissionRowCard(
            title = "NOTIFICATIONS",
            description = "Keeps the foreground focus timer notification visible while a session runs.",
            isGranted = state.notificationsGranted,
            isRequired = false,
            actionLabel = if (state.notificationsGranted) "SETTINGS" else "ALLOW",
            onAction = {
                actionFeedback = null
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !state.notificationsGranted) {
                    val shouldRationale = activity?.let {
                        ActivityCompat.shouldShowRequestPermissionRationale(
                            it,
                            Manifest.permission.POST_NOTIFICATIONS
                        )
                    } ?: false
                    if (!askedNotificationOnce || shouldRationale) {
                        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else if (!PermissionChecker.openNotificationSettings(context)) {
                        actionFeedback = "Could not open notification settings on this device."
                    }
                } else if (!PermissionChecker.openNotificationSettings(context)) {
                    actionFeedback = "Could not open notification settings on this device."
                }
            }
        )

        PermissionRowCard(
            title = "BATTERY EXEMPTION",
            description = "Helps keep the focus timer running reliably when the screen is off.",
            isGranted = state.batteryExemptionGranted,
            isRequired = false,
            actionLabel = if (state.batteryExemptionGranted) "SETTINGS" else "ALLOW",
            onAction = {
                actionFeedback = null
                if (!PermissionChecker.openBatteryOptimizationSettings(context)) {
                    actionFeedback = "Could not open battery optimization settings on this device."
                }
            }
        )

        // Short vivo background help card without guessing OEM menu names
        val isVivo = remember { PermissionChecker.isVivoDevice() }
        OneBitCard(borderColor = SystemDColors.SubtleGrey) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "VIVO BACKGROUND NOTE",
                    color = SystemDColors.InkWhite,
                    style = MaterialTheme.typography.labelLarge
                )
                if (isVivo) {
                    OneBitStatusBadge(
                        text = "VIVO DETECTED",
                        backgroundColor = SystemDColors.BgOled,
                        contentColor = SystemDColors.AcidLime,
                        borderColor = SystemDColors.AcidLime
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "vivo phones have extra controls for auto-start and background battery use outside Android's standard battery prompt. Check those settings directly on your phone for LockIn so background timers are not stopped.",
                color = SystemDColors.MutedGrey,
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(modifier = Modifier.height(10.dp))
            OneBitSecondaryButton(
                text = "OPEN APP INFO",
                onClick = {
                    actionFeedback = null
                    if (!PermissionChecker.openAppDetailsSettings(context)) {
                        actionFeedback = "Could not open App Info on this device."
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (actionFeedback != null) {
            Text(
                text = actionFeedback.orEmpty(),
                color = SystemDColors.HazardRed,
                style = MaterialTheme.typography.bodySmall
            )
        }

        OneBitPrimaryButton(
            text = if (state.canContinue) "CONTINUE" else "GRANT REQUIRED PERMISSIONS",
            enabled = state.canContinue,
            onClick = onContinue
        )

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun PermissionRowCard(
    title: String,
    description: String,
    isGranted: Boolean,
    isRequired: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    OneBitCard(
        borderColor = if (isGranted) SystemDColors.AcidLime else SystemDColors.InkWhite
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                color = SystemDColors.InkWhite,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            when {
                isGranted -> OneBitStatusBadge(
                    text = "GRANTED",
                    backgroundColor = SystemDColors.AcidLime,
                    contentColor = SystemDColors.BgOled
                )
                isRequired -> OneBitStatusBadge(
                    text = "REQUIRED",
                    backgroundColor = SystemDColors.BgOled,
                    contentColor = SystemDColors.InkWhite,
                    borderColor = SystemDColors.InkWhite
                )
                else -> OneBitStatusBadge(
                    text = "OPTIONAL",
                    backgroundColor = SystemDColors.BgOled,
                    contentColor = SystemDColors.MutedGrey,
                    borderColor = SystemDColors.SubtleGrey
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = description,
            color = SystemDColors.MutedGrey,
            style = MaterialTheme.typography.bodySmall
        )

        Spacer(modifier = Modifier.height(12.dp))

        OneBitSecondaryButton(
            text = actionLabel,
            onClick = onAction,
            borderColor = if (isGranted) SystemDColors.SubtleGrey else SystemDColors.InkWhite,
            contentColor = if (isGranted) SystemDColors.MutedGrey else SystemDColors.InkWhite,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
