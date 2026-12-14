package com.krushi.systemd.ui.state

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.krushi.systemd.apps.InstalledAppInfo
import com.krushi.systemd.apps.InstalledAppsProvider
import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.data.local.entity.AppRuleEntity
import com.krushi.systemd.data.local.entity.AppSettingsEntity
import com.krushi.systemd.data.model.RuleEngine
import com.krushi.systemd.data.repository.LockInRepository
import com.krushi.systemd.data.repository.WeeklyStatsSummary
import com.krushi.systemd.reality.BlockedAppUsageReader
import com.krushi.systemd.reality.RealityReportData
import com.krushi.systemd.reality.TimeReportExporter
import com.krushi.systemd.reality.WakingYearsMath
import com.krushi.systemd.reality.WindowUsageSnapshot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

data class RealityUiState(
    val isLoading: Boolean = true,
    val hasUsagePermission: Boolean = true,
    val report: RealityReportData = WakingYearsMath.buildReport(
        endDate = LocalDate.now(),
        blockedAppLabels = emptyMap(),
        blockedBuckets = emptyList(),
        earliestObservedDayInWindow = null,
        focusTimeThisWeekMs = 0L,
        completedSessionsThisWeek = 0,
        tasksDoneThisWeek = 0,
        proofsAcceptedThisWeek = 0,
        parentAlertsSentThisWeek = 0
    ),
    val isExporting: Boolean = false,
    val exportMessage: String? = null,
    val exportIsError: Boolean = false
)

