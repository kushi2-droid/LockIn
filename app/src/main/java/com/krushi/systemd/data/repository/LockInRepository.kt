package com.krushi.systemd.data.repository

import android.os.SystemClock
import com.krushi.systemd.data.local.LockInDatabase
import com.krushi.systemd.data.local.entity.AppRuleEntity
import com.krushi.systemd.data.local.entity.AppSettingsEntity
import com.krushi.systemd.data.local.entity.FocusSessionLogEntity
import com.krushi.systemd.data.local.entity.TaskEntity
import com.krushi.systemd.data.local.entity.TimerStateEntity
import com.krushi.systemd.data.model.RuleEngine
import com.krushi.systemd.data.model.RuleMode
import com.krushi.systemd.timer.DeviceClock
import com.krushi.systemd.timer.FocusEvaluation
import com.krushi.systemd.timer.FocusSessionMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private object DefaultWallClock : DeviceClock {
    override fun nowEpochMs(): Long = System.currentTimeMillis()
    override fun nowElapsedMs(): Long = SystemClock.elapsedRealtime()
    override fun bootCount(): Int = -1
}

class LockInRepository(
    private val database: LockInDatabase,
    private val deviceClock: DeviceClock = DefaultWallClock,
    private val todayDateProvider: () -> String = { LocalDate.now().toString() }
) {
    private val taskDao = database.taskDao()
    private val ruleDao = database.ruleDao()
    private val stateDao = database.stateDao()
    private val timerMutex = Mutex()

    fun todayDate(): String = todayDateProvider()

    fun observeTodayTasks(todayDate: String = todayDate()): Flow<List<TaskEntity>> =
        taskDao.observeTodayTasks(todayDate)

    fun observeAllRules(): Flow<Map<String, AppRuleEntity>> =
        ruleDao.observeAllRules().map { list -> list.associateBy { it.packageName } }

    fun observeSettings(): Flow<AppSettingsEntity> =
        ruleDao.observeSettings().map { it ?: AppSettingsEntity() }

    fun observeTimerState(): Flow<TimerStateEntity> =
        stateDao.observeTimerState().map { it ?: TimerStateEntity() }

    fun observeLatestSessionLog(): Flow<FocusSessionLogEntity?> =
        stateDao.observeSessionLogs().map { it.firstOrNull() }

    suspend fun getTimerState(): TimerStateEntity = withContext(Dispatchers.IO) {
        stateDao.getTimerState() ?: TimerStateEntity()
    }

    suspend fun ensureDefaults(): Unit = withContext(Dispatchers.IO) {
        if (ruleDao.getSettings() == null) {
            ruleDao.upsertSettings(AppSettingsEntity())
        }
        if (stateDao.getTimerState() == null) {
            stateDao.upsertTimerState(TimerStateEntity())
        }
    }

    suspend fun addTask(title: String, selectForSession: Boolean = false): Long? =
        withContext(Dispatchers.IO) {
            val trimmed = title.trim()
            if (trimmed.isEmpty()) return@withContext null
            taskDao.insert(
                TaskEntity(
                    title = trimmed,
                    createdDate = todayDate(),
                    selectedForSession = selectForSession,
                    isDone = false,
                    completedDate = null,
                    sortOrder = System.currentTimeMillis()
                )
            )
        }

    suspend fun editTaskTitle(taskId: Long, newTitle: String): Boolean =
        withContext(Dispatchers.IO) {
            val trimmed = newTitle.trim()
            if (trimmed.isEmpty()) return@withContext false
            taskDao.updateTitle(taskId, trimmed)
            true
        }

    suspend fun toggleTaskDone(taskId: Long) = withContext(Dispatchers.IO) {
        val current = taskDao.getById(taskId) ?: return@withContext
        val nextDone = !current.isDone
        val completedDate = if (nextDone) todayDate() else null
        taskDao.updateDone(taskId, nextDone, completedDate)
    }

    suspend fun toggleTaskForSession(taskId: Long) = withContext(Dispatchers.IO) {
        val current = taskDao.getById(taskId) ?: return@withContext
        taskDao.updateSelectedForSession(taskId, !current.selectedForSession)
    }

    suspend fun deleteTask(taskId: Long) = withContext(Dispatchers.IO) {
        taskDao.deleteById(taskId)
    }

    suspend fun setDemoMode(enabled: Boolean) = withContext(Dispatchers.IO) {
        val current = ruleDao.getSettings() ?: AppSettingsEntity()
        ruleDao.upsertSettings(current.copy(demoMode = enabled))
    }

    suspend fun setRuleMode(mode: RuleMode): Boolean = withContext(Dispatchers.IO) {
        if (isSessionLocked()) return@withContext false
        val current = ruleDao.getSettings() ?: AppSettingsEntity()
        ruleDao.upsertSettings(current.copy(ruleMode = mode))
        true
    }

    suspend fun setDailyLimitMinutes(minutes: Int): Boolean = withContext(Dispatchers.IO) {
        if (isSessionLocked()) return@withContext false
        val current = ruleDao.getSettings() ?: AppSettingsEntity()
        ruleDao.upsertSettings(current.copy(dailyLimitMinutes = minutes.coerceAtLeast(0)))
        true
    }

    suspend fun setAppBlocked(
        packageName: String,
        appName: String,
        blocked: Boolean,
        alwaysAllowedPackages: Set<String>
    ): Boolean = withContext(Dispatchers.IO) {
        if (isSessionLocked()) return@withContext false
        if (alwaysAllowedPackages.contains(packageName)) return@withContext false

        val settings = ruleDao.getSettings() ?: AppSettingsEntity()
        val existing = ruleDao.getRule(packageName)
        val now = deviceClock.nowEpochMs()

        val updated = when (settings.ruleMode) {
            RuleMode.BLACKLIST -> (existing ?: AppRuleEntity(packageName, appName)).copy(
                appName = appName,
                blacklisted = blocked,
                updatedAtEpochMs = now
            )

            RuleMode.WHITELIST -> (existing ?: AppRuleEntity(packageName, appName)).copy(
                appName = appName,
                whitelisted = !blocked,
                updatedAtEpochMs = now
            )
        }
        ruleDao.upsertRule(updated)
        true
    }

    suspend fun isPackageBlocked(
        packageName: String,
        alwaysAllowedPackages: Set<String>,
        hasLauncherIcon: Boolean
    ): Boolean = withContext(Dispatchers.IO) {
        val settings = ruleDao.getSettings() ?: AppSettingsEntity()
        val rule = ruleDao.getRule(packageName)
        RuleEngine.isAppBlocked(
            packageName = packageName,
            mode = settings.ruleMode,
            rule = rule,
            alwaysAllowedPackages = alwaysAllowedPackages,
            hasLauncherIcon = hasLauncherIcon
        )
    }

    suspend fun startFocusSession(
        presetMinutes: Int,
        breakCount: Int,
        breakMinutesEach: Int,
        allowedStudyAppPackage: String?,
        allowedStudyAppLabel: String?,
        isStrictMode: Boolean = false
    ): TimerStateEntity = withContext(Dispatchers.IO) {
        timerMutex.withLock {
            val settings = ruleDao.getSettings() ?: AppSettingsEntity()
            val existing = stateDao.getTimerState() ?: TimerStateEntity()
            val started = FocusSessionMath.createStartedState(
                existing = existing,
                presetMinutes = presetMinutes,
                breakCount = breakCount,
                breakMinutesEach = breakMinutesEach,
                allowedStudyAppPackage = allowedStudyAppPackage,
                allowedStudyAppLabel = allowedStudyAppLabel,
                demoMode = settings.demoMode,
                nowEpochMs = deviceClock.nowEpochMs(),
                nowElapsedMs = deviceClock.nowElapsedMs(),
                currentBootCount = deviceClock.bootCount(),
                isStrictMode = isStrictMode
            )
            stateDao.upsertTimerState(started)
            started
        }
    }

    suspend fun pauseFocus(): FocusEvaluation = withContext(Dispatchers.IO) {
        timerMutex.withLock {
            val current = stateDao.getTimerState() ?: TimerStateEntity()
            val (nextState, eval) = FocusSessionMath.pauseFocus(
                state = current,
                nowEpochMs = deviceClock.nowEpochMs(),
                nowElapsedMs = deviceClock.nowElapsedMs(),
                currentBootCount = deviceClock.bootCount()
            )
            applyEvaluatedTransition(current, nextState, eval)
        }
    }

    suspend fun resumeFocus(): FocusEvaluation = withContext(Dispatchers.IO) {
        timerMutex.withLock {
            val current = stateDao.getTimerState() ?: TimerStateEntity()
            val (nextState, eval) = FocusSessionMath.resumeFocus(
                state = current,
                nowEpochMs = deviceClock.nowEpochMs(),
                nowElapsedMs = deviceClock.nowElapsedMs(),
                currentBootCount = deviceClock.bootCount()
            )
            applyEvaluatedTransition(current, nextState, eval)
        }
    }

    suspend fun startBreak(): FocusEvaluation = withContext(Dispatchers.IO) {
        timerMutex.withLock {
            val current = stateDao.getTimerState() ?: TimerStateEntity()
            val (nextState, eval) = FocusSessionMath.startBreak(
                state = current,
                nowEpochMs = deviceClock.nowEpochMs(),
                nowElapsedMs = deviceClock.nowElapsedMs(),
                currentBootCount = deviceClock.bootCount()
            )
            applyEvaluatedTransition(current, nextState, eval)
        }
    }

    suspend fun endBreakEarly(): FocusEvaluation = withContext(Dispatchers.IO) {
        timerMutex.withLock {
            val current = stateDao.getTimerState() ?: TimerStateEntity()
            val (nextState, eval) = FocusSessionMath.endBreakEarly(
                state = current,
                nowEpochMs = deviceClock.nowEpochMs(),
                nowElapsedMs = deviceClock.nowElapsedMs(),
                currentBootCount = deviceClock.bootCount()
            )
            applyEvaluatedTransition(current, nextState, eval)
        }
    }

    suspend fun syncTimerState(): FocusEvaluation = withContext(Dispatchers.IO) {
        timerMutex.withLock {
            val current = stateDao.getTimerState() ?: return@withLock FocusEvaluation.Idle
            val eval = FocusSessionMath.evaluate(
                state = current,
                nowEpochMs = deviceClock.nowEpochMs(),
                nowElapsedMs = deviceClock.nowElapsedMs(),
                currentBootCount = deviceClock.bootCount()
            )
            applyEvaluatedTransition(current, current, eval)
        }
    }

    private suspend fun applyEvaluatedTransition(
        previous: TimerStateEntity,
        candidateState: TimerStateEntity,
        eval: FocusEvaluation
    ): FocusEvaluation {
        return when (eval) {
            FocusEvaluation.Idle -> FocusEvaluation.Idle
            is FocusEvaluation.Running -> {
                val stateToPersist = eval.normalizedState ?: candidateState
                if (stateToPersist != previous) {
                    stateDao.upsertTimerState(stateToPersist)
                }
                eval
            }

            is FocusEvaluation.Completed -> {
                val actualNow = deviceClock.nowEpochMs()
                val cleared = FocusSessionMath.clearSessionState(previous).copy(
                    lastCompletedScheduledEpochMs = eval.scheduledEndEpochMs,
                    lastCompletedActualEpochMs = actualNow
                )
                stateDao.upsertTimerState(cleared)
                val logDate = Instant.ofEpochMilli(eval.scheduledEndEpochMs)
                    .atZone(ZoneId.systemDefault())
                    .toLocalDate()
                    .toString()
                stateDao.insertSessionLog(
                    FocusSessionLogEntity(
                        date = logDate,
                        startedAtEpochMs = eval.startedAtEpochMs,
                        endedAtEpochMs = eval.scheduledEndEpochMs,
                        focusedDurationMs = eval.focusedDurationMs,
                        completed = true,
                        endedByProof = false,
                        endedByEmergencyExit = false
                    )
                )
                eval
            }
        }
    }

    private suspend fun isSessionLocked(): Boolean =
        stateDao.getTimerState()?.isSessionActive == true
}
