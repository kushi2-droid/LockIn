package com.krushi.systemd.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.krushi.systemd.data.model.OvertimeLogic
import com.krushi.systemd.data.model.RuleMode
import com.krushi.systemd.permissions.PermissionChecklistState
import com.krushi.systemd.timer.FocusSessionMath
import com.krushi.systemd.ui.components.MatteCard
import com.krushi.systemd.ui.components.MatteDivider
import com.krushi.systemd.ui.components.MatteScreenHeader
import com.krushi.systemd.ui.components.MatteSecondaryButton
import com.krushi.systemd.ui.components.MatteSegmentedToggle
import com.krushi.systemd.ui.components.MatteStatusTag
import com.krushi.systemd.ui.components.MatteSwitch
import com.krushi.systemd.ui.components.MatteTextField
import com.krushi.systemd.ui.state.AppRuleRowUi
import com.krushi.systemd.ui.state.RulesUiState
import com.krushi.systemd.ui.theme.LockInColors
import com.krushi.systemd.ui.theme.LockInDimens

@Composable
fun RulesScreen(
    uiState: RulesUiState,
    permissionState: PermissionChecklistState,
    versionName: String,
    isDemoMode: Boolean,
    onVersionTap: () -> Unit,
    onSelectRuleMode: (RuleMode) -> Unit,
    onSetDailyLimitMinutes: (Int) -> Unit,
    onToggleAppBlocked: (AppRuleRowUi, Boolean) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenParentAlert: () -> Unit,
    onShareDebugLogs: () -> Unit,
    onDeleteDebugLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showLimitDialog by rememberSaveable { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(LockInColors.Matte),
        contentPadding = PaddingValues(horizontal = LockInDimens.ScreenPadding, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(LockInDimens.SectionGap)
    ) {
        item(key = "header") {
            MatteScreenHeader(
                title = "04 / RULES",
                versionName = versionName,
                isDemoMode = isDemoMode,
                onVersionTap = onVersionTap
            )
        }

        item(key = "mode_card") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MatteSegmentedToggle(
                    options = listOf(
                        RuleMode.BLACKLIST to "BLACKLIST",
                        RuleMode.WHITELIST to "WHITELIST"
                    ),
                    selected = uiState.ruleMode,
                    enabled = !uiState.isSessionActive,
                    onSelect = onSelectRuleMode
                )

                MatteCard {
                    Text(
                        text = if (uiState.ruleMode == RuleMode.BLACKLIST) {
                            "Blacklist mode: Switch ON means blocked. All apps start allowed."
                        } else {
                            "Whitelist mode: Switch ON means blocked. Every app—including apps installed later—starts blocked until turned OFF."
                        },
                        color = LockInColors.Muted,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    MatteStatusTag(
                        text = if (uiState.isSessionActive) {
                            "RULES LOCKED DURING SESSION"
                        } else {
                            "RULES LOCK WHEN SESSION RUNS"
                        },
                        dotColor = if (uiState.isSessionActive) LockInColors.Orange else LockInColors.Line,
                        textColor = if (uiState.isSessionActive) LockInColors.Ink else LockInColors.Muted
                    )
                    if (uiState.pendingRuleModeTomorrow != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Tomorrow's mode: ${uiState.pendingRuleModeTomorrow.name.lowercase()}",
                            color = LockInColors.Ink,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (!uiState.deferralBanner.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = uiState.deferralBanner,
                            color = LockInColors.Ink,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }

        item(key = "limits_and_setup") {
            MatteCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "DAILY LIMIT",
                            color = LockInColors.Ink,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = formatMinutesLabel(uiState.dailyLimitMinutes),
                            color = LockInColors.Muted,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        if (uiState.effectiveLimitMs > 0L) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Used today: ${formatUsageDuration(uiState.usedBlockedMs)} / ${formatUsageDuration(uiState.effectiveLimitMs)}",
                                color = if (uiState.isDailyLimitExhausted) LockInColors.Ink else LockInColors.Muted,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        if (uiState.unlockedAnywayToday && uiState.overtimeMs > 0L) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Overtime today: ${formatUsageDuration(uiState.overtimeMs)}",
                                color = LockInColors.Red,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        if (uiState.pendingDailyLimitTomorrow != null) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Tomorrow: ${formatMinutesLabel(uiState.pendingDailyLimitTomorrow)}",
                                color = LockInColors.Ink,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        if (isDemoMode && uiState.dailyLimitMinutes > 0) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Demo mode: limit is 20s, warning at 8s, SMS at 20s overtime.",
                                color = LockInColors.Muted,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    MatteSecondaryButton(
                        text = "SET LIMIT",
                        enabled = !uiState.isSessionActive,
                        onClick = { showLimitDialog = true }
                    )
                }
                if (uiState.isDailyLimitExhausted) {
                    Spacer(modifier = Modifier.height(10.dp))
                    MatteStatusTag(
                        text = if (uiState.unlockedAnywayToday) "LIMIT USED UP · UNLOCKED TODAY" else "TODAY'S LIMIT USED UP",
                        dotColor = LockInColors.Orange
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                MatteDivider()
                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = "PARENT ALERT",
                            color = LockInColors.Ink,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        val anySmsFailed = uiState.lastSmsStatus == OvertimeLogic.SMS_STATUS_FAILED ||
                            uiState.pauseSmsStatus == OvertimeLogic.SMS_STATUS_FAILED
                        val alertSummary = when {
                            uiState.lastSmsStatus == OvertimeLogic.SMS_STATUS_SENT ||
                                uiState.pauseSmsStatus == OvertimeLogic.SMS_STATUS_SENT ->
                                "On · Last SMS confirmed sent"
                            uiState.lastSmsStatus == OvertimeLogic.SMS_STATUS_FAILED ->
                                "Overtime SMS failed: ${uiState.lastSmsStatusDetail.ifBlank { "Delivery failed" }}"
                            uiState.pauseSmsStatus == OvertimeLogic.SMS_STATUS_FAILED ->
                                "Pause SMS failed: ${uiState.pauseSmsStatusDetail.ifBlank { "Delivery failed" }}"
                            uiState.parentAlertsEnabled && isDemoMode ->
                                "On · Demo mode uses separate test number"
                            uiState.parentAlertsEnabled ->
                                "On · Overtime (10m) & pause alerts active"
                            else -> "Off · Turn on to agree to both alerts"
                        }
                        Text(
                            text = alertSummary,
                            color = if (anySmsFailed) LockInColors.Red else LockInColors.Muted,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    MatteSecondaryButton(
                        text = if (uiState.parentAlertsEnabled) "EDIT" else "SETUP",
                        onClick = onOpenParentAlert
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                MatteDivider()
                Spacer(modifier = Modifier.height(12.dp))

                val grantedCount =
                    permissionState.requiredGrantedCount + permissionState.optionalGrantedCount
                MatteSecondaryButton(
                    text = "PERMISSIONS & MANUAL ($grantedCount/4)",
                    onClick = onOpenPermissions,
                    modifier = Modifier.fillMaxWidth()
                )

                if (uiState.debugLogSummary.enabled) {
                    Spacer(modifier = Modifier.height(12.dp))
                    MatteDivider()
                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = "DEBUG TEST LOG",
                        color = LockInColors.Ink,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${uiState.debugLogSummary.folderPath} · ${uiState.debugLogSummary.fileCount} file(s) · ${formatLogBytes(uiState.debugLogSummary.todayBytes)} today",
                        color = LockInColors.Muted,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MatteSecondaryButton(
                            text = "SHARE LOG",
                            enabled = uiState.debugLogSummary.fileCount > 0,
                            onClick = onShareDebugLogs,
                            modifier = Modifier.weight(1f)
                        )
                        MatteSecondaryButton(
                            text = "DELETE LOGS",
                            enabled = uiState.debugLogSummary.fileCount > 0,
                            onClick = onDeleteDebugLogs,
                            contentColor = LockInColors.Red,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        item(key = "search_bar") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MatteTextField(
                    value = uiState.searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = "Search installed apps...",
                    trailingAction = if (uiState.searchQuery.isNotEmpty()) {
                        {
                            MatteSecondaryButton(
                                text = "CLEAR",
                                onClick = { onSearchQueryChange("") }
                            )
                        }
                    } else {
                        null
                    }
                )
                Text(
                    text = "${uiState.blockedCount} blocked · ${uiState.apps.size} of ${uiState.totalInstalledCount} shown",
                    color = LockInColors.Muted,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }

        when {
            uiState.isLoadingApps -> {
                item(key = "loading_apps") {
                    MatteCard {
                        Text(
                            text = "Loading installed apps...",
                            color = LockInColors.Muted,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            uiState.apps.isEmpty() -> {
                item(key = "no_apps") {
                    MatteCard {
                        Text(
                            text = "No apps match \"${uiState.searchQuery}\".",
                            color = LockInColors.Muted,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            else -> {
                items(
                    items = uiState.apps,
                    key = { it.packageName }
                ) { app ->
                    AppRuleRowCard(
                        app = app,
                        sessionLocked = uiState.isSessionActive,
                        onToggleBlocked = { blocked -> onToggleAppBlocked(app, blocked) }
                    )
                }
            }
        }
    }

    if (showLimitDialog) {
        DailyLimitPickerDialog(
            initialMinutes = uiState.dailyLimitMinutes,
            onDismiss = { showLimitDialog = false },
            onSave = { minutes ->
                onSetDailyLimitMinutes(minutes)
                showLimitDialog = false
            }
        )
    }
}

@Composable
private fun AppRuleRowCard(
    app: AppRuleRowUi,
    sessionLocked: Boolean,
    onToggleBlocked: (Boolean) -> Unit
) {
    val iconShape = RoundedCornerShape(8.dp)
    MatteCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (app.icon != null) {
                val painter = remember(app.icon) { BitmapPainter(app.icon) }
                Image(
                    painter = painter,
                    contentDescription = app.label,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(iconShape)
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(iconShape)
                        .background(LockInColors.Matte)
                        .border(LockInDimens.HairlineBorder, LockInColors.Line, iconShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = app.label.take(1).uppercase(),
                        color = LockInColors.Ink,
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.label,
                    color = LockInColors.Ink,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = app.packageName,
                    color = LockInColors.Muted,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (app.isAlwaysAllowed) {
                    Spacer(modifier = Modifier.height(6.dp))
                    MatteStatusTag(
                        text = "ALWAYS ALLOWED",
                        dotColor = LockInColors.Green
                    )
                } else if (!app.pendingTomorrowLabel.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    MatteStatusTag(
                        text = app.pendingTomorrowLabel.uppercase(),
                        dotColor = LockInColors.Orange
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            if (app.isAlwaysAllowed) {
                MatteSwitch(
                    checked = false,
                    onCheckedChange = {},
                    enabled = false
                )
            } else {
                MatteSwitch(
                    checked = app.isBlocked,
                    onCheckedChange = onToggleBlocked,
                    enabled = !sessionLocked
                )
            }
        }
    }
}

@Composable
private fun DailyLimitPickerDialog(
    initialMinutes: Int,
    onDismiss: () -> Unit,
    onSave: (Int) -> Unit
) {
    var minutes by remember(initialMinutes) { mutableIntStateOf(initialMinutes) }
    val presets = listOf(0, 15, 30, 60, 120, 180)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = LockInColors.Card,
        titleContentColor = LockInColors.Ink,
        title = {
            Text(
                text = "DAILY LIMIT",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = formatMinutesLabel(minutes),
                    color = LockInColors.Ink,
                    style = MaterialTheme.typography.headlineLarge
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MatteSecondaryButton(
                        text = "-15M",
                        enabled = minutes >= 15,
                        onClick = { minutes = (minutes - 15).coerceAtLeast(0) },
                        modifier = Modifier.weight(1f)
                    )
                    MatteSecondaryButton(
                        text = "+15M",
                        enabled = minutes <= 705,
                        onClick = { minutes = (minutes + 15).coerceAtMost(720) },
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    presets.take(3).forEach { preset ->
                        MatteSecondaryButton(
                            text = if (preset == 0) "OFF" else formatShortChip(preset),
                            onClick = { minutes = preset },
                            borderColor = if (minutes == preset) LockInColors.Ink else LockInColors.Line,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    presets.drop(3).forEach { preset ->
                        MatteSecondaryButton(
                            text = formatShortChip(preset),
                            onClick = { minutes = preset },
                            borderColor = if (minutes == preset) LockInColors.Ink else LockInColors.Line,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        },
        confirmButton = {
            MatteSecondaryButton(
                text = "SAVE",
                onClick = { onSave(minutes) }
            )
        },
        dismissButton = {
            MatteSecondaryButton(
                text = "CANCEL",
                onClick = onDismiss,
                contentColor = LockInColors.Muted
            )
        }
    )
}

private fun formatMinutesLabel(minutes: Int): String {
    if (minutes <= 0) return "Off"
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0 -> "${m}m per day"
        m == 0 -> "${h}h 00m per day"
        else -> "${h}h ${m.toString().padStart(2, '0')}m per day"
    }
}

private fun formatShortChip(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0 -> "${m}M"
        m == 0 -> "${h}H"
        else -> "${h}H${m}M"
    }
}

private fun formatUsageDuration(ms: Long): String {
    val totalSeconds = FocusSessionMath.ceilSeconds(ms)
    return if (totalSeconds >= 60L) {
        "${totalSeconds / 60L}m"
    } else {
        "${totalSeconds}s"
    }
}

private fun formatLogBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024L
    if (kb < 1024L) return "$kb KB"
    val mbTenths = (bytes * 10L) / (1024L * 1024L)
    return "${mbTenths / 10L}.${mbTenths % 10L} MB"
}
