package com.krushi.systemd.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.permissions.PermissionChecklistState
import com.krushi.systemd.ui.components.EightSegmentBar
import com.krushi.systemd.ui.components.MatteCard
import com.krushi.systemd.ui.components.MatteDivider
import com.krushi.systemd.ui.components.MatteScreenHeader
import com.krushi.systemd.ui.components.MatteSecondaryButton
import com.krushi.systemd.ui.components.MatteStatusTag
import com.krushi.systemd.ui.components.MatteSwitch
import com.krushi.systemd.ui.theme.LockInColors
import com.krushi.systemd.ui.theme.LockInDimens

enum class StageOneTab(
    val tabLabel: String,
    val screenHeading: String
) {
    FOCUS("FOCUS", "01 / FOCUS"),
    TASKS("TASKS", "02 / TASKS & PROOF"),
    REALITY("REALITY", "03 / REALITY"),
    RULES("RULES", "04 / RULES")
}

@Composable
fun StageOneShellScreen(
    permissionState: PermissionChecklistState,
    versionName: String,
    isDemoMode: Boolean,
    onVersionTap: () -> Unit,
    onOpenPermissions: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by rememberSaveable { mutableStateOf(StageOneTab.FOCUS) }
    var previewToggle by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(LockInColors.Matte)
            .statusBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = LockInDimens.ScreenPadding, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(LockInDimens.SectionGap)
        ) {
            MatteScreenHeader(
                title = selectedTab.screenHeading,
                versionName = versionName,
                isDemoMode = isDemoMode,
                onVersionTap = onVersionTap
            )

            if (!permissionState.allRecommendedGranted) {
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
                        text = if (permissionState.canContinue) {
                            "Notifications or battery exemption can be enabled later in Setup."
                        } else {
                            "Usage Access or Display Over Other Apps was turned off. Re-grant both before locking apps."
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

            when (selectedTab) {
                StageOneTab.FOCUS -> {
                    MatteCard {
                        Text(
                            text = "MIN / SEC",
                            color = LockInColors.Muted,
                            style = MaterialTheme.typography.labelSmall
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "09:30",
                            color = LockInColors.Ink,
                            style = MaterialTheme.typography.displayLarge
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        // Reference check from design.md: 09:30 left of 25:00 -> 5 of 8 filled
                        EightSegmentBar(
                            elapsed = 15 * 60L + 30L,
                            total = SystemDConfig.MIN_SESSION_MINUTES * 60L
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        MatteStatusTag(
                            text = "STAGE 1 THEME READY",
                            dotColor = LockInColors.Green
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Matte Hardware palette, JetBrains Mono tabular timer, and 8-segment meter are active. Focus timer service and session setup come in Stage 3.",
                            color = LockInColors.Muted,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                StageOneTab.TASKS -> {
                    MatteCard {
                        Text(
                            text = "TODAY & SESSION TASKS",
                            color = LockInColors.Ink,
                            style = MaterialTheme.typography.titleLarge
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Today's to-do list and Room storage will be built in Stage 2; proof upload checks in Stage 6.",
                            color = LockInColors.Muted,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }

                StageOneTab.REALITY -> {
                    MatteCard {
                        Text(
                            text = "WAKING YEARS & REPORT",
                            color = LockInColors.Ink,
                            style = MaterialTheme.typography.titleLarge
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Waking-years projection, daily averages, and PNG/PDF report export will be built in Stage 7.",
                            color = LockInColors.Muted,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }

                StageOneTab.RULES -> {
                    MatteCard {
                        Text(
                            text = "APP RULES & LIMITS",
                            color = LockInColors.Ink,
                            style = MaterialTheme.typography.titleLarge
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Blacklist/whitelist switches and daily limits will be built in Stages 2 and 4; parent SMS alerts in Stage 5.",
                            color = LockInColors.Muted,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        MatteDivider()
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "HARDWARE SWITCH PREVIEW",
                                color = LockInColors.Ink,
                                style = MaterialTheme.typography.labelMedium
                            )
                            MatteSwitch(
                                checked = previewToggle,
                                onCheckedChange = { previewToggle = it }
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        MatteSecondaryButton(
                            text = "PERMISSIONS (${permissionState.requiredGrantedCount + permissionState.optionalGrantedCount}/4)",
                            onClick = onOpenPermissions,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        // Bottom 4-tab bar (>= 48dp touch target)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(LockInColors.Card)
                .navigationBarsPadding()
        ) {
            MatteDivider()
            Row(modifier = Modifier.fillMaxWidth()) {
                StageOneTab.entries.forEach { tab ->
                    val selected = tab == selectedTab
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = LockInDimens.MinTouchTarget)
                            .clickable { selectedTab = tab },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .background(if (selected) LockInColors.Orange else LockInColors.Card)
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = LockInDimens.MinTouchTarget)
                                .padding(horizontal = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = tab.tabLabel,
                                color = if (selected) LockInColors.Ink else LockInColors.Muted,
                                style = MaterialTheme.typography.labelSmall,
                                textAlign = TextAlign.Center,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}
