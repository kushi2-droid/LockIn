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
import com.krushi.systemd.ui.components.MatteCard
import com.krushi.systemd.ui.components.MatteDivider
import com.krushi.systemd.ui.components.MattePrimaryButton
import com.krushi.systemd.ui.components.MatteScreenHeader
import com.krushi.systemd.ui.components.MatteSecondaryButton
import com.krushi.systemd.ui.components.MatteStatusTag
import com.krushi.systemd.ui.theme.LockInColors
import com.krushi.systemd.ui.theme.LockInDimens

@Composable
fun PermissionChecklistScreen(
    state: PermissionChecklistState,
    versionName: String,
    isDemoMode: Boolean,
    onVersionTap: () -> Unit,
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
                if (!PermissionChecker.openNotificationSettings(context)) {
                    actionFeedback = "Notification permission denied. Enable it in App Info."
                } else {
                    actionFeedback = "Turn on Notifications in the settings screen that opened."
                }
            }
        } else {
            actionFeedback = null
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(LockInColors.Matte)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = LockInDimens.ScreenPadding, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(LockInDimens.SectionGap)
    ) {
        MatteScreenHeader(
            title = "LOCKIN",
            versionName = versionName,
            isDemoMode = isDemoMode,
            onVersionTap = onVersionTap
        )

        Text(
            text = "Grant Usage Access and Display Over Other Apps to continue. Notifications and battery exemption can be skipped and granted later.",
            color = LockInColors.Ink,
            style = MaterialTheme.typography.bodyLarge
        )

        MatteCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "REQUIRED ${state.requiredGrantedCount}/${PermissionChecklistState.REQUIRED_TOTAL}",
                    color = LockInColors.Ink,
                    style = MaterialTheme.typography.labelMedium
                )
                Text(
                    text = "OPTIONAL ${state.optionalGrantedCount}/${PermissionChecklistState.OPTIONAL_TOTAL}",
                    color = LockInColors.Muted,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            EightSegmentBar(
                elapsed = state.requiredGrantedCount.toLong(),
                total = PermissionChecklistState.REQUIRED_TOTAL.toLong(),
                filledColor = if (state.canContinue) LockInColors.Green else LockInColors.Orange
            )
        }

        if (actionFeedback != null) {
            MatteCard(borderColor = LockInColors.Red) {
                Text(
                    text = actionFeedback.orEmpty(),
                    color = LockInColors.Red,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        // Honest friction notice per SKILL.md
        MatteCard {
            Text(
                text = "FRICTION, NOT A SECURITY LOCK",
                color = LockInColors.Ink,
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "LockIn runs offline on your phone to add friction around distracting apps. You can still force-stop or uninstall it anytime. SMS and Camera are not requested here — only when you turn on parent alerts or capture proof.",
                color = LockInColors.Muted,
                style = MaterialTheme.typography.bodySmall
            )
        }

        PermissionRowCard(
            title = "USAGE ACCESS",
            description = "Detects when a blocked app opens in front and measures daily screen time.",
            isRequired = true,
            isGranted = state.usageAccessGranted,
            onAllow = {
                actionFeedback = null
                if (!PermissionChecker.openUsageAccessSettings(context)) {
                    actionFeedback = "Could not open Usage Access settings on this device."
                }
            }
        )

        PermissionRowCard(
            title = "DISPLAY OVER OTHER APPS",
            description = "Shows the full-screen lock shield and the movable floating timer pill.",
            isRequired = true,
            isGranted = state.overlayGranted,
            onAllow = {
                actionFeedback = null
                if (!PermissionChecker.openOverlaySettings(context)) {
                    actionFeedback = "Could not open overlay settings on this device."
                }
            }
        )

        PermissionRowCard(
            title = "NOTIFICATIONS",
            description = "Keeps the foreground focus timer notification visible while a session runs.",
            isRequired = false,
            isGranted = state.notificationsGranted,
            onAllow = {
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
            isRequired = false,
            isGranted = state.batteryExemptionGranted,
            onAllow = {
                actionFeedback = null
                if (!PermissionChecker.openBatteryOptimizationSettings(context)) {
                    actionFeedback = "Could not open battery optimization settings on this device."
                }
            }
        )

        UserManualCard(
            onOpenAppInfo = {
                actionFeedback = null
                if (!PermissionChecker.openAppDetailsSettings(context)) {
                    actionFeedback = "Could not open App Info on this device."
                }
            }
        )

        MattePrimaryButton(
            text = "CONTINUE",
            enabled = state.canContinue,
            onClick = onContinue
        )

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun PermissionRowCard(
    title: String,
    description: String,
    isRequired: Boolean,
    isGranted: Boolean,
    onAllow: () -> Unit
) {
    MatteCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                color = LockInColors.Ink,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            MatteStatusTag(
                text = if (isRequired) "REQUIRED" else "OPTIONAL",
                dotColor = if (isRequired) LockInColors.Ink else LockInColors.Muted,
                textColor = if (isRequired) LockInColors.Ink else LockInColors.Muted
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = description,
            color = LockInColors.Muted,
            style = MaterialTheme.typography.bodySmall
        )

        Spacer(modifier = Modifier.height(12.dp))
        MatteDivider()
        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            MatteStatusTag(
                text = if (isGranted) "GRANTED" else "NOT SET",
                dotColor = if (isGranted) LockInColors.Green else LockInColors.Line,
                textColor = if (isGranted) LockInColors.Ink else LockInColors.Muted,
                backgroundColor = LockInColors.Card
            )
            MatteSecondaryButton(
                text = if (isGranted) "SETTINGS" else "ALLOW",
                onClick = onAllow
            )
        }
    }
}

private data class ManualEntry(
    val title: String,
    val body: String
)

private val userManualEntries = listOf(
    ManualEntry(
        title = "01 · FOCUS SESSIONS & FLOATING PILL",
        body = "Pick 25, 45, 60, or 90 minutes, optional breaks (up to 20% of session length), and up to one allowed study app. Normal mode lets you pause/resume within a 10, 15, or 20 min total pause budget (2m warning; blocked apps stay locked while paused). Strict mode stays locked until the timer ends or you submit proof to finish early. While in the background, a movable pill below the status bar tracks live timer status."
    ),
    ManualEntry(
        title = "02 · APP RULES & DAILY LIMITS",
        body = "Under Rules, switch distracting apps ON in Blacklist mode, or use Whitelist mode where launcher apps start ON (including new installs). Android Settings, your default SMS app, unlock, payment screens, and active proof capture stay allowed. Once today's shared daily limit is used up, rule changes that loosen blocking take effect tomorrow."
    ),
    ManualEntry(
        title = "03 · OVERTIME & PARENT ALERTS",
        body = "Going past your daily limit triggers an 8-minute warning screen (5s) and red pill. Past 10 minutes of overtime, the hard lock removes Unlock anyway. If Parent Alerts are turned on after accepting both SMS previews, LockIn sends at most one 10m overtime SMS and one pause-timeout SMS per 24 hours."
    ),
    ManualEntry(
        title = "04 · TASKS, PROOF & REALITY REPORT",
        body = "Track Today and Session tasks under Tasks. Submit a live camera photo or a PDF modified during the session for offline ML Kit OCR verification (15+ words + task keyword, duplicate-checked). Open Reality to see your 7-day Waking Years projection and export receipt-style PNG or PDF Time Reports."
    ),
    ManualEntry(
        title = "05 · BACKGROUND & EMERGENCY EXIT",
        body = "On either lock screen you can hold Emergency Exit for 10 seconds if urgently needed. If your phone stops timers when the screen is off, allow unrestricted background battery use in App Info. You can reopen this guide anytime from Rules -> Permissions & Manual."
    )
)

@Composable
private fun UserManualCard(
    onOpenAppInfo: () -> Unit
) {
    var expanded by rememberSaveable { mutableStateOf(false) }

    MatteCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "USER MANUAL",
                color = LockInColors.Ink,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            MatteStatusTag(
                text = "QUICK GUIDE",
                dotColor = LockInColors.Orange
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "1. Grant Usage Access and Overlay, then select blocked apps and daily limits in Rules.\n2. Start a Normal or Strict focus session; the movable floating pill tracks status in the background.\n3. Verify breaks or Strict early exits offline with live camera/PDF study proof under Tasks, and export weekly Reality reports.",
            color = LockInColors.Muted,
            style = MaterialTheme.typography.bodySmall
        )

        if (expanded) {
            userManualEntries.forEach { entry ->
                Spacer(modifier = Modifier.height(12.dp))
                MatteDivider()
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = entry.title,
                    color = LockInColors.Ink,
                    style = MaterialTheme.typography.labelLarge
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = entry.body,
                    color = LockInColors.Muted,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            MatteSecondaryButton(
                text = "OPEN APP INFO",
                onClick = onOpenAppInfo,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        MatteSecondaryButton(
            text = if (expanded) "HIDE FULL MANUAL" else "READ FULL MANUAL",
            onClick = { expanded = !expanded },
            modifier = Modifier.fillMaxWidth()
        )
    }
}
