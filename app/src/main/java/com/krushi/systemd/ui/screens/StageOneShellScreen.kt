package com.krushi.systemd.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.permissions.PermissionChecklistState
import com.krushi.systemd.ui.components.EightSegmentBar
import com.krushi.systemd.ui.components.OneBitCard
import com.krushi.systemd.ui.components.OneBitSecondaryButton
import com.krushi.systemd.ui.components.OneBitSwitch
import com.krushi.systemd.ui.theme.SystemDColors
import com.krushi.systemd.ui.theme.SystemDDimens

enum class StageOneTab(val label: String) {
    FOCUS("FOCUS"),
    TASKS("TASKS"),
    REALITY("REALITY"),
    RULES("RULES")
}

@Composable
fun StageOneShellScreen(
    permissionState: PermissionChecklistState,
    onOpenPermissions: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by rememberSaveable { mutableStateOf(StageOneTab.FOCUS) }
    var previewToggle by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(SystemDColors.BgOled)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(SystemDDimens.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!permissionState.allRecommendedGranted) {
                OneBitCard(
                    borderColor = if (permissionState.canContinue) {
                        SystemDColors.SubtleGrey
                    } else {
                        SystemDColors.HazardRed
                    }
                ) {
                    Text(
                        text = if (permissionState.canContinue) {
                            "OPTIONAL PERMISSIONS SKIPPED (${permissionState.optionalGrantedCount}/${PermissionChecklistState.OPTIONAL_TOTAL})"
                        } else {
                            "REQUIRED PERMISSIONS MISSING"
                        },
                        color = if (permissionState.canContinue) {
                            SystemDColors.InkWhite
                        } else {
                            SystemDColors.HazardRed
                        },
                        style = MaterialTheme.typography.labelLarge
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (permissionState.canContinue) {
                            "Notifications or battery exemption can be enabled later from the permission checklist."
                        } else {
                            "Usage Access or Display Over Other Apps was turned off. Re-grant both before locking apps."
                        },
                        color = SystemDColors.MutedGrey,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OneBitSecondaryButton(
                        text = "OPEN PERMISSION CHECKLIST",
                        onClick = onOpenPermissions,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            when (selectedTab) {
                StageOneTab.FOCUS -> {
                    OneBitCard {
                        Text(
                            text = "STAGE 1 // FOCUS SHELL",
                            color = SystemDColors.InkWhite,
                            style = MaterialTheme.typography.titleLarge
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "25:00",
                            color = SystemDColors.InkWhite,
                            style = MaterialTheme.typography.displayLarge
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        // Reference check from design.md: 09:30 left of 25:00 -> 5 of 8 filled
                        EightSegmentBar(
                            elapsed = 15 * 60L + 30L,
                            total = SystemDConfig.MIN_SESSION_MINUTES * 60L
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Theme preview: 8-segment meter & 1-bit pixel typography ready. Focus timer service will be built in Stage 3.",
                            color = SystemDColors.MutedGrey,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                StageOneTab.TASKS -> {
                    OneBitCard {
                        Text(
                            text = "STAGE 1 // TASKS & PROOF",
                            color = SystemDColors.InkWhite,
                            style = MaterialTheme.typography.titleLarge
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Today's quest log and Room storage will be built in Stage 2; proof checks in Stage 6.",
                            color = SystemDColors.MutedGrey,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }

                StageOneTab.REALITY -> {
                    OneBitCard {
                        Text(
                            text = "STAGE 1 // REALITY REPORT",
                            color = SystemDColors.InkWhite,
                            style = MaterialTheme.typography.titleLarge
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Waking-years projection and PNG/PDF report export will be built in Stage 7.",
                            color = SystemDColors.MutedGrey,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }

                StageOneTab.RULES -> {
                    OneBitCard {
                        Text(
                            text = "STAGE 1 // RULES & SETUP",
                            color = SystemDColors.InkWhite,
                            style = MaterialTheme.typography.titleLarge
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Blacklist/whitelist switches and daily limit rules will be built in Stages 2 and 4; parent SMS alerts in Stage 5.",
                            color = SystemDColors.MutedGrey,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "1-BIT SWITCH PREVIEW",
                                color = SystemDColors.InkWhite,
                                style = MaterialTheme.typography.labelLarge
                            )
                            OneBitSwitch(
                                checked = previewToggle,
                                onCheckedChange = { previewToggle = it }
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        OneBitSecondaryButton(
                            text = "PERMISSIONS (${permissionState.requiredGrantedCount + permissionState.optionalGrantedCount}/4)",
                            onClick = onOpenPermissions,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        // Bottom 1-bit tab bar (>= 48dp touch height)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .border(SystemDDimens.BorderWidth, SystemDColors.InkWhite, RectangleShape)
                .background(SystemDColors.BgOled)
        ) {
            StageOneTab.entries.forEach { tab ->
                val selected = tab == selectedTab
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = SystemDDimens.MinTouchTarget)
                        .background(if (selected) SystemDColors.AcidLime else SystemDColors.BgOled)
                        .clickable { selectedTab = tab }
                        .padding(vertical = 12.dp, horizontal = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = tab.label,
                        color = if (selected) SystemDColors.BgOled else SystemDColors.InkWhite,
                        style = MaterialTheme.typography.labelMedium,
                        textAlign = TextAlign.Center,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
