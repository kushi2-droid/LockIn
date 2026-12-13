package com.krushi.systemd.data.repository

import android.os.SystemClock
import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.data.local.LockInDatabase
import com.krushi.systemd.data.local.entity.AppRuleEntity
import com.krushi.systemd.data.local.entity.AppSettingsEntity
import com.krushi.systemd.data.local.entity.DailyUsageEntity
import com.krushi.systemd.data.local.entity.FocusSessionLogEntity
import com.krushi.systemd.data.local.entity.TaskEntity
import com.krushi.systemd.data.local.entity.TimerStateEntity
import com.krushi.systemd.data.model.DailyLimitLogic
import com.krushi.systemd.data.model.MonitorDecision
import com.krushi.systemd.data.model.RuleChangeDisposition
import com.krushi.systemd.data.model.RuleEngine
import com.krushi.systemd.data.model.RuleMode
import com.krushi.systemd.data.model.RuleUpdateOutcome
import com.krushi.systemd.timer.DeviceClock
import com.krushi.systemd.timer.EmergencyExitMath
import com.krushi.systemd.timer.EmergencyExitStatus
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
    private val rulesMutex = Mutex()

    fun todayDate(): String = todayDateProvider()

    fun observeTodayTasks(todayDate: String = todayDate()): Flow<List<TaskEntity>> =
        taskDao.observeTodayTasks(todayDate)

    fun observeAllRules(): Flow<Map<String, AppRuleEntity>> =
        ruleDao.observeAllRules().map { list -> list.associateBy { it.packageName } }

    fun observeSettings(): Flow<AppSettingsEntity> =
        ruleDao.observeSettings().map { it ?: AppSettingsEntity() }

    fun observeTimerState(): Flow<TimerStateEntity> =
        stateDao.observeTimerState().map { it ?: TimerStateEntity() }

    fun observeDailyUsage(date: String = todayDate()): Flow<DailyUsageEntity> =
        stateDao.observeDailyUsage(date).map { it ?: DailyUsageEntity(date = date) }

    fun observeLatestSessionLog(): Flow<FocusSessionLogEntity?> =
        stateDao.observeSessionLogs().map { it.firstOrNull() }

    suspend fun getTimerState(): TimerStateEntity = withContext(Dispatchers.IO) {
        stateDao.getTimerState() ?: TimerStateEntity()
    }

    suspend fun getSettings(): AppSettingsEntity = withContext(Dispatchers.IO) {
        ruleDao.getSettings() ?: AppSettingsEntity()
    }

    suspend fun getSessionTaskSummary(): String? = withContext(Dispatchers.IO) {
        taskDao.getActiveSessionTaskTitles().firstOrNull()
    }

    suspend fun ensureDefaults(): Unit = withContext(Dispatchers.IO) {
        rulesMutex.withLock {
            if (ruleDao.getSettings() == null) {
                ruleDao.upsertSettings(AppSettingsEntity())
            }
            promotePendingRulesLocked(todayDate())
        }
        timerMutex.withLock {
            if (stateDao.getTimerState() == null) {
                stateDao.upsertTimerState(TimerStateEntity())
            }
        }
    }

    suspend fun promotePendingRulesIfNeeded(): Boolean = withContext(Dispatchers.IO) {
        rulesMutex.withLock {
            promotePendingRulesLocked(todayDate())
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

    suspend fun setRuleMode(mode: RuleMode): Boolean =
        setRuleModeWithOutcome(mode) != RuleUpdateOutcome.BLOCKED_BY_SESSION

    suspend fun setRuleModeWithOutcome(
        mode: RuleMode,
        knownLaunchablePackages: Collection<String> = emptyList(),
        alwaysAllowedPackages: Set<String> = emptySet()
    ): RuleUpdateOutcome = withContext(Dispatchers.IO) {
        rulesMutex.withLock {
            if (isSessionLocked()) return@withLock RuleUpdateOutcome.BLOCKED_BY_SESSION
            val today = todayDate()
            promotePendingRulesLocked(today)
            val current = ruleDao.getSettings() ?: AppSettingsEntity()
            val allRules = ruleDao.getAllRules()
            val rulesByPkg = allRules.associateBy { it.packageName }
            val exhausted = isLimitExhaustedTodayLocked(today, current)

            val disposition = DailyLimitLogic.classifyModeSwitch(
                currentMode = current.ruleMode,
                targetMode = mode,
                knownLaunchablePackages = knownLaunchablePackages,
                rulesByPackage = rulesByPkg,
                alwaysAllowedPackages = alwaysAllowedPackages,
                limitExhaustedToday = exhausted
            )

            if (disposition == RuleChangeDisposition.DEFER_UNTIL_TOMORROW) {
                ruleDao.upsertSettings(
                    current.copy(
                        deferredRuleEffectiveDate = today,
                        pendingRuleModeName = mode.name
                    )
                )
                RuleUpdateOutcome.DEFERRED_UNTIL_TOMORROW
            } else {
                val updated = current.copy(
                    ruleMode = mode,
                    pendingRuleModeName = null
                )
                ruleDao.upsertSettings(clearDeferredDateIfNoPendingLocked(updated, allRules))
                RuleUpdateOutcome.APPLIED_NOW
            }
        }
    }

    suspend fun setDailyLimitMinutes(minutes: Int): Boolean =
        setDailyLimitMinutesWithOutcome(minutes) != RuleUpdateOutcome.BLOCKED_BY_SESSION

    suspend fun setDailyLimitMinutesWithOutcome(minutes: Int): RuleUpdateOutcome =
        withContext(Dispatchers.IO) {
            rulesMutex.withLock {
                if (isSessionLocked()) return@withLock RuleUpdateOutcome.BLOCKED_BY_SESSION
                val today = todayDate()
                promotePendingRulesLocked(today)
                val current = ruleDao.getSettings() ?: AppSettingsEntity()
                val cleanMinutes = minutes.coerceAtLeast(0)
                val exhausted = isLimitExhaustedTodayLocked(today, current)

                val disposition = DailyLimitLogic.classifyDailyLimitChange(
                    currentLimitMinutes = current.dailyLimitMinutes,
                    newLimitMinutes = cleanMinutes,
                    limitExhaustedToday = exhausted
                )

                if (disposition == RuleChangeDisposition.DEFER_UNTIL_TOMORROW) {
                    ruleDao.upsertSettings(
                        current.copy(
                            deferredRuleEffectiveDate = today,
                            pendingDailyLimitMinutes = cleanMinutes
                        )
                    )
                    RuleUpdateOutcome.DEFERRED_UNTIL_TOMORROW
                } else {
                    val allRules = ruleDao.getAllRules()
                    val updated = current.copy(
                        dailyLimitMinutes = cleanMinutes,
                        pendingDailyLimitMinutes = null
                    )
                    ruleDao.upsertSettings(clearDeferredDateIfNoPendingLocked(updated, allRules))
                    RuleUpdateOutcome.APPLIED_NOW
                }
            }
        }

    suspend fun setAppBlocked(
        packageName: String,
        appName: String,
        blocked: Boolean,
        alwaysAllowedPackages: Set<String>
    ): Boolean = setAppBlockedWithOutcome(
        packageName = packageName,
        appName = appName,
        blocked = blocked,
        alwaysAllowedPackages = alwaysAllowedPackages
    ) != RuleUpdateOutcome.BLOCKED_BY_SESSION

    suspend fun setAppBlockedWithOutcome(
        packageName: String,
        appName: String,
        blocked: Boolean,
        alwaysAllowedPackages: Set<String>
    ): RuleUpdateOutcome = withContext(Dispatchers.IO) {
        if (alwaysAllowedPackages.contains(packageName)) return@withContext RuleUpdateOutcome.BLOCKED_BY_SESSION
        rulesMutex.withLock {
            if (isSessionLocked()) return@withLock RuleUpdateOutcome.BLOCKED_BY_SESSION
            val today = todayDate()
            promotePendingRulesLocked(today)

            val settings = ruleDao.getSettings() ?: AppSettingsEntity()
            val existing = ruleDao.getRule(packageName)
            val now = deviceClock.nowEpochMs()
            val currentlyBlocked = RuleEngine.isAppBlocked(
                packageName = packageName,
                mode = settings.ruleMode,
                rule = existing,
                alwaysAllowedPackages = alwaysAllowedPackages,
                hasLauncherIcon = true
            )
            val exhausted = isLimitExhaustedTodayLocked(today, settings)
            val disposition = DailyLimitLogic.classifyAppBlockToggle(
                currentlyBlocked = currentlyBlocked,
                targetBlocked = blocked,
                limitExhaustedToday = exhausted
            )

            val base = existing ?: AppRuleEntity(packageName = packageName, appName = appName)
            if (disposition == RuleChangeDisposition.DEFER_UNTIL_TOMORROW) {
                val pendingRule = when (settings.ruleMode) {
                    RuleMode.BLACKLIST -> base.copy(
                        appName = appName,
                        pendingBlacklisted = false,
                        updatedAtEpochMs = now
                    )

                    RuleMode.WHITELIST -> base.copy(
                        appName = appName,
                        pendingWhitelisted = true,
                        updatedAtEpochMs = now
                    )
                }
                ruleDao.upsertRule(pendingRule)
                ruleDao.upsertSettings(settings.copy(deferredRuleEffectiveDate = today))
                RuleUpdateOutcome.DEFERRED_UNTIL_TOMORROW
            } else {
                val appliedRule = when (settings.ruleMode) {
                    RuleMode.BLACKLIST -> base.copy(
                        appName = appName,
                        blacklisted = blocked,
                        pendingBlacklisted = null,
                        updatedAtEpochMs = now
                    )

                    RuleMode.WHITELIST -> base.copy(
                        appName = appName,
                        whitelisted = !blocked,
                        pendingWhitelisted = null,
                        updatedAtEpochMs = now
                    )
                }
                ruleDao.upsertRule(appliedRule)
                val allRules = ruleDao.getAllRules()
                val cleanedSettings = clearDeferredDateIfNoPendingLocked(settings, allRules)
                if (cleanedSettings != settings) {
                    ruleDao.upsertSettings(cleanedSettings)
                }
                RuleUpdateOutcome.APPLIED_NOW
            }
        }
    }

    suspend fun evaluateForegroundAndRecordUsage(
        foregroundPackage: String?,
        foregroundHasLauncherIcon: Boolean,
        alwaysAllowedPackages: Set<String>,
        attributionDeltasMs: Map<String, Long>
    ): MonitorDecision = withContext(Dispatchers.IO) {
        val today = todayDate()
        rulesMutex.withLock {
            promotePendingRulesLocked(today)
        }
        val settings = ruleDao.getSettings() ?: AppSettingsEntity()
        val allRulesByPkg = ruleDao.getAllRules().associateBy { it.packageName }

        timerMutex.withLock {
            val currentTimer = stateDao.getTimerState() ?: TimerStateEntity()
            val nowEpoch = deviceClock.nowEpochMs()
            val nowElapsed = deviceClock.nowElapsedMs()
            val bootCount = deviceClock.bootCount()

            val focusEval = FocusSessionMath.evaluate(
                state = currentTimer,
                nowEpochMs = nowEpoch,
                nowElapsedMs = nowElapsed,
                currentBootCount = bootCount
            ).let { eval ->
                applyEvaluatedTransition(currentTimer, currentTimer, eval)
            }
            val latestTimer = stateDao.getTimerState() ?: currentTimer
            val emergencyStatus = EmergencyExitMath.evaluate(
                state = latestTimer,
                nowEpochMs = nowEpoch,
                nowElapsedMs = nowElapsed,
                currentBootCount = bootCount
            )

            var usage = stateDao.getDailyUsage(today) ?: DailyUsageEntity(date = today)
            val limitMs = SystemDConfig.dailyLimitThresholdMs(settings.dailyLimitMinutes, settings.demoMode)
            val canAttributeToDailyLimit = limitMs > 0L &&
                !usage.unlockedAnyway &&
                !emergencyStatus.isUnlocked &&
                (focusEval !is FocusEvaluation.Running || focusEval.snapshot.isOnBreak)

            if (canAttributeToDailyLimit && attributionDeltasMs.isNotEmpty()) {
                var addedBlockedMs = 0L
                val studyPkg = (focusEval as? FocusEvaluation.Running)?.snapshot?.allowedStudyAppPackage
                for ((pkg, deltaMs) in attributionDeltasMs) {
                    if (deltaMs <= 0L || pkg == studyPkg || alwaysAllowedPackages.contains(pkg)) continue
                    val blocked = RuleEngine.isAppBlocked(
                        packageName = pkg,
                        mode = settings.ruleMode,
                        rule = allRulesByPkg[pkg],
                        alwaysAllowedPackages = alwaysAllowedPackages,
                        hasLauncherIcon = true
                    )
                    if (blocked) {
                        addedBlockedMs += deltaMs
                    }
                }
                if (addedBlockedMs > 0L) {
                    usage = usage.copy(usedBlockedMs = usage.usedBlockedMs + addedBlockedMs)
                    stateDao.upsertDailyUsage(usage)
                }
            }

            DailyLimitLogic.decideMonitorAction(
                foregroundPackage = foregroundPackage,
                foregroundHasLauncherIcon = foregroundHasLauncherIcon,
                alwaysAllowedPackages = alwaysAllowedPackages,
                ruleMode = settings.ruleMode,
                ruleForPackage = foregroundPackage?.let { allRulesByPkg[it] },
                focusEval = focusEval,
                emergencyStatus = emergencyStatus,
                dailyLimitMinutes = settings.dailyLimitMinutes,
                demoMode = settings.demoMode,
                dailyUsage = usage
            )
        }
    }

    suspend fun triggerEmergencyExit(): EmergencyExitStatus = withContext(Dispatchers.IO) {
        timerMutex.withLock {
            val current = stateDao.getTimerState() ?: TimerStateEntity()
            val nowEpoch = deviceClock.nowEpochMs()
            val nowElapsed = deviceClock.nowElapsedMs()
            val bootCount = deviceClock.bootCount()
            val (nextState, incompleteLog) = EmergencyExitMath.activateEmergencyExit(
                state = current,
                nowEpochMs = nowEpoch,
                nowElapsedMs = nowElapsed,
                currentBootCount = bootCount
            )
            if (nextState != current) {
                stateDao.upsertTimerState(nextState)
            }
            if (incompleteLog != null) {
                stateDao.insertSessionLog(incompleteLog)
            }
            EmergencyExitMath.evaluate(nextState, nowEpoch, nowElapsed, bootCount)
        }
    }

    suspend fun unlockDailyLimitAnyway() = withContext(Dispatchers.IO) {
        timerMutex.withLock {
            val today = todayDate()
            val current = stateDao.getDailyUsage(today) ?: DailyUsageEntity(date = today)
            if (!current.unlockedAnyway) {
                stateDao.upsertDailyUsage(current.copy(unlockedAnyway = true))
            }
        }
    }

    private suspend fun promotePendingRulesLocked(today: String): Boolean {
        val settings = ruleDao.getSettings() ?: AppSettingsEntity()
        val allRules = ruleDao.getAllRules()
        val rollover = DailyLimitLogic.applyPendingRulesForNewDay(
            settings = settings,
            allRules = allRules,
            todayDate = today
        )
        if (!rollover.didPromote) return false
        ruleDao.upsertSettings(rollover.settings)
        if (rollover.rulesToUpdate.isNotEmpty()) {
            ruleDao.upsertRules(rollover.rulesToUpdate)
        }
        return true
    }

    private suspend fun isLimitExhaustedTodayLocked(
        today: String,
        settings: AppSettingsEntity
    ): Boolean {
        val usage = stateDao.getDailyUsage(today)
        return DailyLimitLogic.isLimitExhausted(
            dailyUsage = usage,
            dailyLimitMinutes = settings.dailyLimitMinutes,
            demoMode = settings.demoMode
        )
    }

    private fun clearDeferredDateIfNoPendingLocked(
        settings: AppSettingsEntity,
        allRules: List<AppRuleEntity>
    ): AppSettingsEntity {
        val stillHasPending = settings.pendingRuleModeName != null ||
            settings.pendingDailyLimitMinutes != null ||
            allRules.any { it.pendingBlacklisted != null || it.pendingWhitelisted != null }
        return if (stillHasPending) settings else settings.copy(deferredRuleEffectiveDate = null)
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
