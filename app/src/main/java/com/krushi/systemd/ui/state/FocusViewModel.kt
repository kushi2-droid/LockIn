package com.krushi.systemd.ui.state

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.krushi.systemd.apps.InstalledAppInfo
import com.krushi.systemd.apps.InstalledAppsProvider
import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.data.local.entity.FocusSessionLogEntity
import com.krushi.systemd.data.local.entity.TaskCounts
import com.krushi.systemd.data.local.entity.TaskEntity
import com.krushi.systemd.data.local.entity.TaskLogic
import com.krushi.systemd.data.local.entity.TimerStateEntity
import com.krushi.systemd.data.repository.LockInRepository
import com.krushi.systemd.service.FocusTimerCoordinator
import com.krushi.systemd.timer.DeviceClock
import com.krushi.systemd.timer.FocusEvaluation
import com.krushi.systemd.timer.FocusSessionMath
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SessionSetupDraft(
    val presetMinutes: Int = SystemDConfig.MIN_SESSION_MINUTES,
    val breakCount: Int = 1,
    val breakMinutesEach: Int = 5,
    val pauseLimitMinutes: Int = SystemDConfig.DEFAULT_PAUSE_LIMIT_MINUTES,
    val allowedStudyAppPackage: String? = null,
    val allowedStudyAppLabel: String? = null,
    val quickTaskTitle: String = ""
) {
    val maxTotalBreakMinutes: Int
        get() = SystemDConfig.maxTotalBreakMinutes(presetMinutes)

    val maxBreakMinutesEach: Int
        get() = if (breakCount <= 0) 0 else maxTotalBreakMinutes / breakCount

    val totalBreakMinutes: Int
        get() = breakCount * breakMinutesEach
}

