package com.krushi.systemd.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.krushi.systemd.data.model.RuleMode

@Entity(tableName = "app_rules")
data class AppRuleEntity(
    @PrimaryKey val packageName: String,
    val appName: String,
    val blacklisted: Boolean = false,
    val whitelisted: Boolean = false,
    val pendingBlacklisted: Boolean? = null,
    val pendingWhitelisted: Boolean? = null,
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "app_settings")
data class AppSettingsEntity(
    @PrimaryKey val id: Int = SINGLETON_ID,
    val ruleMode: RuleMode = RuleMode.BLACKLIST,
    val dailyLimitMinutes: Int = 0,
    val deferredRuleEffectiveDate: String? = null,
    val pendingRuleModeName: String? = null,
    val pendingDailyLimitMinutes: Int? = null,
    val demoMode: Boolean = false,
    val studentName: String = "",
    val parentPhone: String = "",
    val demoPhone: String = "",
    val parentAlertsEnabled: Boolean = false,
    val parentSmsSubscriptionId: Int = -1,
    val lastSmsStatus: String = "",
    val lastSmsStatusDetail: String = "",
    val lastSmsStatusEpochMs: Long = 0L,
    val demoLastSmsStatus: String = "",
    val demoLastSmsStatusDetail: String = "",
    val demoLastSmsStatusEpochMs: Long = 0L,
    val pauseSmsStatus: String = "",
    val pauseSmsStatusDetail: String = "",
    val pauseSmsStatusEpochMs: Long = 0L,
    val demoPauseSmsStatus: String = "",
    val demoPauseSmsStatusDetail: String = "",
    val demoPauseSmsStatusEpochMs: Long = 0L
) {
    fun pendingRuleModeOrNull(): RuleMode? =
        pendingRuleModeName?.let { name -> RuleMode.entries.firstOrNull { it.name == name } }

    companion object {
        const val SINGLETON_ID = 1
    }
}

@Entity(tableName = "timer_state")
data class TimerStateEntity(
    @PrimaryKey val id: Int = SINGLETON_ID,
    val isSessionActive: Boolean = false,
    val presetMinutes: Int = 25,
    val totalFocusDurationMs: Long = 0L,
    val demoModeAtStart: Boolean = false,
    val sessionStartEpochMs: Long = 0L,
    val sessionEndEpochMs: Long = 0L,
    val sessionEndElapsedRealtimeMs: Long = 0L,
    val focusedAccumulatedMs: Long = 0L,
    val isOnBreak: Boolean = false,
    val breakEndEpochMs: Long = 0L,
    val breakEndElapsedRealtimeMs: Long = 0L,
    val pausedFocusRemainingMs: Long = 0L,
    val breaksRemaining: Int = 0,
    val breakLengthMinutes: Int = 0,
    val breakDurationMs: Long = 0L,
    val savedBootCount: Int = -1,
    val allowedStudyAppPackage: String? = null,
    val allowedStudyAppLabel: String? = null,
    val isStrictMode: Boolean = false,
    val isPaused: Boolean = false,
    val lastCompletedScheduledEpochMs: Long = 0L,
    val lastCompletedActualEpochMs: Long = 0L,
    val emergencyExitUntilEpochMs: Long = 0L,
    val emergencyExitUntilElapsedMs: Long = 0L,
    val emergencyCooldownUntilEpochMs: Long = 0L,
    val emergencyCooldownUntilElapsedMs: Long = 0L,
    val emergencyBootCount: Int = -1,
    val lastSmsEpochMs: Long = 0L,
    val demoUsedBlockedMs: Long = 0L,
    val demoOvertimeMs: Long = 0L,
    val demoUnlockedAnyway: Boolean = false,
    val demoSmsSent: Boolean = false,
    val demoLastSmsEpochMs: Long = 0L,
    val pauseLimitMinutes: Int = 15,
    val pauseLimitMs: Long = 0L,
    val pausedAccumulatedMs: Long = 0L,
    val pauseStartEpochMs: Long = 0L,
    val pauseStartElapsedRealtimeMs: Long = 0L,
    val pauseWarningNotified: Boolean = false,
    val pauseExhausted: Boolean = false,
    val pauseExhaustedLogged: Boolean = false,
    val lastPauseSmsEpochMs: Long = 0L,
    val demoLastPauseSmsEpochMs: Long = 0L
) {
    companion object {
        const val SINGLETON_ID = 1
    }
}

@Entity(tableName = "daily_usage")
data class DailyUsageEntity(
    @PrimaryKey val date: String,
    val usedBlockedMs: Long = 0L,
    val overtimeMs: Long = 0L,
    val unlockedAnyway: Boolean = false,
    val smsSent: Boolean = false
)

@Entity(tableName = "proof_records")
data class ProofRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val taskId: Long? = null,
    val taskTitle: String,
    val sha256: String,
    val perceptualHash: Long? = null,
    val sourceType: String,
    val verifiedAtEpochMs: Long
)

@Entity(tableName = "focus_session_logs")
data class FocusSessionLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val date: String,
    val startedAtEpochMs: Long,
    val endedAtEpochMs: Long,
    val focusedDurationMs: Long,
    val completed: Boolean,
    val endedByProof: Boolean,
    val endedByEmergencyExit: Boolean
)

@Entity(tableName = "parent_alert_logs")
data class ParentAlertLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val date: String,
    val smsKind: String,
    val sentAtEpochMs: Long
)
