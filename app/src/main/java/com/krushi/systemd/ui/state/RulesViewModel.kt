package com.krushi.systemd.ui.state

import android.app.Application
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.krushi.systemd.apps.InstalledAppInfo
import com.krushi.systemd.apps.InstalledAppsProvider
import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.data.local.entity.DailyUsageEntity
import com.krushi.systemd.data.model.DailyLimitLogic
import com.krushi.systemd.data.model.OvertimeLogic
import com.krushi.systemd.data.model.RuleEngine
import com.krushi.systemd.data.model.RuleMode
import com.krushi.systemd.data.model.RuleUpdateOutcome
import com.krushi.systemd.data.repository.LockInRepository
import com.krushi.systemd.logging.DebugMonitorLogger
import com.krushi.systemd.logging.DebugTestLogSummary
import com.krushi.systemd.service.FocusTimerCoordinator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AppRuleRowUi(
    val packageName: String,
    val label: String,
    val icon: androidx.compose.ui.graphics.ImageBitmap?,
    val isAlwaysAllowed: Boolean,
    val isBlocked: Boolean,
    val pendingTomorrowLabel: String? = null
)

data class RulesUiState(
    val isLoadingApps: Boolean = true,
    val ruleMode: RuleMode = RuleMode.BLACKLIST,
    val dailyLimitMinutes: Int = 0,
    val usedBlockedMs: Long = 0L,
    val effectiveLimitMs: Long = 0L,
    val isDailyLimitExhausted: Boolean = false,
    val unlockedAnywayToday: Boolean = false,
    val overtimeMs: Long = 0L,
    val pendingRuleModeTomorrow: RuleMode? = null,
    val pendingDailyLimitTomorrow: Int? = null,
    val deferralBanner: String? = null,
    val isSessionActive: Boolean = false,
    val searchQuery: String = "",
    val apps: List<AppRuleRowUi> = emptyList(),
    val totalInstalledCount: Int = 0,
    val blockedCount: Int = 0,
    val parentStudentName: String = "",
    val parentPhone: String = "",
    val demoPhone: String = "",
    val parentAlertsEnabled: Boolean = false,
    val parentSmsSubscriptionId: Int = -1,
    val lastSmsStatus: String = "",
    val lastSmsStatusDetail: String = "",
    val lastSmsStatusEpochMs: Long = 0L,
    val pauseSmsStatus: String = "",
    val pauseSmsStatusDetail: String = "",
    val pauseSmsStatusEpochMs: Long = 0L,
    val debugLogSummary: DebugTestLogSummary = DebugTestLogSummary()
)

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class RulesViewModel(
    private val appContext: Application,
    private val repository: LockInRepository,
    private val appsProvider: InstalledAppsProvider
) : ViewModel() {

    private val installedAppsFlow = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    private val isLoadingAppsFlow = MutableStateFlow(true)
    private val searchQueryFlow = MutableStateFlow("")
    private val todayDateFlow = MutableStateFlow(repository.todayDate())
    private val deferralNoticeFlow = MutableStateFlow<String?>(null)

    private val todayUsageFlow = todayDateFlow.flatMapLatest { date ->
        repository.observeDailyUsage(date)
    }

    init {
        refreshInstalledApps()
    }

    val uiState: StateFlow<RulesUiState> = combine(
        installedAppsFlow,
        isLoadingAppsFlow,
        searchQueryFlow,
        repository.observeSettings(),
        repository.observeAllRules(),
        repository.observeTimerState(),
        todayUsageFlow,
        deferralNoticeFlow,
        DebugMonitorLogger.summary
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val installed = values[0] as List<InstalledAppInfo>
        val isLoading = values[1] as Boolean
        val query = values[2] as String
        val settings = values[3] as com.krushi.systemd.data.local.entity.AppSettingsEntity
        @Suppress("UNCHECKED_CAST")
        val rulesByPkg = values[4] as Map<String, com.krushi.systemd.data.local.entity.AppRuleEntity>
        val timerState = values[5] as com.krushi.systemd.data.local.entity.TimerStateEntity
        val todayUsage = values[6] as DailyUsageEntity
        val notice = values[7] as String?
        val logSummary = values[8] as DebugTestLogSummary

        val alwaysAllowedSet = installed
            .asSequence()
            .filter { it.isAlwaysAllowed }
            .map { it.packageName }
            .toSet()

        val allRows = installed.map { app ->
            val rule = rulesByPkg[app.packageName]
            val blocked = RuleEngine.isAppBlocked(
                packageName = app.packageName,
                mode = settings.ruleMode,
                rule = rule,
                alwaysAllowedPackages = alwaysAllowedSet,
                hasLauncherIcon = true
            )
            val pendingMode = settings.pendingRuleModeOrNull() ?: settings.ruleMode
            val hasPending = settings.deferredRuleEffectiveDate != null &&
                (rule?.pendingBlacklisted != null || rule?.pendingWhitelisted != null)
            val pendingLabel = if (hasPending && !app.isAlwaysAllowed) {
                val futureBlocked = when (pendingMode) {
                    RuleMode.BLACKLIST -> rule?.pendingBlacklisted ?: rule?.blacklisted ?: false
                    RuleMode.WHITELIST -> !(rule?.pendingWhitelisted ?: rule?.whitelisted ?: false)
                }
                if (!futureBlocked) "Tomorrow: Allowed" else "Tomorrow: Blocked"
            } else {
                null
            }
            AppRuleRowUi(
                packageName = app.packageName,
                label = app.label,
                icon = app.icon,
                isAlwaysAllowed = app.isAlwaysAllowed,
                isBlocked = blocked,
                pendingTomorrowLabel = pendingLabel
            )
        }

        val trimmedQuery = query.trim()
        val filteredRows = if (trimmedQuery.isEmpty()) {
            allRows
        } else {
            allRows.filter {
                it.label.contains(trimmedQuery, ignoreCase = true) ||
                    it.packageName.contains(trimmedQuery, ignoreCase = true)
            }
        }

        val effectiveDemo = SystemDConfig.effectiveDemoMode(settings.demoMode)
        val effectiveLimitMs = SystemDConfig.dailyLimitThresholdMs(
            dailyLimitMinutes = settings.dailyLimitMinutes,
            demoMode = effectiveDemo
        )
        val exhausted = DailyLimitLogic.isLimitExhausted(
            dailyUsage = todayUsage,
            dailyLimitMinutes = settings.dailyLimitMinutes,
            demoMode = effectiveDemo
        )
        val today = todayDateFlow.value
        val showPending = settings.deferredRuleEffectiveDate == today

        RulesUiState(
            isLoadingApps = isLoading,
            ruleMode = settings.ruleMode,
            dailyLimitMinutes = settings.dailyLimitMinutes,
            usedBlockedMs = todayUsage.usedBlockedMs,
            effectiveLimitMs = effectiveLimitMs,
            isDailyLimitExhausted = exhausted,
            unlockedAnywayToday = todayUsage.unlockedAnyway,
            overtimeMs = todayUsage.overtimeMs,
            pendingRuleModeTomorrow = if (showPending) settings.pendingRuleModeOrNull() else null,
            pendingDailyLimitTomorrow = if (showPending) settings.pendingDailyLimitMinutes else null,
            deferralBanner = notice,
            isSessionActive = timerState.isSessionActive,
            searchQuery = query,
            apps = filteredRows,
            totalInstalledCount = allRows.size,
            blockedCount = allRows.count { it.isBlocked },
            parentStudentName = settings.studentName,
            parentPhone = settings.parentPhone,
            demoPhone = if (SystemDConfig.isDemoBuildEnabled) settings.demoPhone else "",
            parentAlertsEnabled = settings.parentAlertsEnabled,
            parentSmsSubscriptionId = settings.parentSmsSubscriptionId,
            lastSmsStatus = if (effectiveDemo) settings.demoLastSmsStatus else settings.lastSmsStatus,
            lastSmsStatusDetail = if (effectiveDemo) settings.demoLastSmsStatusDetail else settings.lastSmsStatusDetail,
            lastSmsStatusEpochMs = if (effectiveDemo) settings.demoLastSmsStatusEpochMs else settings.lastSmsStatusEpochMs,
            pauseSmsStatus = if (effectiveDemo) settings.demoPauseSmsStatus else settings.pauseSmsStatus,
            pauseSmsStatusDetail = if (effectiveDemo) settings.demoPauseSmsStatusDetail else settings.pauseSmsStatusDetail,
            pauseSmsStatusEpochMs = if (effectiveDemo) settings.demoPauseSmsStatusEpochMs else settings.pauseSmsStatusEpochMs,
            debugLogSummary = logSummary
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = RulesUiState()
    )

    fun refreshDateAndPendingRules() {
        val current = repository.todayDate()
        if (todayDateFlow.value != current) {
            todayDateFlow.value = current
            deferralNoticeFlow.value = null
        }
        viewModelScope.launch {
            if (repository.promotePendingRulesIfNeeded()) {
                deferralNoticeFlow.value = null
            }
            FocusTimerCoordinator.syncDailyUsageFromSystemStats(appContext)
        }
    }

    fun refreshInstalledApps() {
        refreshDateAndPendingRules()
        refreshDebugLogSummary()
        viewModelScope.launch {
            if (installedAppsFlow.value.isEmpty()) {
                isLoadingAppsFlow.value = true
            }
            installedAppsFlow.value = appsProvider.loadLaunchableApps()
            isLoadingAppsFlow.value = false
        }
    }

    fun refreshDebugLogSummary() {
        if (!SystemDConfig.isDebugLogEnabled) return
        viewModelScope.launch {
            DebugMonitorLogger.refreshSummary(appContext)
        }
    }

    fun shareDebugLogs() {
        if (!SystemDConfig.isDebugLogEnabled) return
        viewModelScope.launch {
            val uri = DebugMonitorLogger.getShareableLatestLogUri(appContext) ?: return@launch
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "LockIn debug test log")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(shareIntent, "Share test log").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { appContext.startActivity(chooser) }
        }
    }

    fun deleteDebugLogs() {
        if (!SystemDConfig.isDebugLogEnabled) return
        viewModelScope.launch {
            DebugMonitorLogger.deleteAllLogs(appContext)
        }
    }

    fun onSearchQueryChange(query: String) {
        searchQueryFlow.value = query
    }

    fun setRuleMode(mode: RuleMode) {
        val launchable = installedAppsFlow.value.map { it.packageName }
        val alwaysAllowed = installedAppsFlow.value
            .asSequence()
            .filter { it.isAlwaysAllowed }
            .map { it.packageName }
            .toSet()

        viewModelScope.launch {
            val outcome = repository.setRuleModeWithOutcome(
                mode = mode,
                knownLaunchablePackages = launchable,
                alwaysAllowedPackages = alwaysAllowed
            )
            handleOutcome(outcome)
            FocusTimerCoordinator.syncAndRecover(
                context = appContext,
                sourceTag = "RulesModeUpdated",
                allowServiceStart = true
            )
        }
    }

    fun setDailyLimitMinutes(minutes: Int) {
        viewModelScope.launch {
            val outcome = repository.setDailyLimitMinutesWithOutcome(minutes)
            handleOutcome(outcome)
            FocusTimerCoordinator.syncAndRecover(
                context = appContext,
                sourceTag = "RulesLimitUpdated",
                allowServiceStart = true
            )
        }
    }

    fun setAppBlocked(row: AppRuleRowUi, blocked: Boolean) {
        if (row.isAlwaysAllowed) return
        val alwaysAllowed = installedAppsFlow.value
            .asSequence()
            .filter { it.isAlwaysAllowed }
            .map { it.packageName }
            .toSet()

        viewModelScope.launch {
            val outcome = repository.setAppBlockedWithOutcome(
                packageName = row.packageName,
                appName = row.label,
                blocked = blocked,
                alwaysAllowedPackages = alwaysAllowed
            )
            handleOutcome(outcome)
            FocusTimerCoordinator.syncAndRecover(
                context = appContext,
                sourceTag = "RulesAppUpdated",
                allowServiceStart = true
            )
        }
    }

    fun saveParentAlertSettings(
        studentName: String,
        parentPhone: String,
        demoPhone: String,
        parentAlertsEnabled: Boolean,
        parentSmsSubscriptionId: Int
    ) {
        viewModelScope.launch {
            repository.saveParentAlertSettings(
                studentName = studentName,
                parentPhone = parentPhone,
                demoPhone = demoPhone,
                parentAlertsEnabled = parentAlertsEnabled,
                parentSmsSubscriptionId = parentSmsSubscriptionId
            )
        }
    }

    private fun handleOutcome(outcome: RuleUpdateOutcome) {
        deferralNoticeFlow.value = when (outcome) {
            RuleUpdateOutcome.DEFERRED_UNTIL_TOMORROW ->
                "Today's limit is used up — loosening changes apply from tomorrow."
            RuleUpdateOutcome.APPLIED_NOW,
            RuleUpdateOutcome.BLOCKED_BY_SESSION -> null
        }
    }

    class Factory(
        private val appContext: Application,
        private val repository: LockInRepository,
        private val appsProvider: InstalledAppsProvider
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            RulesViewModel(appContext, repository, appsProvider) as T
    }
}
