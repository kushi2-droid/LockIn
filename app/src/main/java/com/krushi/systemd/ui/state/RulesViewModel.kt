package com.krushi.systemd.ui.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.krushi.systemd.apps.InstalledAppInfo
import com.krushi.systemd.apps.InstalledAppsProvider
import com.krushi.systemd.data.model.RuleEngine
import com.krushi.systemd.data.model.RuleMode
import com.krushi.systemd.data.repository.LockInRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AppRuleRowUi(
    val packageName: String,
    val label: String,
    val icon: androidx.compose.ui.graphics.ImageBitmap?,
    val isAlwaysAllowed: Boolean,
    val isBlocked: Boolean
)

data class RulesUiState(
    val isLoadingApps: Boolean = true,
    val ruleMode: RuleMode = RuleMode.BLACKLIST,
    val dailyLimitMinutes: Int = 0,
    val isSessionActive: Boolean = false,
    val searchQuery: String = "",
    val apps: List<AppRuleRowUi> = emptyList(),
    val totalInstalledCount: Int = 0,
    val blockedCount: Int = 0
)

class RulesViewModel(
    private val repository: LockInRepository,
    private val appsProvider: InstalledAppsProvider
) : ViewModel() {

    private val installedAppsFlow = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    private val isLoadingAppsFlow = MutableStateFlow(true)
    private val searchQueryFlow = MutableStateFlow("")

    init {
        refreshInstalledApps()
    }

    val uiState: StateFlow<RulesUiState> = combine(
        installedAppsFlow,
        isLoadingAppsFlow,
        searchQueryFlow,
        repository.observeSettings(),
        repository.observeAllRules(),
        repository.observeTimerState()
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val installed = values[0] as List<InstalledAppInfo>
        val isLoading = values[1] as Boolean
        val query = values[2] as String
        val settings = values[3] as com.krushi.systemd.data.local.entity.AppSettingsEntity
        @Suppress("UNCHECKED_CAST")
        val rulesByPkg = values[4] as Map<String, com.krushi.systemd.data.local.entity.AppRuleEntity>
        val timerState = values[5] as com.krushi.systemd.data.local.entity.TimerStateEntity

        val alwaysAllowedSet = installed
            .asSequence()
            .filter { it.isAlwaysAllowed }
            .map { it.packageName }
            .toSet()

        val allRows = installed.map { app ->
            val blocked = RuleEngine.isAppBlocked(
                packageName = app.packageName,
                mode = settings.ruleMode,
                rule = rulesByPkg[app.packageName],
                alwaysAllowedPackages = alwaysAllowedSet,
                hasLauncherIcon = true
            )
            AppRuleRowUi(
                packageName = app.packageName,
                label = app.label,
                icon = app.icon,
                isAlwaysAllowed = app.isAlwaysAllowed,
                isBlocked = blocked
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

        RulesUiState(
            isLoadingApps = isLoading,
            ruleMode = settings.ruleMode,
            dailyLimitMinutes = settings.dailyLimitMinutes,
            isSessionActive = timerState.isSessionActive,
            searchQuery = query,
            apps = filteredRows,
            totalInstalledCount = allRows.size,
            blockedCount = allRows.count { it.isBlocked }
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = RulesUiState()
    )

    fun refreshInstalledApps() {
        viewModelScope.launch {
            if (installedAppsFlow.value.isEmpty()) {
                isLoadingAppsFlow.value = true
            }
            installedAppsFlow.value = appsProvider.loadLaunchableApps()
            isLoadingAppsFlow.value = false
        }
    }

    fun onSearchQueryChange(query: String) {
        searchQueryFlow.value = query
    }

    fun setRuleMode(mode: RuleMode) {
        viewModelScope.launch {
            repository.setRuleMode(mode)
        }
    }

    fun setDailyLimitMinutes(minutes: Int) {
        viewModelScope.launch {
            repository.setDailyLimitMinutes(minutes)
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
            repository.setAppBlocked(
                packageName = row.packageName,
                appName = row.label,
                blocked = blocked,
                alwaysAllowedPackages = alwaysAllowed
            )
        }
    }

    class Factory(
        private val repository: LockInRepository,
        private val appsProvider: InstalledAppsProvider
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            RulesViewModel(repository, appsProvider) as T
    }
}
