package com.krushi.systemd.data.repository

import com.krushi.systemd.data.local.LockInDatabase
import com.krushi.systemd.data.local.entity.AppRuleEntity
import com.krushi.systemd.data.local.entity.AppSettingsEntity
import com.krushi.systemd.data.local.entity.TaskEntity
import com.krushi.systemd.data.local.entity.TimerStateEntity
import com.krushi.systemd.data.model.RuleEngine
import com.krushi.systemd.data.model.RuleMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.LocalDate

class LockInRepository(
    private val database: LockInDatabase,
    private val todayDateProvider: () -> String = { LocalDate.now().toString() }
) {
    private val taskDao = database.taskDao()
    private val ruleDao = database.ruleDao()
    private val stateDao = database.stateDao()

    fun todayDate(): String = todayDateProvider()

    fun observeTodayTasks(todayDate: String = todayDate()): Flow<List<TaskEntity>> =
        taskDao.observeTodayTasks(todayDate)

    fun observeAllRules(): Flow<Map<String, AppRuleEntity>> =
        ruleDao.observeAllRules().map { list -> list.associateBy { it.packageName } }

    fun observeSettings(): Flow<AppSettingsEntity> =
        ruleDao.observeSettings().map { it ?: AppSettingsEntity() }

    fun observeTimerState(): Flow<TimerStateEntity> =
        stateDao.observeTimerState().map { it ?: TimerStateEntity() }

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
        val now = System.currentTimeMillis()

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

    private suspend fun isSessionLocked(): Boolean =
        stateDao.getTimerState()?.isSessionActive == true
}
