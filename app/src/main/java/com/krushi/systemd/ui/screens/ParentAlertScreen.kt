package com.krushi.systemd.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.data.model.OvertimeLogic
import com.krushi.systemd.permissions.PermissionChecker
import com.krushi.systemd.sms.ParentSmsSender
import com.krushi.systemd.ui.components.MatteCard
import com.krushi.systemd.ui.components.MatteDivider
import com.krushi.systemd.ui.components.MattePrimaryButton
import com.krushi.systemd.ui.components.MatteScreenHeader
import com.krushi.systemd.ui.components.MatteSecondaryButton
import com.krushi.systemd.ui.components.MatteStatusTag
import com.krushi.systemd.ui.components.MatteSwitch
import com.krushi.systemd.ui.components.MatteTextField
import com.krushi.systemd.ui.state.RulesUiState
import com.krushi.systemd.ui.theme.LockInColors
import com.krushi.systemd.ui.theme.LockInDimens
import java.util.Date

@Composable
fun ParentAlertScreen(
    uiState: RulesUiState,
    versionName: String,
    isDemoMode: Boolean,
    onVersionTap: () -> Unit,
    onBack: () -> Unit,
    onSaveParentAlertSettings: (
        studentName: String,
        parentPhone: String,
        demoPhone: String,
        enabled: Boolean,
        subscriptionId: Int
    ) -> Unit
) {
    val context = LocalContext.current
    var draftName by rememberSaveable(uiState.parentStudentName) {
        mutableStateOf(uiState.parentStudentName)
    }
    var draftParentPhone by rememberSaveable(uiState.parentPhone) {
        mutableStateOf(uiState.parentPhone)
    }
    var draftDemoPhone by rememberSaveable(uiState.demoPhone) {
        mutableStateOf(uiState.demoPhone)
    }
    var draftEnabled by rememberSaveable(uiState.parentAlertsEnabled) {
        mutableStateOf(uiState.parentAlertsEnabled)
    }
    var draftSubId by rememberSaveable(uiState.parentSmsSubscriptionId) {
        mutableIntStateOf(uiState.parentSmsSubscriptionId)
    }
    var hasSmsPermission by remember {
        mutableStateOf(PermissionChecker.hasSendSmsPermission(context))
    }
    var simInspection by remember {
        mutableStateOf(ParentSmsSender.inspectSims(context))
    }
    var validationMessage by remember { mutableStateOf<String?>(null) }
    var permissionDeniedNote by remember { mutableStateOf(false) }

    val smsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasSmsPermission = granted || ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED
        if (hasSmsPermission) {
            permissionDeniedNote = false
            draftEnabled = true
            validationMessage = null
        } else {
            draftEnabled = false
            permissionDeniedNote = true
            validationMessage = "SMS permission is required only when Parent alerts are turned on."
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        hasSmsPermission = PermissionChecker.hasSendSmsPermission(context)
        simInspection = ParentSmsSender.inspectSims(context)
    }

    BackHandler { onBack() }

    val demoMatchesParent = isDemoMode &&
        draftParentPhone.isNotBlank() &&
        draftDemoPhone.isNotBlank() &&
        OvertimeLogic.phonesReferToSameNumber(draftDemoPhone, draftParentPhone)

    val needsSimSelection = !simInspection.hasDefaultSmsSim &&
        (draftSubId < 0 || simInspection.availableSims.none { it.subscriptionId == draftSubId })

    Column(
        modifier = Modifier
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
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MatteSecondaryButton(
                        text = "BACK TO RULES",
                        onClick = onBack
                    )
                    MatteScreenHeader(
                        title = "PARENT ALERT",
                        versionName = versionName,
                        isDemoMode = isDemoMode,
                        onVersionTap = onVersionTap
                    )
                }
            }

            if (uiState.isSessionActive) {
                item(key = "session_locked_note") {
                    MatteStatusTag(
                        text = "FROZEN DURING FOCUS SESSION",
                        dotColor = LockInColors.Orange
                    )
                }
            }

            item(key = "contact_fields") {
                MatteCard {
                    Text(
                        text = "RECIPIENT DETAILS",
                        color = LockInColors.Ink,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = "Student name",
                        color = LockInColors.Muted,
                        style = MaterialTheme.typography.labelMedium
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    MatteTextField(
                        value = draftName,
                        onValueChange = {
                            if (!uiState.isSessionActive) {
                                draftName = it
                                validationMessage = null
                            }
                        },
                        placeholder = "Your name",
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Words
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = "Parent mobile number",
                        color = LockInColors.Muted,
                        style = MaterialTheme.typography.labelMedium
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    MatteTextField(
                        value = draftParentPhone,
                        onValueChange = {
                            if (!uiState.isSessionActive) {
                                draftParentPhone = it
                                validationMessage = null
                            }
                        },
                        placeholder = "+91 98765 43210",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (isDemoMode) {
                        Spacer(modifier = Modifier.height(14.dp))
                        MatteDivider()
                        Spacer(modifier = Modifier.height(12.dp))
                        MatteStatusTag(
                            text = "DEMO SMS RECIPIENT",
                            dotColor = LockInColors.Orange
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Demo test number (never parent number)",
                            color = LockInColors.Muted,
                            style = MaterialTheme.typography.labelMedium
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        MatteTextField(
                            value = draftDemoPhone,
                            onValueChange = {
                                if (!uiState.isSessionActive) {
                                    draftDemoPhone = it
                                    validationMessage = null
                                }
                            },
                            placeholder = "Separate test phone number",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (demoMatchesParent) {
                                "Demo number matches parent number. Demo mode will block sending to protect the parent number."
                            } else {
                                "In Demo mode, SMS triggers at 20s overtime and sends ONLY to this separate test number."
                            },
                            color = if (demoMatchesParent) LockInColors.Red else LockInColors.Muted,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            item(key = "message_preview") {
                MatteCard {
                    Text(
                        text = "EXACT SMS PREVIEWS (REQUIRES AGREEMENT)",
                        color = LockInColors.Ink,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "1. OVERTIME ALERT",
                        color = LockInColors.Muted,
                        style = MaterialTheme.typography.labelMedium
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .background(LockInColors.Matte)
                            .border(LockInDimens.HairlineBorder, LockInColors.Line, MaterialTheme.shapes.small)
                            .padding(12.dp)
                    ) {
                        Text(
                            text = OvertimeLogic.formatAlertMessage(draftName),
                            color = LockInColors.Ink,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Sends at most once in 24 hours if overtime reaches 10 minutes past today's limit while using a blocked app.",
                        color = LockInColors.Muted,
                        style = MaterialTheme.typography.bodySmall
                    )

                    Spacer(modifier = Modifier.height(12.dp))
                    MatteDivider()
                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = "2. PAUSE LIMIT ALERT (NORMAL MODE)",
                        color = LockInColors.Muted,
                        style = MaterialTheme.typography.labelMedium
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .background(LockInColors.Matte)
                            .border(LockInDimens.HairlineBorder, LockInColors.Line, MaterialTheme.shapes.small)
                            .padding(12.dp)
                    ) {
                        Text(
                            text = OvertimeLogic.formatPauseAlertMessage(
                                studentName = draftName,
                                pauseLimitMinutes = SystemDConfig.DEFAULT_PAUSE_LIMIT_MINUTES
                            ),
                            color = LockInColors.Ink,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "[N] matches your chosen 10, 15, or 20 minute Normal pause limit. Sends at most once in 24 hours (separate from overtime). Never sent for Emergency Exit.",
                        color = LockInColors.Muted,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            item(key = "sim_card") {
                MatteCard {
                    Text(
                        text = "SMS SIM",
                        color = LockInColors.Ink,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    if (simInspection.hasDefaultSmsSim) {
                        val defaultSim = simInspection.availableSims.firstOrNull { it.isDefaultSms }
                        Text(
                            text = defaultSim?.label ?: "Default SMS SIM is set on this phone.",
                            color = LockInColors.Muted,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    } else {
                        Text(
                            text = "No default SMS SIM is set. Choose a SIM below or open SIM settings.",
                            color = LockInColors.Muted,
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (simInspection.availableSims.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            simInspection.availableSims.forEach { sim ->
                                val selected = draftSubId == sim.subscriptionId
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = LockInDimens.MinTouchTarget)
                                        .clip(MaterialTheme.shapes.small)
                                        .background(if (selected) LockInColors.Matte else LockInColors.Card)
                                        .border(
                                            width = LockInDimens.HairlineBorder,
                                            color = if (selected) LockInColors.Orange else LockInColors.Line,
                                            shape = MaterialTheme.shapes.small
                                        )
                                        .clickable(enabled = !uiState.isSessionActive) {
                                            draftSubId = sim.subscriptionId
                                            validationMessage = null
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = sim.label,
                                        color = LockInColors.Ink,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Text(
                                        text = if (selected) "SELECTED" else "USE",
                                        color = if (selected) LockInColors.Ink else LockInColors.Muted,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    MatteSecondaryButton(
                        text = "OPEN SIM SETTINGS",
                        onClick = { PermissionChecker.openSimSettings(context) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            item(key = "enable_switch_and_status") {
                MatteCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = "ENABLE PARENT ALERTS",
                                color = LockInColors.Ink,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = if (draftEnabled) {
                                    "On · Agreed to send both alerts above (never for Emergency Exit)."
                                } else {
                                    "Off · Turn on to agree to send both alerts above (requests SMS permission when enabled)."
                                },
                                color = LockInColors.Muted,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        MatteSwitch(
                            checked = draftEnabled,
                            enabled = !uiState.isSessionActive,
                            onCheckedChange = { wantOn ->
                                if (!wantOn) {
                                    draftEnabled = false
                                    validationMessage = null
                                } else {
                                    val permNow = PermissionChecker.hasSendSmsPermission(context)
                                    hasSmsPermission = permNow
                                    if (!permNow) {
                                        smsPermissionLauncher.launch(Manifest.permission.SEND_SMS)
                                    } else {
                                        draftEnabled = true
                                        validationMessage = null
                                    }
                                }
                            }
                        )
                    }

                    if (permissionDeniedNote && !hasSmsPermission) {
                        Spacer(modifier = Modifier.height(10.dp))
                        MatteSecondaryButton(
                            text = "GRANT SMS IN APP SETTINGS",
                            onClick = { PermissionChecker.openAppDetailsSettings(context) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (!validationMessage.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = validationMessage!!,
                            color = LockInColors.Red,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    MatteDivider()
                    Spacer(modifier = Modifier.height(12.dp))

                    SmsDeliveryStatusRow(
                        title = if (isDemoMode) "DEMO OVERTIME SMS STATUS" else "OVERTIME SMS STATUS",
                        status = uiState.lastSmsStatus,
                        detail = uiState.lastSmsStatusDetail,
                        epochMs = uiState.lastSmsStatusEpochMs
                    )

                    Spacer(modifier = Modifier.height(12.dp))
                    MatteDivider()
                    Spacer(modifier = Modifier.height(12.dp))

                    SmsDeliveryStatusRow(
                        title = if (isDemoMode) "DEMO PAUSE SMS STATUS" else "PAUSE SMS STATUS",
                        status = uiState.pauseSmsStatus,
                        detail = uiState.pauseSmsStatusDetail,
                        epochMs = uiState.pauseSmsStatusEpochMs
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(LockInColors.Card)
                .padding(horizontal = LockInDimens.ScreenPadding, vertical = 12.dp)
        ) {
            MattePrimaryButton(
                text = "SAVE",
                enabled = !uiState.isSessionActive,
                onClick = {
                    val permNow = PermissionChecker.hasSendSmsPermission(context)
                    hasSmsPermission = permNow
                    if (draftEnabled) {
                        if (!permNow) {
                            validationMessage = "Grant SMS permission before turning Parent alerts ON."
                            return@MattePrimaryButton
                        }
                        if (!isDemoMode && draftParentPhone.trim().isEmpty()) {
                            validationMessage = "Enter a parent phone number before turning alerts ON."
                            return@MattePrimaryButton
                        }
                        if (isDemoMode) {
                            if (draftDemoPhone.trim().isEmpty()) {
                                validationMessage = "Enter a separate Demo test number before turning Demo alerts ON."
                                return@MattePrimaryButton
                            }
                            if (demoMatchesParent) {
                                validationMessage = "Demo test number cannot be the same as the parent number."
                                return@MattePrimaryButton
                            }
                        }
                        if (needsSimSelection) {
                            validationMessage = "Set a default SMS SIM in Settings or choose a SIM above first."
                            return@MattePrimaryButton
                        }
                    }
                    onSaveParentAlertSettings(
                        draftName,
                        draftParentPhone,
                        draftDemoPhone,
                        draftEnabled,
                        draftSubId
                    )
                    onBack()
                }
            )
        }
    }
}

private fun formatStatusTime(epochMs: Long): String {
    if (epochMs <= 0L) return "just now"
    return runCatching {
        DateFormat.format("MMM d, HH:mm", Date(epochMs)).toString()
    }.getOrDefault("confirmed")
}

@Composable
private fun SmsDeliveryStatusRow(
    title: String,
    status: String,
    detail: String,
    epochMs: Long
) {
    Text(
        text = title,
        color = LockInColors.Ink,
        style = MaterialTheme.typography.labelMedium
    )
    Spacer(modifier = Modifier.height(6.dp))
    val (dotColor, statusText, textColor) = when (status) {
        OvertimeLogic.SMS_STATUS_SENT -> {
            val timeStr = formatStatusTime(epochMs)
            Triple(LockInColors.Green, "SMS sent ($timeStr)", LockInColors.Ink)
        }

        OvertimeLogic.SMS_STATUS_SENDING -> {
            Triple(LockInColors.Orange, "Sending SMS — waiting for carrier confirmation...", LockInColors.Ink)
        }

        OvertimeLogic.SMS_STATUS_FAILED -> {
            val reason = detail.ifBlank { "Carrier delivery failed" }
            Triple(LockInColors.Red, "SMS not sent: $reason", LockInColors.Red)
        }

        else -> Triple(LockInColors.Line, "No SMS sent yet.", LockInColors.Muted)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        MatteStatusTag(
            text = when (status) {
                OvertimeLogic.SMS_STATUS_SENT -> "SENT"
                OvertimeLogic.SMS_STATUS_SENDING -> "SENDING"
                OvertimeLogic.SMS_STATUS_FAILED -> "FAILED"
                else -> "IDLE"
            },
            dotColor = dotColor,
            textColor = textColor,
            borderColor = if (status == OvertimeLogic.SMS_STATUS_FAILED) {
                LockInColors.Red
            } else {
                LockInColors.Line
            }
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = statusText,
            color = textColor,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f)
        )
    }
}
