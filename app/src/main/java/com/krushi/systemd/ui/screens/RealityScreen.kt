package com.krushi.systemd.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.krushi.systemd.reality.WakingYearsMath
import com.krushi.systemd.ui.components.EightSegmentBar
import com.krushi.systemd.ui.components.MatteCard
import com.krushi.systemd.ui.components.MatteDivider
import com.krushi.systemd.ui.components.MattePrimaryButton
import com.krushi.systemd.ui.components.MatteScreenHeader
import com.krushi.systemd.ui.components.MatteSecondaryButton
import com.krushi.systemd.ui.components.MatteStatusTag
import com.krushi.systemd.ui.state.RealityUiState
import com.krushi.systemd.ui.theme.LockInColors
import com.krushi.systemd.ui.theme.LockInDimens

@Composable
fun RealityScreen(
    uiState: RealityUiState,
    versionName: String,
    isDemoMode: Boolean,
    onVersionTap: () -> Unit,
    onOpenPermissions: () -> Unit,
    onExportPng: () -> Unit,
    onExportPdf: () -> Unit,
    onClearExportMessage: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showReportDialog by rememberSaveable { mutableStateOf(false) }
    val report = uiState.report

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(LockInColors.Matte),
        contentPadding = PaddingValues(horizontal = LockInDimens.ScreenPadding, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(LockInDimens.SectionGap)
    ) {
        item(key = "header") {
            MatteScreenHeader(
                title = HomeTab.REALITY.screenHeading,
                versionName = versionName,
                isDemoMode = isDemoMode,
                onVersionTap = onVersionTap
            )
        }

        if (!uiState.hasUsagePermission) {
            item(key = "usage_missing") {
                MatteCard(borderColor = LockInColors.Red) {
                    MatteStatusTag(
                        text = "USAGE ACCESS NEEDED",
                        dotColor = LockInColors.Red
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Grant Usage Access so LockIn can read your trailing 7-day blocked-app usage.",
                        color = LockInColors.Muted,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    MatteSecondaryButton(
                        text = "OPEN SETUP CHECKLIST",
                        onClick = onOpenPermissions,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        item(key = "waking_years_hero") {
            MatteCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "WAKING YEARS · DAILY BASIS",
                        color = LockInColors.Muted,
                        style = MaterialTheme.typography.labelSmall
                    )
                    MatteStatusTag(
                        text = "${report.wakingSharePercent}% WAKING LIFE",
                        dotColor = LockInColors.Orange
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = WakingYearsMath.formatWakingYearsNumber(report.wakingYears),
                        color = LockInColors.Ink,
                        style = MaterialTheme.typography.displayLarge
                    )
                    Text(
                        text = " YRS",
                        color = LockInColors.Muted,
                        style = MaterialTheme.typography.headlineLarge,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = report.basisLine,
                    color = LockInColors.Ink,
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Window: ${report.dateRangeLabel}",
                    color = LockInColors.Muted,
                    style = MaterialTheme.typography.bodySmall
                )
                if (!report.hasFullSevenDays) {
                    Spacer(modifier = Modifier.height(6.dp))
                    val daysWord = if (report.daysBasedOn == 1) "1 day" else "${report.daysBasedOn} days"
                    Text(
                        text = if (report.daysBasedOn == 0) {
                            "Based on 0 days of usage data yet (under 7 days)."
                        } else {
                            "Based on $daysWord of usage data (under 7 days)."
                        },
                        color = LockInColors.Muted,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        item(key = "app_bars") {
            MatteCard {
                Text(
                    text = "BLOCKED APPS · DAILY AVERAGE",
                    color = LockInColors.Ink,
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Daily average per app over ${report.daysBasedOn.coerceAtLeast(1)} day(s)",
                    color = LockInColors.Muted,
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(modifier = Modifier.height(12.dp))

                if (report.appBars.isEmpty()) {
                    Text(
                        text = "No usage recorded on currently blocked apps in this window.",
                        color = LockInColors.Muted,
                        style = MaterialTheme.typography.bodySmall
                    )
                } else {
                    val totalAvgMs = report.dailyAverageBlockedMs.coerceAtLeast(1L)
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        report.appBars.take(12).forEach { app ->
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = app.label,
                                        color = LockInColors.Ink,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f).padding(end = 10.dp)
                                    )
                                    Text(
                                        text = "${WakingYearsMath.formatHoursMinutes(app.dailyAverageMs)} / day",
                                        color = LockInColors.Ink,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                                EightSegmentBar(
                                    elapsed = app.dailyAverageMs,
                                    total = totalAvgMs,
                                    height = 18.dp,
                                    emptyColor = LockInColors.MorningSlotEmpty,
                                    borderColor = LockInColors.Line
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "weekly_summary") {
            MatteCard {
                Text(
                    text = "THIS WEEK SUMMARY · WEEKLY",
                    color = LockInColors.Ink,
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(modifier = Modifier.height(10.dp))
                WeeklyStatRow(
                    label = "Focus time this week (Weekly)",
                    value = "${WakingYearsMath.formatHoursMinutes(report.focusTimeThisWeekMs)} (${report.completedSessionsThisWeek} completed)"
                )
                MatteDivider(modifier = Modifier.padding(vertical = 8.dp))
                val tasksValue = if (report.tasksTotalThisWeek > 0) {
                    "${report.tasksDoneThisWeek} / ${report.tasksTotalThisWeek}"
                } else {
                    "${report.tasksDoneThisWeek}"
                }
                WeeklyStatRow(
                    label = "Tasks done (Weekly)",
                    value = tasksValue
                )
                MatteDivider(modifier = Modifier.padding(vertical = 8.dp))
                WeeklyStatRow(
                    label = "Proofs accepted (Weekly)",
                    value = "${report.proofsAcceptedThisWeek}"
                )
                MatteDivider(modifier = Modifier.padding(vertical = 8.dp))
                WeeklyStatRow(
                    label = "Parent alerts sent (Weekly)",
                    value = "${report.parentAlertsSentThisWeek}"
                )
            }
        }

        item(key = "export_report") {
            MattePrimaryButton(
                text = "EXPORT REPORT",
                onClick = {
                    onClearExportMessage()
                    showReportDialog = true
                }
            )
        }
    }

    if (showReportDialog) {
        TimeReportDialog(
            uiState = uiState,
            onExportPng = onExportPng,
            onExportPdf = onExportPdf,
            onDismiss = { showReportDialog = false }
        )
    }
}

@Composable
private fun WeeklyStatRow(
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = LockInColors.Muted,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        )
        Text(
            text = value,
            color = LockInColors.Ink,
            style = MaterialTheme.typography.labelMedium
        )
    }
}
