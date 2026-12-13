package com.krushi.systemd.data.model

import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.data.local.entity.AppRuleEntity
import com.krushi.systemd.data.local.entity.AppSettingsEntity
import com.krushi.systemd.data.local.entity.DailyUsageEntity
import com.krushi.systemd.timer.EmergencyExitStatus
import com.krushi.systemd.timer.FocusEvaluation
import com.krushi.systemd.timer.FocusTimerSnapshot

enum class RuleChangeDisposition {
    APPLY_NOW,
    DEFER_UNTIL_TOMORROW
}

enum class RuleUpdateOutcome {
    BLOCKED_BY_SESSION,
    APPLIED_NOW,
    DEFERRED_UNTIL_TOMORROW
}

data class RolloverResult(
    val settings: AppSettingsEntity,
    val rulesToUpdate: List<AppRuleEntity>,
    val didPromote: Boolean
)

sealed interface MonitorDecision {
    data object AllowUnmonitored : MonitorDecision
    data class AllowCountingDailyUsage(
        val limitMs: Long,
        val usedMs: Long
    ) : MonitorDecision

    data class ShowFocusLock(
        val packageName: String,
        val snapshot: FocusTimerSnapshot,
        val emergencyStatus: EmergencyExitStatus
    ) : MonitorDecision

    data class ShowLimitReached(
        val packageName: String,
        val limitMs: Long,
        val usedMs: Long,
        val overtimeMs: Long = 0L,
        val allowUnlockAnyway: Boolean = true,
        val shouldAttemptSms: Boolean = false,
        val emergencyStatus: EmergencyExitStatus
    ) : MonitorDecision

    data class AllowOvertimeUnlocked(
        val packageName: String,
        val limitMs: Long,
        val usedMs: Long,
        val overtimeMs: Long,
        val warningState: OvertimeWarningState
    ) : MonitorDecision
}

/**
 * Pure Stage 4 & Stage 5 rules evaluator: daily limits, overtime warnings,
 * "tomorrow" deferral on loosening changes, date rollover promotion, and foreground lock precedence.
 */
object DailyLimitLogic {

    fun isLimitExhausted(
        usedBlockedMs: Long,
        dailyLimitMinutes: Int,
        demoMode: Boolean
    ): Boolean {
        val limitMs = SystemDConfig.dailyLimitThresholdMs(dailyLimitMinutes, demoMode)
        if (limitMs <= 0L) return false
        return usedBlockedMs >= limitMs
    }

    fun isLimitExhausted(
        dailyUsage: DailyUsageEntity?,
        dailyLimitMinutes: Int,
        demoMode: Boolean
    ): Boolean = isLimitExhausted(
        usedBlockedMs = dailyUsage?.usedBlockedMs ?: 0L,
        dailyLimitMinutes = dailyLimitMinutes,
        demoMode = demoMode
    )

    fun classifyDailyLimitChange(
        currentLimitMinutes: Int,
        newLimitMinutes: Int,
        limitExhaustedToday: Boolean
    ): RuleChangeDisposition {
        if (!limitExhaustedToday) return RuleChangeDisposition.APPLY_NOW
        val sanitizedNew = newLimitMinutes.coerceAtLeast(0)
        // Turning daily limit off (0) or raising it loosens an already-exhausted daily limit.
        if (sanitizedNew == 0 || (currentLimitMinutes > 0 && sanitizedNew > currentLimitMinutes)) {
            return RuleChangeDisposition.DEFER_UNTIL_TOMORROW
        }
        return RuleChangeDisposition.APPLY_NOW
    }

    fun classifyAppBlockToggle(
        currentlyBlocked: Boolean,
        targetBlocked: Boolean,
        limitExhaustedToday: Boolean
    ): RuleChangeDisposition {
        if (limitExhaustedToday && currentlyBlocked && !targetBlocked) {
            return RuleChangeDisposition.DEFER_UNTIL_TOMORROW
        }
        return RuleChangeDisposition.APPLY_NOW
    }

    fun classifyModeSwitch(
        currentMode: RuleMode,
        targetMode: RuleMode,
        knownLaunchablePackages: Collection<String>,
        rulesByPackage: Map<String, AppRuleEntity>,
        alwaysAllowedPackages: Set<String>,
        limitExhaustedToday: Boolean
    ): RuleChangeDisposition {
        if (!limitExhaustedToday || currentMode == targetMode) {
            return RuleChangeDisposition.APPLY_NOW
        }
        if (currentMode == RuleMode.WHITELIST && targetMode == RuleMode.BLACKLIST) {
            return RuleChangeDisposition.DEFER_UNTIL_TOMORROW
        }
        val candidates = (knownLaunchablePackages + rulesByPackage.keys).toSet()
        val unblocksAny = candidates.any { pkg ->
            val rule = rulesByPackage[pkg]
            val wasBlocked = RuleEngine.isAppBlocked(pkg, currentMode, rule, alwaysAllowedPackages, hasLauncherIcon = true)
            val wouldBeBlocked = RuleEngine.isAppBlocked(pkg, targetMode, rule, alwaysAllowedPackages, hasLauncherIcon = true)
            wasBlocked && !wouldBeBlocked
        }
        return if (unblocksAny) {
            RuleChangeDisposition.DEFER_UNTIL_TOMORROW
        } else {
            RuleChangeDisposition.APPLY_NOW
        }
    }

