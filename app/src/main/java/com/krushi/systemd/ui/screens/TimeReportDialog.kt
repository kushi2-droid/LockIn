package com.krushi.systemd.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.krushi.systemd.reality.WakingYearsMath
import com.krushi.systemd.ui.components.MatteDivider
import com.krushi.systemd.ui.components.MattePrimaryButton
import com.krushi.systemd.ui.components.MatteSecondaryButton
import com.krushi.systemd.ui.state.RealityUiState
import com.krushi.systemd.ui.theme.LockInColors
import com.krushi.systemd.ui.theme.LockInDimens

@Composable
fun TimeReportDialog(
    uiState: RealityUiState,
    onExportPng: () -> Unit,
    onExportPdf: () -> Unit,
    onDismiss: () -> Unit
) {
    val report = uiState.report
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = LockInColors.Card,
        titleContentColor = LockInColors.Ink,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "LOCKIN REPORT",
                    style = MaterialTheme.typography.headlineLarge,
                    color = LockInColors.Ink
                )
                Text(
                    text = "${report.dateRangeLabel} · ${report.daysBasedOn}/7 days",
                    style = MaterialTheme.typography.bodySmall,
                    color = LockInColors.Muted
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .background(LockInColors.Matte)
                        .border(LockInDimens.HairlineBorder, LockInColors.Line, MaterialTheme.shapes.small)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "WAKING YEARS · DAILY BASIS",
                        color = LockInColors.Muted,
                        style = MaterialTheme.typography.labelSmall
                    )
                    Text(
                        text = "${WakingYearsMath.formatWakingYearsNumber(report.wakingYears)} years (${report.wakingSharePercent}% of waking life)",
                        color = LockInColors.Ink,
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = report.basisLine,
                        color = LockInColors.Muted,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                MatteDivider()

                Text(
                    text = "DAILY AVERAGE PER APP · DAILY",
                    color = LockInColors.Muted,
                    style = MaterialTheme.typography.labelSmall
                )
                if (report.appBars.isEmpty()) {
                    Text(
                        text = "No blocked app usage recorded in this window.",
                        color = LockInColors.Muted,
                        style = MaterialTheme.typography.bodySmall
                    )
                } else {
                    report.appBars.take(8).forEach { app ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = app.label,
                                color = LockInColors.Ink,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "${WakingYearsMath.formatHoursMinutes(app.dailyAverageMs)} / day",
                                color = LockInColors.Ink,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }

                MatteDivider()

                Text(
                    text = "WEEKLY SUMMARY · WEEKLY",
                    color = LockInColors.Muted,
                    style = MaterialTheme.typography.labelSmall
                )
                ReportMetricLine(
                    label = "Focus time this week (Weekly)",
                    value = "${WakingYearsMath.formatHoursMinutes(report.focusTimeThisWeekMs)} (${report.completedSessionsThisWeek} done)"
                )
                val tasksValue = if (report.tasksTotalThisWeek > 0) {
                    "${report.tasksDoneThisWeek} / ${report.tasksTotalThisWeek}"
                } else {
                    "${report.tasksDoneThisWeek}"
                }
                ReportMetricLine(
                    label = "Tasks done (Weekly)",
                    value = tasksValue
                )
                ReportMetricLine(
                    label = "Proofs accepted (Weekly)",
                    value = "${report.proofsAcceptedThisWeek}"
                )
                ReportMetricLine(
                    label = "Parent alerts sent (Weekly)",
                    value = "${report.parentAlertsSentThisWeek}"
                )

                if (!uiState.exportMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = uiState.exportMessage,
                        color = if (uiState.exportIsError) LockInColors.Red else LockInColors.Green,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))
                MattePrimaryButton(
                    text = if (uiState.isExporting) "SAVING..." else "SAVE PNG",
                    enabled = !uiState.isExporting,
                    onClick = onExportPng
                )
                MattePrimaryButton(
                    text = if (uiState.isExporting) "SAVING..." else "SAVE PDF",
                    enabled = !uiState.isExporting,
                    containerColor = LockInColors.Charcoal,
                    contentColor = LockInColors.Card,
                    onClick = onExportPdf
                )
            }
        },
        confirmButton = {
            MatteSecondaryButton(
                text = "CLOSE",
                onClick = onDismiss
            )
        }
    )
}

@Composable
private fun ReportMetricLine(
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
            color = LockInColors.Ink,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            color = LockInColors.Ink,
            style = MaterialTheme.typography.labelMedium
        )
    }
}
