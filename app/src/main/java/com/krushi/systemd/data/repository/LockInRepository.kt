package com.krushi.systemd.data.repository

import android.os.SystemClock
import com.krushi.systemd.apps.AlwaysAllowedApps
import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.data.local.LockInDatabase
import com.krushi.systemd.data.local.entity.AppRuleEntity
import com.krushi.systemd.data.local.entity.AppSettingsEntity
import com.krushi.systemd.data.local.entity.DailyUsageEntity
import com.krushi.systemd.data.local.entity.FocusSessionLogEntity
import com.krushi.systemd.data.local.entity.ParentAlertLogEntity
import com.krushi.systemd.data.local.entity.ProofRecordEntity
import com.krushi.systemd.data.local.entity.TaskEntity
import com.krushi.systemd.data.local.entity.TimerStateEntity
import com.krushi.systemd.data.model.DailyLimitLogic
import com.krushi.systemd.data.model.MonitorDecision
import com.krushi.systemd.data.model.OvertimeLogic
import com.krushi.systemd.data.model.RuleChangeDisposition
import com.krushi.systemd.data.model.RuleEngine
import com.krushi.systemd.data.model.RuleMode
import com.krushi.systemd.data.model.RuleUpdateOutcome
import com.krushi.systemd.data.model.SmsRecipientResult
import com.krushi.systemd.monitor.ForegroundEntryEvent
import com.krushi.systemd.proof.ExistingProofFingerprints
import com.krushi.systemd.proof.ProofVerificationResult
import com.krushi.systemd.sms.ParentSmsSender
import com.krushi.systemd.timer.DeviceClock
import com.krushi.systemd.timer.EmergencyExitMath
import com.krushi.systemd.timer.EmergencyExitStatus
import com.krushi.systemd.timer.FocusEvaluation
import com.krushi.systemd.timer.FocusSessionMath
import com.krushi.systemd.timer.FocusTimerSnapshot
import com.krushi.systemd.timer.PauseLimitExhaustedEvent
import com.krushi.systemd.timer.PauseWarningEvent
import com.krushi.systemd.timer.ProofButtonState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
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

data class SmsDispatchRequest(
    val phoneNumber: String,
    val message: String,
    val preferredSubscriptionId: Int,
    val isDemo: Boolean,
    val smsKind: String = ParentSmsSender.SMS_KIND_OVERTIME
)

data class ProofSubmissionOutcome(
    val endedSessionEarly: Boolean,
    val verifiedAtEpochMs: Long,
    val recordId: Long
)