    fun applyPendingRulesForNewDay(
        settings: AppSettingsEntity,
        allRules: List<AppRuleEntity>,
        todayDate: String
    ): RolloverResult {
        val deferredDate = settings.deferredRuleEffectiveDate
        val hasRulePendings = allRules.any { it.pendingBlacklisted != null || it.pendingWhitelisted != null }
        val shouldPromote = deferredDate != null && deferredDate < todayDate
        if (!shouldPromote) {
            return RolloverResult(settings = settings, rulesToUpdate = emptyList(), didPromote = false)
        }

        val promotedSettings = settings.copy(
            ruleMode = settings.pendingRuleModeOrNull() ?: settings.ruleMode,
            dailyLimitMinutes = settings.pendingDailyLimitMinutes ?: settings.dailyLimitMinutes,
            deferredRuleEffectiveDate = null,
            pendingRuleModeName = null,
            pendingDailyLimitMinutes = null
        )

        val promotedRules = if (!hasRulePendings) {
            emptyList()
        } else {
            allRules.mapNotNull { rule ->
                if (rule.pendingBlacklisted == null && rule.pendingWhitelisted == null) {
                    null
                } else {
                    rule.copy(
                        blacklisted = rule.pendingBlacklisted ?: rule.blacklisted,
                        whitelisted = rule.pendingWhitelisted ?: rule.whitelisted,
                        pendingBlacklisted = null,
                        pendingWhitelisted = null
                    )
                }
            }
        }

        return RolloverResult(
            settings = promotedSettings,
            rulesToUpdate = promotedRules,
            didPromote = true
        )
    }

    fun hasAnyPendingChanges(
        settings: AppSettingsEntity,
        allRules: Collection<AppRuleEntity>
    ): Boolean {
        if (settings.deferredRuleEffectiveDate == null) return false
        return settings.pendingRuleModeName != null ||
            settings.pendingDailyLimitMinutes != null ||
            allRules.any { it.pendingBlacklisted != null || it.pendingWhitelisted != null }
    }

    fun decideMonitorAction(
        foregroundPackage: String?,
        foregroundHasLauncherIcon: Boolean,
        alwaysAllowedPackages: Set<String>,
        ruleMode: RuleMode,
        ruleForPackage: AppRuleEntity?,
        focusEval: FocusEvaluation,
        emergencyStatus: EmergencyExitStatus,
        settings: AppSettingsEntity,
        effectiveDemoMode: Boolean,
        usedBlockedMs: Long,
        overtimeMs: Long,
        unlockedAnyway: Boolean,
        smsSentInCycle: Boolean,
        lastSmsEpochMs: Long,
        nowEpochMs: Long
    ): MonitorDecision {
        val pkg = foregroundPackage ?: return MonitorDecision.AllowUnmonitored
        val isBlocked = RuleEngine.isAppBlocked(
            packageName = pkg,
            mode = ruleMode,
            rule = ruleForPackage,
            alwaysAllowedPackages = alwaysAllowedPackages,
            hasLauncherIcon = foregroundHasLauncherIcon
        )
        if (!isBlocked) {
            return MonitorDecision.AllowUnmonitored
        }

        // Active 5-minute Emergency Exit unlocks blocked apps and never counts overtime.
        if (emergencyStatus.isUnlocked) {
            return MonitorDecision.AllowUnmonitored
        }

        // Running Focus session takes precedence (unless currently on a Break).
        if (focusEval is FocusEvaluation.Running) {
            val snap = focusEval.snapshot
            if (!snap.isOnBreak) {
                if (pkg == snap.allowedStudyAppPackage) {
                    return MonitorDecision.AllowUnmonitored
                }
                return MonitorDecision.ShowFocusLock(
                    packageName = pkg,
                    snapshot = snap,
                    emergencyStatus = emergencyStatus
                )
            }
            // During a Focus Break: lift Focus Lock, unless today's Daily Limit is already used up.
        }

        val limitMs = SystemDConfig.dailyLimitThresholdMs(settings.dailyLimitMinutes, effectiveDemoMode)
        if (limitMs <= 0L) {
            return MonitorDecision.AllowUnmonitored
        }

        if (usedBlockedMs < limitMs) {
            return MonitorDecision.AllowCountingDailyUsage(limitMs = limitMs, usedMs = usedBlockedMs)
        }

        if (!unlockedAnyway) {
            return MonitorDecision.ShowLimitReached(
                packageName = pkg,
                limitMs = limitMs,
                usedMs = usedBlockedMs,
                overtimeMs = overtimeMs,
                allowUnlockAnyway = true,
                shouldAttemptSms = false,
                emergencyStatus = emergencyStatus
            )
        }

        val smsAt = SystemDConfig.parentSmsThresholdMs(effectiveDemoMode)
        val shouldAttemptSms = OvertimeLogic.canDispatchSms(
            settings = settings,
            effectiveDemoMode = effectiveDemoMode,
            overtimeMs = overtimeMs,
            smsSentInCycle = smsSentInCycle,
            lastSmsEpochMs = lastSmsEpochMs,
            nowEpochMs = nowEpochMs
        )
        if (overtimeMs >= smsAt) {
            return MonitorDecision.ShowLimitReached(
                packageName = pkg,
                limitMs = limitMs,
                usedMs = usedBlockedMs,
                overtimeMs = overtimeMs,
                allowUnlockAnyway = false,
                shouldAttemptSms = shouldAttemptSms,
                emergencyStatus = emergencyStatus
            )
        }

        val warningState = OvertimeLogic.evaluateWarningState(
            overtimeMs = overtimeMs,
            alertsEnabled = settings.parentAlertsEnabled,
            smsSentInCycle = smsSentInCycle,
            lastSmsEpochMs = lastSmsEpochMs,
            nowEpochMs = nowEpochMs,
            effectiveDemoMode = effectiveDemoMode
        )
        return MonitorDecision.AllowOvertimeUnlocked(
            packageName = pkg,
            limitMs = limitMs,
            usedMs = usedBlockedMs,
            overtimeMs = overtimeMs,
            warningState = warningState
        )
    }
}