private data class ExportUiStatus(
    val isExporting: Boolean = false,
    val message: String? = null,
    val isError: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class RealityViewModel(
    private val appContext: Application,
    private val repository: LockInRepository,
    private val appsProvider: InstalledAppsProvider
) : ViewModel() {

    private val usageReader = BlockedAppUsageReader(appContext)
    private val todayDateFlow = MutableStateFlow(LocalDate.now())
    private val refreshTickFlow = MutableStateFlow(0)
    private val installedAppsFlow = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    private val exportStatusFlow = MutableStateFlow(ExportUiStatus())

    init {
        refresh()
    }

    private val blockedLabelsFlow = combine(
        installedAppsFlow,
        repository.observeSettings(),
        repository.observeAllRules()
    ) { installed, settings, rulesByPkg ->
        buildBlockedLabelMap(installed, settings, rulesByPkg)
    }

    private val usageWindowFlow = combine(
        todayDateFlow,
        blockedLabelsFlow,
        refreshTickFlow
    ) { todayDate, blockedLabels, _ ->
        todayDate to blockedLabels
    }.mapLatest { (todayDate, blockedLabels) ->
        val snapshot = usageReader.readTrailingWindowUsage(
            endDate = todayDate,
            blockedPackages = blockedLabels.keys
        )
        Triple(todayDate, blockedLabels, snapshot)
    }

    private val weeklySummaryFlow = todayDateFlow.flatMapLatest { todayDate ->
        val zoneId = ZoneId.systemDefault()
        val startDate = todayDate.minusDays((SystemDConfig.WAKING_YEARS_WINDOW_DAYS - 1).toLong())
        val startEpochMs = startDate.atStartOfDay(zoneId).toInstant().toEpochMilli()
        repository.observeWeeklyStatsSummary(
            startDate = startDate.toString(),
            startEpochMs = startEpochMs
        )
    }

    val uiState: StateFlow<RealityUiState> = combine(
        usageWindowFlow,
        weeklySummaryFlow,
        exportStatusFlow
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val windowTriple = values[0] as Triple<LocalDate, Map<String, String>, WindowUsageSnapshot>
        val weekly = values[1] as WeeklyStatsSummary
        val exportStatus = values[2] as ExportUiStatus

        val (endDate, blockedLabels, usageSnapshot) = windowTriple
        val report = WakingYearsMath.buildReport(
            endDate = endDate,
            blockedAppLabels = blockedLabels,
            blockedBuckets = usageSnapshot.blockedBuckets,
            earliestObservedDayInWindow = usageSnapshot.earliestObservedDayInWindow,
            focusTimeThisWeekMs = weekly.focusTimeMs,
            completedSessionsThisWeek = weekly.completedSessions,
            tasksDoneThisWeek = weekly.tasksDone,
            tasksTotalThisWeek = weekly.tasksTotal,
            proofsAcceptedThisWeek = weekly.proofsAccepted,
            parentAlertsSentThisWeek = weekly.parentAlertsSent
        )

        RealityUiState(
            isLoading = false,
            hasUsagePermission = usageSnapshot.hasUsagePermission,
            report = report,
            isExporting = exportStatus.isExporting,
            exportMessage = exportStatus.message,
            exportIsError = exportStatus.isError
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = RealityUiState()
    )

    fun refresh() {
        val nowDate = LocalDate.now()
        if (todayDateFlow.value != nowDate) {
            todayDateFlow.value = nowDate
        }
        viewModelScope.launch {
            installedAppsFlow.value = appsProvider.loadLaunchableApps()
            refreshTickFlow.value += 1
        }
    }

    fun exportPng() {
        val report = uiState.value.report
        if (exportStatusFlow.value.isExporting) return
        viewModelScope.launch {
            exportStatusFlow.value = ExportUiStatus(isExporting = true)
            val result = TimeReportExporter.exportPng(appContext, report)
            exportStatusFlow.value = result.fold(
                onSuccess = { exported ->
                    ExportUiStatus(
                        isExporting = false,
                        message = "Saved PNG to ${exported.folderPath}/${exported.displayName}",
                        isError = false
                    )
                },
                onFailure = { err ->
                    ExportUiStatus(
                        isExporting = false,
                        message = "Could not save PNG: ${err.message ?: "Export error"}",
                        isError = true
                    )
                }
            )
        }
    }

    fun exportPdf() {
        val report = uiState.value.report
        if (exportStatusFlow.value.isExporting) return
        viewModelScope.launch {
            exportStatusFlow.value = ExportUiStatus(isExporting = true)
            val result = TimeReportExporter.exportPdf(appContext, report)
            exportStatusFlow.value = result.fold(
                onSuccess = { exported ->
                    ExportUiStatus(
                        isExporting = false,
                        message = "Saved PDF to ${exported.folderPath}/${exported.displayName}",
                        isError = false
                    )
                },
                onFailure = { err ->
                    ExportUiStatus(
                        isExporting = false,
                        message = "Could not save PDF: ${err.message ?: "Export error"}",
                        isError = true
                    )
                }
            )
        }
    }

    fun clearExportMessage() {
        if (exportStatusFlow.value.message != null) {
            exportStatusFlow.value = exportStatusFlow.value.copy(message = null, isError = false)
        }
    }

    private fun buildBlockedLabelMap(
        installed: List<InstalledAppInfo>,
        settings: AppSettingsEntity,
        rulesByPkg: Map<String, AppRuleEntity>
    ): Map<String, String> {
        val alwaysAllowed = installed
            .asSequence()
            .filter { it.isAlwaysAllowed }
            .map { it.packageName }
            .toSet()

        val result = LinkedHashMap<String, String>()
        for (app in installed) {
            val blocked = RuleEngine.isAppBlocked(
                packageName = app.packageName,
                mode = settings.ruleMode,
                rule = rulesByPkg[app.packageName],
                alwaysAllowedPackages = alwaysAllowed,
                hasLauncherIcon = true
            )
            if (blocked) {
                result[app.packageName] = app.label
            }
        }
        return result
    }

    class Factory(
        private val appContext: Application,
        private val repository: LockInRepository,
        private val appsProvider: InstalledAppsProvider
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            RealityViewModel(appContext, repository, appsProvider) as T
    }
}