data class ForegroundPollEvaluation(
    val decision: MonitorDecision,
    val triggeredEntryPackage: String?,
    val triggeredEntryClassName: String?,
    val triggeredEntryTimestampMs: Long,
    val focusSnapshot: FocusTimerSnapshot?,
    val emergencyStatus: EmergencyExitStatus,
    val pauseWarningEvent: PauseWarningEvent? = null,
    val pauseExhaustedEvent: PauseLimitExhaustedEvent? = null
)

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

    private var pendingRealOvertimeDate: String? = null
    private var pendingRealOvertimeMs: Long = 0L
    private var pendingDemoOvertimeMs: Long = 0L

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
        combine(
            stateDao.observeDailyUsage(date),
            observeSettings(),
            observeTimerState()
        ) { realUsage, settings, timer ->
            if (SystemDConfig.effectiveDemoMode(settings.demoMode)) {
                DailyUsageEntity(
                    date = date,
                    usedBlockedMs = timer.demoUsedBlockedMs,
                    overtimeMs = timer.demoOvertimeMs,
                    unlockedAnyway = timer.demoUnlockedAnyway,
                    smsSent = timer.demoSmsSent
                )
            } else {
                realUsage ?: DailyUsageEntity(date = date)
            }
        }

    fun observeLatestSessionLog(): Flow<FocusSessionLogEntity?> =
        stateDao.observeSessionLogs().map { it.firstOrNull() }

    fun observeProofRecords(): Flow<List<ProofRecordEntity>> =
        stateDao.observeProofRecords()

    suspend fun getExistingProofFingerprints(): ExistingProofFingerprints = withContext(Dispatchers.IO) {
        ExistingProofFingerprints(
            sha256Set = stateDao.getAllProofSha256s().toSet(),
            photoHashes = stateDao.getAllPhotoPerceptualHashes()
        )
    }

    suspend fun submitAcceptedProof(
        accepted: ProofVerificationResult.Accepted
    ): ProofSubmissionOutcome = withContext(Dispatchers.IO) {
        timerMutex.withLock {
            val nowEpoch = deviceClock.nowEpochMs()
            val nowElapsed = deviceClock.nowElapsedMs()
            val bootCount = deviceClock.bootCount()

            val recordId = stateDao.insertProofRecord(
                ProofRecordEntity(
                    taskId = accepted.taskId,
                    taskTitle = accepted.taskTitle,
                    sha256 = accepted.sha256,
                    perceptualHash = accepted.perceptualHash,
                    sourceType = accepted.sourceType,
                    verifiedAtEpochMs = nowEpoch
                )
            )

            val currentTimer = stateDao.getTimerState() ?: TimerStateEntity()
            val eval = FocusSessionMath.evaluate(
                state = currentTimer,
                nowEpochMs = nowEpoch,
                nowElapsedMs = nowElapsed,
                currentBootCount = bootCount
            )
            var endedEarly = false

            if (eval is FocusEvaluation.Running) {
                val snap = eval.snapshot
                val activeState = eval.normalizedState ?: currentTimer
                if (snap.isStrictMode && snap.proofButtonState is ProofButtonState.UploadReady) {
                    val cleared = FocusSessionMath.clearSessionState(activeState).copy(
                        lastCompletedScheduledEpochMs = nowEpoch,
                        lastCompletedActualEpochMs = nowEpoch
                    )
                    stateDao.upsertTimerState(cleared)
                    val logDate = Instant.ofEpochMilli(nowEpoch)
                        .atZone(ZoneId.systemDefault())
                        .toLocalDate()
                        .toString()
                    stateDao.insertSessionLog(
                        FocusSessionLogEntity(
                            date = logDate,
                            startedAtEpochMs = activeState.sessionStartEpochMs,
                            endedAtEpochMs = nowEpoch,
                            focusedDurationMs = snap.focusedElapsedMs,
                            completed = true,
                            endedByProof = true,
                            endedByEmergencyExit = false
                        )
                    )
                    endedEarly = true
                }
            }

            ProofSubmissionOutcome(
                endedSessionEarly = endedEarly,
                verifiedAtEpochMs = nowEpoch,
                recordId = recordId
            )
        }
    }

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
            val current = ruleDao.getSettings()
            if (current == null) {
                ruleDao.upsertSettings(AppSettingsEntity())
            } else if (!SystemDConfig.isDemoBuildEnabled && current.demoMode) {
                ruleDao.upsertSettings(current.copy(demoMode = false))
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
        val effectiveEnabled = SystemDConfig.effectiveDemoMode(enabled)
        rulesMutex.withLock {
            val current = ruleDao.getSettings() ?: AppSettingsEntity()
            val updated = if (effectiveEnabled) {
                current.copy(
                    demoMode = true,
                    demoLastSmsStatus = OvertimeLogic.SMS_STATUS_NONE,
                    demoLastSmsStatusDetail = "",
                    demoLastSmsStatusEpochMs = 0L,
                    demoPauseSmsStatus = OvertimeLogic.SMS_STATUS_NONE,
                    demoPauseSmsStatusDetail = "",
                    demoPauseSmsStatusEpochMs = 0L
                )
            } else {
                current.copy(demoMode = false)
            }
            ruleDao.upsertSettings(updated)
        }
        if (effectiveEnabled) {
            timerMutex.withLock {
                pendingDemoOvertimeMs = 0L
                val timer = stateDao.getTimerState() ?: TimerStateEntity()
                stateDao.upsertTimerState(
                    timer.copy(
                        demoUsedBlockedMs = 0L,
                        demoOvertimeMs = 0L,
                        demoUnlockedAnyway = false,
                        demoSmsSent = false,
                        demoLastSmsEpochMs = 0L,
                        demoLastPauseSmsEpochMs = 0L
                    )
                )
            }
        }
    }

    suspend fun saveParentAlertSettings(
        studentName: String,
        parentPhone: String,
        demoPhone: String,
        parentAlertsEnabled: Boolean,
        parentSmsSubscriptionId: Int
    ): RuleUpdateOutcome = withContext(Dispatchers.IO) {
        rulesMutex.withLock {
            if (isSessionLocked()) return@withLock RuleUpdateOutcome.BLOCKED_BY_SESSION
            val current = ruleDao.getSettings() ?: AppSettingsEntity()
            ruleDao.upsertSettings(
                current.copy(
                    studentName = studentName.trim(),
                    parentPhone = parentPhone.trim(),
                    demoPhone = if (SystemDConfig.isDemoBuildEnabled) demoPhone.trim() else current.demoPhone,
                    parentAlertsEnabled = parentAlertsEnabled,
                    parentSmsSubscriptionId = parentSmsSubscriptionId,
                    // Clear stale failure banners after editing alert settings.
                    lastSmsStatus = if (current.lastSmsStatus == OvertimeLogic.SMS_STATUS_FAILED) OvertimeLogic.SMS_STATUS_NONE else current.lastSmsStatus,
                    lastSmsStatusDetail = if (current.lastSmsStatus == OvertimeLogic.SMS_STATUS_FAILED) "" else current.lastSmsStatusDetail,
                    demoLastSmsStatus = if (current.demoLastSmsStatus == OvertimeLogic.SMS_STATUS_FAILED) OvertimeLogic.SMS_STATUS_NONE else current.demoLastSmsStatus,
                    demoLastSmsStatusDetail = if (current.demoLastSmsStatus == OvertimeLogic.SMS_STATUS_FAILED) "" else current.demoLastSmsStatusDetail,
                    pauseSmsStatus = if (current.pauseSmsStatus == OvertimeLogic.SMS_STATUS_FAILED) OvertimeLogic.SMS_STATUS_NONE else current.pauseSmsStatus,
                    pauseSmsStatusDetail = if (current.pauseSmsStatus == OvertimeLogic.SMS_STATUS_FAILED) "" else current.pauseSmsStatusDetail,
                    demoPauseSmsStatus = if (current.demoPauseSmsStatus == OvertimeLogic.SMS_STATUS_FAILED) OvertimeLogic.SMS_STATUS_NONE else current.demoPauseSmsStatus,
                    demoPauseSmsStatusDetail = if (current.demoPauseSmsStatus == OvertimeLogic.SMS_STATUS_FAILED) "" else current.demoPauseSmsStatusDetail
                )
            )
            RuleUpdateOutcome.APPLIED_NOW
        }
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
    ): MonitorDecision = evaluateForegroundPoll(
        foregroundPackage = foregroundPackage,
        foregroundClassName = null,
        foregroundHasLauncherIcon = foregroundHasLauncherIcon,
        alwaysAllowedPackages = alwaysAllowedPackages,
        attributionDeltasMs = attributionDeltasMs,
        newlyResumedEntries = emptyList(),
        entryHasLauncherIcon = { false }
    ).decision

    suspend fun evaluateForegroundPoll(
        foregroundPackage: String?,
        foregroundClassName: String?,
        foregroundHasLauncherIcon: Boolean,
        alwaysAllowedPackages: Set<String>,
        attributionDeltasMs: Map<String, Long>,
        newlyResumedEntries: List<ForegroundEntryEvent>,
        entryHasLauncherIcon: (String) -> Boolean
    ): ForegroundPollEvaluation = withContext(Dispatchers.IO) {
        val today = todayDate()
        rulesMutex.withLock {
            promotePendingRulesLocked(today)
        }
        val settings = ruleDao.getSettings() ?: AppSettingsEntity()
        val effectiveDemo = SystemDConfig.effectiveDemoMode(settings.demoMode)
        val allRulesByPkg = ruleDao.getAllRules().associateBy { it.packageName }

        timerMutex.withLock {
            val currentTimer = stateDao.getTimerState() ?: TimerStateEntity()
            val nowEpoch = deviceClock.nowEpochMs()
            val nowElapsed = deviceClock.nowElapsedMs()
            val bootCount = deviceClock.bootCount()

            val rawEval = FocusSessionMath.evaluate(
                state = currentTimer,
                nowEpochMs = nowEpoch,
                nowElapsedMs = nowElapsed,
                currentBootCount = bootCount
            )
            val warningEvent = (rawEval as? FocusEvaluation.Running)?.justEnteredPauseWarning
            val exhaustEvent = (rawEval as? FocusEvaluation.Running)?.justExhaustedPauseLimit
            val focusEval = applyEvaluatedTransition(currentTimer, currentTimer, rawEval)

            var latestTimer = stateDao.getTimerState() ?: currentTimer
            val emergencyStatus = EmergencyExitMath.evaluate(
                state = latestTimer,
                nowEpochMs = nowEpoch,
                nowElapsedMs = nowElapsed,
                currentBootCount = bootCount
            )

            var usage = stateDao.getDailyUsage(today) ?: DailyUsageEntity(date = today)
            if (pendingRealOvertimeDate != null && pendingRealOvertimeDate != today) {
                pendingRealOvertimeMs = 0L
                pendingRealOvertimeDate = today
            }

            val limitMs = SystemDConfig.dailyLimitThresholdMs(settings.dailyLimitMinutes, effectiveDemo)
            val studyPkg = (focusEval as? FocusEvaluation.Running)?.snapshot?.allowedStudyAppPackage
            val notLockedInFocus = focusEval !is FocusEvaluation.Running || focusEval.snapshot.isOnBreak
            val eligibleForBlockedAttribution = limitMs > 0L && !emergencyStatus.isUnlocked && notLockedInFocus

            val addedBlockedMs = if (eligibleForBlockedAttribution && attributionDeltasMs.isNotEmpty()) {
                var sum = 0L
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
                        sum += deltaMs
                    }
                }
                sum
            } else {
                0L
            }

            if (effectiveDemo) {
                if (addedBlockedMs > 0L) {
                    if (latestTimer.demoUsedBlockedMs < limitMs && !latestTimer.demoUnlockedAnyway) {
                        val nextUsed = (latestTimer.demoUsedBlockedMs + addedBlockedMs).coerceAtMost(limitMs)
                        latestTimer = latestTimer.copy(demoUsedBlockedMs = nextUsed)
                        stateDao.upsertTimerState(latestTimer)
                    } else if (latestTimer.demoUnlockedAnyway) {
                        val before = latestTimer.demoOvertimeMs + pendingDemoOvertimeMs
                        pendingDemoOvertimeMs += addedBlockedMs
                        val after = latestTimer.demoOvertimeMs + pendingDemoOvertimeMs
                        if (shouldFlushOvertime(pendingDemoOvertimeMs, before, after, effectiveDemo)) {
                            latestTimer = latestTimer.copy(demoOvertimeMs = after)
                            pendingDemoOvertimeMs = 0L
                            stateDao.upsertTimerState(latestTimer)
                        }
                    }
                } else if (pendingDemoOvertimeMs > 0L) {
                    latestTimer = latestTimer.copy(demoOvertimeMs = latestTimer.demoOvertimeMs + pendingDemoOvertimeMs)
                    pendingDemoOvertimeMs = 0L
                    stateDao.upsertTimerState(latestTimer)
                }
            } else {
                if (addedBlockedMs > 0L) {
                    if (usage.usedBlockedMs < limitMs && !usage.unlockedAnyway) {
                        val nextUsed = (usage.usedBlockedMs + addedBlockedMs).coerceAtMost(limitMs)
                        usage = usage.copy(usedBlockedMs = nextUsed)
                        stateDao.upsertDailyUsage(usage)
                    } else if (usage.unlockedAnyway) {
                        pendingRealOvertimeDate = today
                        val before = usage.overtimeMs + pendingRealOvertimeMs
                        pendingRealOvertimeMs += addedBlockedMs
                        val after = usage.overtimeMs + pendingRealOvertimeMs
                        if (shouldFlushOvertime(pendingRealOvertimeMs, before, after, effectiveDemo)) {
                            usage = usage.copy(overtimeMs = after)
                            pendingRealOvertimeMs = 0L
                            stateDao.upsertDailyUsage(usage)
                        }
                    }
                } else if (pendingRealOvertimeMs > 0L) {
                    usage = usage.copy(overtimeMs = usage.overtimeMs + pendingRealOvertimeMs)
                    pendingRealOvertimeMs = 0L
                    stateDao.upsertDailyUsage(usage)
                }
            }

            val effectiveUsedMs = if (effectiveDemo) latestTimer.demoUsedBlockedMs else usage.usedBlockedMs
            val effectiveOvertimeMs = if (effectiveDemo) {
                latestTimer.demoOvertimeMs + pendingDemoOvertimeMs
            } else {
                usage.overtimeMs + pendingRealOvertimeMs
            }
            val effectiveUnlockedAnyway = if (effectiveDemo) latestTimer.demoUnlockedAnyway else usage.unlockedAnyway
            val effectiveSmsSent = if (effectiveDemo) latestTimer.demoSmsSent else usage.smsSent
            val effectiveLastSmsEpochMs = if (effectiveDemo) latestTimer.demoLastSmsEpochMs else latestTimer.lastSmsEpochMs

            fun decideFor(pkg: String?, hasLauncher: Boolean): MonitorDecision =
                DailyLimitLogic.decideMonitorAction(
                    foregroundPackage = pkg,
                    foregroundHasLauncherIcon = hasLauncher,
                    alwaysAllowedPackages = alwaysAllowedPackages,
                    ruleMode = settings.ruleMode,
                    ruleForPackage = pkg?.let { allRulesByPkg[it] },
                    focusEval = focusEval,
                    emergencyStatus = emergencyStatus,
                    settings = settings,
                    effectiveDemoMode = effectiveDemo,
                    usedBlockedMs = effectiveUsedMs,
                    overtimeMs = effectiveOvertimeMs,
                    unlockedAnyway = effectiveUnlockedAnyway,
                    smsSentInCycle = effectiveSmsSent,
                    lastSmsEpochMs = effectiveLastSmsEpochMs,
                    nowEpochMs = nowEpoch
                )

            val primaryDecision = if (AlwaysAllowedApps.isProtectedActivity(foregroundClassName)) {
                MonitorDecision.AllowUnmonitored
            } else {
                decideFor(foregroundPackage, foregroundHasLauncherIcon)
            }

            var resolvedDecision = primaryDecision
            var entryPkg: String? = null
            var entryClass: String? = null
            var entryTs = 0L

            for (entry in newlyResumedEntries.asReversed()) {
                if (AlwaysAllowedApps.isProtectedActivity(entry.className)) continue
                val d = decideFor(entry.packageName, entryHasLauncherIcon(entry.packageName))
                if (d is MonitorDecision.ShowFocusLock || d is MonitorDecision.ShowLimitReached) {
                    entryPkg = entry.packageName
                    entryClass = entry.className
                    entryTs = entry.timestampMs
                    if (resolvedDecision is MonitorDecision.AllowUnmonitored ||
                        resolvedDecision is MonitorDecision.AllowCountingDailyUsage
                    ) {
                        resolvedDecision = d
                    }
                    break
                }
            }

            ForegroundPollEvaluation(
                decision = resolvedDecision,
                triggeredEntryPackage = entryPkg,
                triggeredEntryClassName = entryClass,
                triggeredEntryTimestampMs = entryTs,
                focusSnapshot = (focusEval as? FocusEvaluation.Running)?.snapshot,
                emergencyStatus = emergencyStatus,
                pauseWarningEvent = warningEvent,
                pauseExhaustedEvent = exhaustEvent
            )
        }
    }

    /**
     * Reconciles today's blocked-app usage with Android's system UsageEvents since midnight
     * so prior daytime usage (before opening LockIn or enabling a limit) counts toward daily limits.
     */
    suspend fun reconcileDailyUsageWithSystemStats(
        computeSystemTodayBlockedMs: (
            ruleMode: RuleMode,
            rulesByPackage: Map<String, AppRuleEntity>
        ) -> Long?
    ) = withContext(Dispatchers.IO) {
        val today = todayDate()
        rulesMutex.withLock {
            promotePendingRulesLocked(today)
        }
        val settings = ruleDao.getSettings() ?: AppSettingsEntity()
        val effectiveDemo = SystemDConfig.effectiveDemoMode(settings.demoMode)
        if (effectiveDemo) return@withContext
        val limitMs = SystemDConfig.dailyLimitThresholdMs(settings.dailyLimitMinutes, demoMode = false)
        if (limitMs <= 0L) return@withContext

        val rulesByPkg = ruleDao.getAllRules().associateBy { it.packageName }
        val systemMs = computeSystemTodayBlockedMs(settings.ruleMode, rulesByPkg) ?: return@withContext
        if (systemMs <= 0L) return@withContext

        timerMutex.withLock {
            val nowEpoch = deviceClock.nowEpochMs()
            val nowElapsed = deviceClock.nowElapsedMs()
            val bootCount = deviceClock.bootCount()
            val timer = stateDao.getTimerState() ?: TimerStateEntity()
            val emergencyStatus = EmergencyExitMath.evaluate(
                state = timer,
                nowEpochMs = nowEpoch,
                nowElapsedMs = nowElapsed,
                currentBootCount = bootCount
            )
            if (emergencyStatus.isUnlocked) return@withLock

            val usage = stateDao.getDailyUsage(today) ?: DailyUsageEntity(date = today)
            if (usage.unlockedAnyway || usage.usedBlockedMs >= limitMs) return@withLock

            val nextUsedMs = maxOf(usage.usedBlockedMs, systemMs).coerceAtMost(limitMs)
            if (nextUsedMs > usage.usedBlockedMs) {
                stateDao.upsertDailyUsage(usage.copy(usedBlockedMs = nextUsedMs))
            }
        }
    }

    suspend fun flushPendingOvertime() = withContext(Dispatchers.IO) {
        timerMutex.withLock {
            if (pendingDemoOvertimeMs > 0L) {
                val timer = stateDao.getTimerState() ?: TimerStateEntity()
                stateDao.upsertTimerState(timer.copy(demoOvertimeMs = timer.demoOvertimeMs + pendingDemoOvertimeMs))
                pendingDemoOvertimeMs = 0L
            }
            if (pendingRealOvertimeMs > 0L) {
                val today = pendingRealOvertimeDate ?: todayDate()
                val usage = stateDao.getDailyUsage(today) ?: DailyUsageEntity(date = today)
                stateDao.upsertDailyUsage(usage.copy(overtimeMs = usage.overtimeMs + pendingRealOvertimeMs))
                pendingRealOvertimeMs = 0L
            }
        }
    }

    private fun shouldFlushOvertime(
        pendingDeltaMs: Long,
        beforeTotalMs: Long,
        afterTotalMs: Long,
        effectiveDemo: Boolean
    ): Boolean {
        if (pendingDeltaMs >= SystemDConfig.OVERTIME_SAVE_INTERVAL_MS) return true
        val warnAt = SystemDConfig.overtimeWarningThresholdMs(effectiveDemo)
        val smsAt = SystemDConfig.parentSmsThresholdMs(effectiveDemo)
        return (beforeTotalMs < warnAt && afterTotalMs >= warnAt) ||
            (beforeTotalMs < smsAt && afterTotalMs >= smsAt)
    }

    suspend fun tryAcquireSmsDispatch(): SmsDispatchRequest? =
        tryAcquireSmsDispatchForKind(ParentSmsSender.SMS_KIND_OVERTIME, pauseLimitMinutes = 0)

    suspend fun tryAcquirePauseSmsDispatch(pauseLimitMinutes: Int): SmsDispatchRequest? =
        tryAcquireSmsDispatchForKind(ParentSmsSender.SMS_KIND_PAUSE, pauseLimitMinutes = pauseLimitMinutes)

    private suspend fun tryAcquireSmsDispatchForKind(
        smsKind: String,
        pauseLimitMinutes: Int
    ): SmsDispatchRequest? = withContext(Dispatchers.IO) {
        val now = deviceClock.nowEpochMs()
        rulesMutex.withLock {
            timerMutex.withLock {
                val settings = ruleDao.getSettings() ?: AppSettingsEntity()
                val effectiveDemo = SystemDConfig.effectiveDemoMode(settings.demoMode)
                val timer = stateDao.getTimerState() ?: TimerStateEntity()
                val today = todayDate()
                val usage = stateDao.getDailyUsage(today) ?: DailyUsageEntity(date = today)

                val isPause = smsKind == ParentSmsSender.SMS_KIND_PAUSE
                val eligible = if (isPause) {
                    val lastPause = if (effectiveDemo) timer.demoLastPauseSmsEpochMs else timer.lastPauseSmsEpochMs
                    OvertimeLogic.canDispatchPauseSms(
                        settings = settings,
                        effectiveDemoMode = effectiveDemo,
                        lastPauseSmsEpochMs = lastPause,
                        nowEpochMs = now
                    )
                } else {
                    val overtimeMs = if (effectiveDemo) {
                        timer.demoOvertimeMs + pendingDemoOvertimeMs
                    } else {
                        usage.overtimeMs + pendingRealOvertimeMs
                    }
                    val smsSent = if (effectiveDemo) timer.demoSmsSent else usage.smsSent
                    val lastSmsEpoch = if (effectiveDemo) timer.demoLastSmsEpochMs else timer.lastSmsEpochMs
                    OvertimeLogic.canDispatchSms(
                        settings = settings,
                        effectiveDemoMode = effectiveDemo,
                        overtimeMs = overtimeMs,
                        smsSentInCycle = smsSent,
                        lastSmsEpochMs = lastSmsEpoch,
                        nowEpochMs = now
                    )
                }
                if (!eligible) return@withLock null

                val status = when {
                    isPause && effectiveDemo -> settings.demoPauseSmsStatus
                    isPause -> settings.pauseSmsStatus
                    effectiveDemo -> settings.demoLastSmsStatus
                    else -> settings.lastSmsStatus
                }
                val statusAt = when {
                    isPause && effectiveDemo -> settings.demoPauseSmsStatusEpochMs
                    isPause -> settings.pauseSmsStatusEpochMs
                    effectiveDemo -> settings.demoLastSmsStatusEpochMs
                    else -> settings.lastSmsStatusEpochMs
                }

                if (status == OvertimeLogic.SMS_STATUS_SENDING &&
                    (now - statusAt) < SystemDConfig.SMS_SENDING_TIMEOUT_MS
                ) {
                    return@withLock null
                }
                if (status == OvertimeLogic.SMS_STATUS_FAILED &&
                    (now - statusAt) < SystemDConfig.SMS_RETRY_COOLDOWN_MS
                ) {
                    return@withLock null
                }

                val recipient = OvertimeLogic.resolveSmsRecipient(settings, effectiveDemo) as? SmsRecipientResult.Valid
                    ?: return@withLock null

                val updatedSettings = updateSmsStatusFields(
                    settings = settings,
                    isDemo = effectiveDemo,
                    smsKind = smsKind,
                    status = OvertimeLogic.SMS_STATUS_SENDING,
                    detail = "Sending parent alert...",
                    atEpochMs = now
                )
                ruleDao.upsertSettings(updatedSettings)

                val message = if (isPause) {
                    OvertimeLogic.formatPauseAlertMessage(settings.studentName, pauseLimitMinutes)
                } else {
                    OvertimeLogic.formatAlertMessage(settings.studentName)
                }

                SmsDispatchRequest(
                    phoneNumber = recipient.phoneNumber,
                    message = message,
                    preferredSubscriptionId = settings.parentSmsSubscriptionId,
                    isDemo = effectiveDemo,
                    smsKind = smsKind
                )
            }
        }
    }

    suspend fun recordSmsSendConfirmed(
        isDemo: Boolean,
        confirmedEpochMs: Long,
        smsKind: String = ParentSmsSender.SMS_KIND_OVERTIME
    ) = withContext(Dispatchers.IO) {
        rulesMutex.withLock {
            timerMutex.withLock {
                val settings = ruleDao.getSettings() ?: AppSettingsEntity()
                val timer = stateDao.getTimerState() ?: TimerStateEntity()
                if (smsKind == ParentSmsSender.SMS_KIND_PAUSE) {
                    stateDao.upsertTimerState(
                        if (isDemo) {
                            timer.copy(demoLastPauseSmsEpochMs = confirmedEpochMs)
                        } else {
                            timer.copy(lastPauseSmsEpochMs = confirmedEpochMs)
                        }
                    )
                } else if (isDemo) {
                    val flushedOvertime = timer.demoOvertimeMs + pendingDemoOvertimeMs
                    pendingDemoOvertimeMs = 0L
                    stateDao.upsertTimerState(
                        timer.copy(
                            demoOvertimeMs = flushedOvertime,
                            demoSmsSent = true,
                            demoLastSmsEpochMs = confirmedEpochMs
                        )
                    )
                } else {
                    val today = todayDate()
                    val usage = stateDao.getDailyUsage(today) ?: DailyUsageEntity(date = today)
                    val flushedOvertime = usage.overtimeMs + pendingRealOvertimeMs
                    pendingRealOvertimeMs = 0L
                    stateDao.upsertDailyUsage(
                        usage.copy(
                            overtimeMs = flushedOvertime,
                            smsSent = true
                        )
                    )
                    stateDao.upsertTimerState(timer.copy(lastSmsEpochMs = confirmedEpochMs))
                }
                ruleDao.upsertSettings(
                    updateSmsStatusFields(
                        settings = settings,
                        isDemo = isDemo,
                        smsKind = smsKind,
                        status = OvertimeLogic.SMS_STATUS_SENT,
                        detail = "SMS confirmed sent",
                        atEpochMs = confirmedEpochMs
                    )
                )
                if (!isDemo) {
                    stateDao.insertParentAlertLog(
                        ParentAlertLogEntity(
                            date = todayDate(),
                            smsKind = smsKind,
                            sentAtEpochMs = confirmedEpochMs
                        )
                    )
                }
            }
        }
    }

    suspend fun recordSmsSendFailed(
        isDemo: Boolean,
        reason: String,
        atEpochMs: Long,
        smsKind: String = ParentSmsSender.SMS_KIND_OVERTIME
    ) = withContext(Dispatchers.IO) {
        rulesMutex.withLock {
            val settings = ruleDao.getSettings() ?: AppSettingsEntity()
            val cleanReason = reason.trim().ifEmpty { "Unknown carrier error" }
            ruleDao.upsertSettings(
                updateSmsStatusFields(
                    settings = settings,
                    isDemo = isDemo,
                    smsKind = smsKind,
                    status = OvertimeLogic.SMS_STATUS_FAILED,
                    detail = cleanReason,
                    atEpochMs = atEpochMs
                )
            )
        }
    }

    private fun updateSmsStatusFields(
        settings: AppSettingsEntity,
        isDemo: Boolean,
        smsKind: String,
        status: String,
        detail: String,
        atEpochMs: Long
    ): AppSettingsEntity = when {
        smsKind == ParentSmsSender.SMS_KIND_PAUSE && isDemo -> settings.copy(
            demoPauseSmsStatus = status,
            demoPauseSmsStatusDetail = detail,
            demoPauseSmsStatusEpochMs = atEpochMs
        )
        smsKind == ParentSmsSender.SMS_KIND_PAUSE -> settings.copy(
            pauseSmsStatus = status,
            pauseSmsStatusDetail = detail,
            pauseSmsStatusEpochMs = atEpochMs
        )
        isDemo -> settings.copy(
            demoLastSmsStatus = status,
            demoLastSmsStatusDetail = detail,
            demoLastSmsStatusEpochMs = atEpochMs
        )
        else -> settings.copy(
            lastSmsStatus = status,
            lastSmsStatusDetail = detail,
            lastSmsStatusEpochMs = atEpochMs
        )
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
        val effectiveDemo = SystemDConfig.effectiveDemoMode((ruleDao.getSettings() ?: AppSettingsEntity()).demoMode)
        timerMutex.withLock {
            if (effectiveDemo) {
                val timer = stateDao.getTimerState() ?: TimerStateEntity()
                if (!timer.demoUnlockedAnyway) {
                    stateDao.upsertTimerState(timer.copy(demoUnlockedAnyway = true))
                }
            } else {
                val today = todayDate()
                val current = stateDao.getDailyUsage(today) ?: DailyUsageEntity(date = today)
                if (!current.unlockedAnyway) {
                    stateDao.upsertDailyUsage(current.copy(unlockedAnyway = true))
                }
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
        val effectiveDemo = SystemDConfig.effectiveDemoMode(settings.demoMode)
        val usedBlockedMs = if (effectiveDemo) {
            stateDao.getTimerState()?.demoUsedBlockedMs ?: 0L
        } else {
            stateDao.getDailyUsage(today)?.usedBlockedMs ?: 0L
        }
        return DailyLimitLogic.isLimitExhausted(
            usedBlockedMs = usedBlockedMs,
            dailyLimitMinutes = settings.dailyLimitMinutes,
            demoMode = effectiveDemo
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
        isStrictMode: Boolean = false,
        pauseLimitMinutes: Int = SystemDConfig.DEFAULT_PAUSE_LIMIT_MINUTES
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
                demoMode = SystemDConfig.effectiveDemoMode(settings.demoMode),
                nowEpochMs = deviceClock.nowEpochMs(),
                nowElapsedMs = deviceClock.nowElapsedMs(),
                currentBootCount = deviceClock.bootCount(),
                isStrictMode = isStrictMode,
                pauseLimitMinutes = pauseLimitMinutes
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
                var stateToPersist = eval.normalizedState ?: candidateState
                val exhaustEvent = eval.justExhaustedPauseLimit
                if (exhaustEvent != null && !stateToPersist.pauseExhaustedLogged) {
                    stateToPersist = stateToPersist.copy(pauseExhaustedLogged = true)
                    val logDate = Instant.ofEpochMilli(exhaustEvent.scheduledExpiredEpochMs)
                        .atZone(ZoneId.systemDefault())
                        .toLocalDate()
                        .toString()
                    stateDao.insertSessionLog(
                        FocusSessionLogEntity(
                            date = logDate,
                            startedAtEpochMs = exhaustEvent.startedAtEpochMs,
                            endedAtEpochMs = exhaustEvent.scheduledExpiredEpochMs,
                            focusedDurationMs = exhaustEvent.focusedDurationMs,
                            completed = false,
                            endedByProof = false,
                            endedByEmergencyExit = false
                        )
                    )
                }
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

    fun observeWeeklyStatsSummary(
        startDate: String,
        startEpochMs: Long
    ): Flow<WeeklyStatsSummary> = combine<Any, WeeklyStatsSummary>(
        stateDao.observeFocusDurationSince(startDate),
        stateDao.observeCompletedSessionCountSince(startDate),
        taskDao.observeTasksDoneSince(startDate),
        taskDao.observeOpenPendingTaskCount(),
        stateDao.observeProofCountSince(startEpochMs),
        stateDao.observeParentAlertCountSince(startDate)
    ) { values ->
        val focusMs = values[0] as Long
        val completedSessions = values[1] as Int
        val tasksDone = values[2] as Int
        val openPending = values[3] as Int
        val proofsAccepted = values[4] as Int
        val parentAlertsSent = values[5] as Int
        WeeklyStatsSummary(
            focusTimeMs = focusMs,
            completedSessions = completedSessions,
            tasksDone = tasksDone,
            tasksTotal = tasksDone + openPending,
            proofsAccepted = proofsAccepted,
            parentAlertsSent = parentAlertsSent
        )
    }
}

data class WeeklyStatsSummary(
    val focusTimeMs: Long = 0L,
    val completedSessions: Int = 0,
    val tasksDone: Int = 0,
    val tasksTotal: Int = 0,
    val proofsAccepted: Int = 0,
    val parentAlertsSent: Int = 0
)