data class FocusUiState(
    val isSetupOpen: Boolean = false,
    val demoMode: Boolean = false,
    val evaluation: FocusEvaluation = FocusEvaluation.Idle,
    val setupDraft: SessionSetupDraft = SessionSetupDraft(),
    val todayTasks: List<TaskEntity> = emptyList(),
    val sessionTasks: List<TaskEntity> = emptyList(),
    val todayCounts: TaskCounts = TaskCounts(0, 0),
    val sessionCounts: TaskCounts = TaskCounts(0, 0),
    val latestSessionLog: FocusSessionLogEntity? = null,
    val studyAppCandidates: List<InstalledAppInfo> = emptyList()
)

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class FocusViewModel(
    private val appContext: Application,
    private val repository: LockInRepository,
    private val deviceClock: DeviceClock,
    private val appsProvider: InstalledAppsProvider
) : ViewModel() {

    private val isSetupOpenFlow = MutableStateFlow(false)
    private val setupDraftFlow = MutableStateFlow(SessionSetupDraft())
    private val todayDateFlow = MutableStateFlow(repository.todayDate())
    private val studyAppsFlow = MutableStateFlow<List<InstalledAppInfo>>(emptyList())

    private val todayTasksFlow = todayDateFlow.flatMapLatest { date ->
        repository.observeTodayTasks(date)
    }

    // Re-evaluates timestamp snapshot every second boundary while a session is active.
    private val liveEvaluationFlow = repository.observeTimerState().flatMapLatest { timerState ->
        flow {
            if (!timerState.isSessionActive) {
                emit(FocusEvaluation.Idle)
                return@flow
            }
            var syncedPauseWarning = timerState.pauseWarningNotified
            var syncedPauseExhausted = timerState.pauseExhaustedLogged
            while (true) {
                val eval = FocusSessionMath.evaluate(
                    state = timerState,
                    nowEpochMs = deviceClock.nowEpochMs(),
                    nowElapsedMs = deviceClock.nowElapsedMs(),
                    currentBootCount = deviceClock.bootCount()
                )
                if (eval is FocusEvaluation.Completed) {
                    val synced = FocusTimerCoordinator.syncAndRecover(
                        context = appContext,
                        sourceTag = "FocusViewModel",
                        allowServiceStart = false
                    )
                    emit(synced)
                    break
                } else {
                    emit(eval)
                    if (eval !is FocusEvaluation.Running) break
                    if (eval.justEnteredPauseWarning != null && !syncedPauseWarning) {
                        syncedPauseWarning = true
                        FocusTimerCoordinator.syncAndRecover(
                            context = appContext,
                            sourceTag = "FocusViewModelPauseWarning",
                            allowServiceStart = true
                        )
                    }
                    if (eval.justExhaustedPauseLimit != null && !syncedPauseExhausted) {
                        syncedPauseExhausted = true
                        FocusTimerCoordinator.syncAndRecover(
                            context = appContext,
                            sourceTag = "FocusViewModelPauseExhausted",
                            allowServiceStart = true
                        )
                    }
                    if (eval.snapshot.isPaused && eval.snapshot.isPauseExhausted) break
                    val targetMs = if (eval.snapshot.isPaused) {
                        eval.snapshot.pauseRemainingMs.coerceAtLeast(1L)
                    } else {
                        eval.snapshot.displayRemainingMs.coerceAtLeast(1L)
                    }
                    val mod = targetMs % 1_000L
                    val waitMs = ((if (mod == 0L) 1_000L else mod) + 25L).coerceAtMost(targetMs + 25L)
                    delay(waitMs)
                }
            }
        }
    }

    val uiState: StateFlow<FocusUiState> = combine(
        isSetupOpenFlow,
        setupDraftFlow,
        repository.observeSettings(),
        liveEvaluationFlow,
        todayTasksFlow,
        repository.observeLatestSessionLog(),
        studyAppsFlow
    ) { values ->
        val setupOpen = values[0] as Boolean
        val draft = values[1] as SessionSetupDraft
        val settings = values[2] as com.krushi.systemd.data.local.entity.AppSettingsEntity
        val eval = values[3] as FocusEvaluation
        @Suppress("UNCHECKED_CAST")
        val todayTasks = values[4] as List<TaskEntity>
        val latestLog = values[5] as FocusSessionLogEntity?
        @Suppress("UNCHECKED_CAST")
        val candidates = values[6] as List<InstalledAppInfo>

        val sessionTasks = TaskLogic.filterSessionTasks(todayTasks)
        val running = eval is FocusEvaluation.Running
        FocusUiState(
            isSetupOpen = setupOpen && !running,
            demoMode = SystemDConfig.effectiveDemoMode(settings.demoMode),
            evaluation = eval,
            setupDraft = draft,
            todayTasks = todayTasks,
            sessionTasks = sessionTasks,
            todayCounts = TaskLogic.countDone(todayTasks),
            sessionCounts = TaskLogic.countDone(sessionTasks),
            latestSessionLog = latestLog,
            studyAppCandidates = candidates
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = FocusUiState()
    )

    fun refreshOnResume() {
        val current = repository.todayDate()
        if (todayDateFlow.value != current) {
            todayDateFlow.value = current
        }
        viewModelScope.launch {
            FocusTimerCoordinator.syncAndRecover(
                context = appContext,
                sourceTag = "FocusViewModelResume",
                allowServiceStart = true
            )
        }
    }

    fun openSetup() {
        isSetupOpenFlow.value = true
        viewModelScope.launch {
            if (studyAppsFlow.value.isEmpty()) {
                studyAppsFlow.value = appsProvider.loadLaunchableApps()
            }
        }
    }

    fun closeSetup() {
        isSetupOpenFlow.value = false
    }

    fun selectPreset(minutes: Int) {
        val current = setupDraftFlow.value
        val maxTotal = SystemDConfig.maxTotalBreakMinutes(minutes)
        val clampedCount = current.breakCount.coerceIn(0, maxTotal.coerceAtMost(3))
        val clampedEach = if (clampedCount == 0) {
            0
        } else {
            val maxEach = maxTotal / clampedCount
            current.breakMinutesEach.coerceIn(1, maxEach)
        }
        setupDraftFlow.value = current.copy(
            presetMinutes = minutes,
            breakCount = clampedCount,
            breakMinutesEach = clampedEach
        )
    }

    fun selectBreakCount(count: Int) {
        val current = setupDraftFlow.value
        val maxTotal = current.maxTotalBreakMinutes
        val validCount = count.coerceIn(0, maxTotal.coerceAtMost(3))
        val newEach = if (validCount == 0) {
            0
        } else {
            val maxEach = maxTotal / validCount
            val candidate = if (current.breakMinutesEach > 0) current.breakMinutesEach else minOf(5, maxEach)
            candidate.coerceIn(1, maxEach)
        }
        setupDraftFlow.value = current.copy(
            breakCount = validCount,
            breakMinutesEach = newEach
        )
    }

    fun adjustBreakMinutes(delta: Int) {
        val current = setupDraftFlow.value
        if (current.breakCount <= 0) return
        val maxEach = current.maxBreakMinutesEach
        if (maxEach < 1) return
        val next = (current.breakMinutesEach + delta).coerceIn(1, maxEach)
        setupDraftFlow.value = current.copy(breakMinutesEach = next)
    }

    fun selectPauseLimit(minutes: Int) {
        if (minutes !in SystemDConfig.PAUSE_LIMIT_PRESETS_MINUTES) return
        setupDraftFlow.value = setupDraftFlow.value.copy(pauseLimitMinutes = minutes)
    }

    fun selectStudyApp(app: InstalledAppInfo?) {
        setupDraftFlow.value = setupDraftFlow.value.copy(
            allowedStudyAppPackage = app?.packageName,
            allowedStudyAppLabel = app?.label
        )
    }

    fun onQuickTaskTitleChange(value: String) {
        setupDraftFlow.value = setupDraftFlow.value.copy(quickTaskTitle = value)
    }

    fun addQuickTaskForSession() {
        val title = setupDraftFlow.value.quickTaskTitle.trim()
        if (title.isEmpty()) return
        setupDraftFlow.value = setupDraftFlow.value.copy(quickTaskTitle = "")
        viewModelScope.launch {
            repository.addTask(title = title, selectForSession = true)
        }
    }

    fun toggleTaskForSession(taskId: Long) {
        viewModelScope.launch {
            repository.toggleTaskForSession(taskId)
        }
    }

    fun toggleTaskDone(taskId: Long) {
        viewModelScope.launch {
            repository.toggleTaskDone(taskId)
        }
    }

    fun startSession(isStrictMode: Boolean) {
        val draft = setupDraftFlow.value
        viewModelScope.launch {
            repository.startFocusSession(
                presetMinutes = draft.presetMinutes,
                breakCount = draft.breakCount,
                breakMinutesEach = draft.breakMinutesEach,
                allowedStudyAppPackage = draft.allowedStudyAppPackage,
                allowedStudyAppLabel = draft.allowedStudyAppLabel,
                isStrictMode = isStrictMode,
                pauseLimitMinutes = draft.pauseLimitMinutes
            )
            isSetupOpenFlow.value = false
            FocusTimerCoordinator.syncAndRecover(
                context = appContext,
                sourceTag = if (isStrictMode) "SESSION_START_STRICT" else "SESSION_START_NORMAL",
                allowServiceStart = true
            )
        }
    }

    fun pauseFocus() {
        viewModelScope.launch {
            repository.pauseFocus()
            FocusTimerCoordinator.syncAndRecover(
                context = appContext,
                sourceTag = "SESSION_PAUSE",
                allowServiceStart = true
            )
        }
    }

    fun resumeFocus() {
        viewModelScope.launch {
            repository.resumeFocus()
            FocusTimerCoordinator.syncAndRecover(
                context = appContext,
                sourceTag = "SESSION_RESUME",
                allowServiceStart = true
            )
        }
    }

    fun useBreak() {
        viewModelScope.launch {
            repository.startBreak()
            FocusTimerCoordinator.syncAndRecover(
                context = appContext,
                sourceTag = "BREAK_START",
                allowServiceStart = true
            )
        }
    }

    fun endBreakEarly() {
        viewModelScope.launch {
            repository.endBreakEarly()
            FocusTimerCoordinator.syncAndRecover(
                context = appContext,
                sourceTag = "BREAK_END_EARLY",
                allowServiceStart = true
            )
        }
    }

    class Factory(
        private val appContext: Application,
        private val repository: LockInRepository,
        private val deviceClock: DeviceClock,
        private val appsProvider: InstalledAppsProvider
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            FocusViewModel(appContext, repository, deviceClock, appsProvider) as T
    }
}
