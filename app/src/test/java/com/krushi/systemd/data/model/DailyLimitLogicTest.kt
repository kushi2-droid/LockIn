package com.krushi.systemd.data.model

import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.data.local.entity.AppRuleEntity
import com.krushi.systemd.data.local.entity.AppSettingsEntity
import com.krushi.systemd.data.local.entity.TimerStateEntity
import com.krushi.systemd.timer.EmergencyExitStatus
import com.krushi.systemd.timer.FocusEvaluation
import com.krushi.systemd.timer.FocusSessionMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DailyLimitLogicTest {

    @Test
    fun looseningRulesAreDeferredWhenDailyLimitExhausted() {
        assertEquals(
            RuleChangeDisposition.DEFER_UNTIL_TOMORROW,
            DailyLimitLogic.classifyDailyLimitChange(30, 0, limitExhaustedToday = true)
        )
        assertEquals(
            RuleChangeDisposition.DEFER_UNTIL_TOMORROW,
            DailyLimitLogic.classifyDailyLimitChange(30, 60, limitExhaustedToday = true)
        )
        assertEquals(
            RuleChangeDisposition.APPLY_NOW,
            DailyLimitLogic.classifyDailyLimitChange(30, 15, limitExhaustedToday = true)
        )
        assertEquals(
            RuleChangeDisposition.DEFER_UNTIL_TOMORROW,
            DailyLimitLogic.classifyAppBlockToggle(currentlyBlocked = true, targetBlocked = false, limitExhaustedToday = true)
        )
        assertEquals(
            RuleChangeDisposition.APPLY_NOW,
            DailyLimitLogic.classifyAppBlockToggle(currentlyBlocked = false, targetBlocked = true, limitExhaustedToday = true)
        )

        // Switching BLACKLIST -> WHITELIST when an already-blacklisted app has stale whitelisted=true would unblock it
        val sneakyRule = AppRuleEntity("com.blocked.app", "Blocked", blacklisted = true, whitelisted = true)
        assertEquals(
            RuleChangeDisposition.DEFER_UNTIL_TOMORROW,
            DailyLimitLogic.classifyModeSwitch(
                currentMode = RuleMode.BLACKLIST,
                targetMode = RuleMode.WHITELIST,
                knownLaunchablePackages = listOf("com.blocked.app"),
                rulesByPackage = mapOf("com.blocked.app" to sneakyRule),
                alwaysAllowedPackages = emptySet(),
                limitExhaustedToday = true
            )
        )
    }

    @Test
    fun pendingRulesPromoteOnlyAfterDateAdvances() {
        val settings = AppSettingsEntity(
            ruleMode = RuleMode.WHITELIST,
            dailyLimitMinutes = 30,
            deferredRuleEffectiveDate = "2026-12-13",
            pendingRuleModeName = RuleMode.BLACKLIST.name,
            pendingDailyLimitMinutes = 0
        )
        val rules = listOf(
            AppRuleEntity("com.insta", "Insta", blacklisted = true, whitelisted = false, pendingBlacklisted = false, pendingWhitelisted = true)
        )

        val sameDay = DailyLimitLogic.applyPendingRulesForNewDay(settings, rules, "2026-12-13")
        assertFalse(sameDay.didPromote)

        val nextDay = DailyLimitLogic.applyPendingRulesForNewDay(settings, rules, "2026-12-14")
        assertTrue(nextDay.didPromote)
        assertEquals(RuleMode.BLACKLIST, nextDay.settings.ruleMode)
        assertEquals(0, nextDay.settings.dailyLimitMinutes)
        assertNull(nextDay.settings.deferredRuleEffectiveDate)
        assertFalse(nextDay.rulesToUpdate.single().blacklisted)
        assertTrue(nextDay.rulesToUpdate.single().whitelisted)
    }

    @Test
    fun pausedNormalSessionKeepsBlockedAppsLockedAndBreakUnlocksUntilDailyLimit() {
        val blockedPkg = "com.instagram.android"
        val rule = AppRuleEntity(blockedPkg, "Instagram", blacklisted = true)
        val noEmergency = EmergencyExitStatus(false, 0L, false, 0L)

        // Normal paused session still blocks distracted apps
        val normal = FocusSessionMath.createStartedState(
            TimerStateEntity(), 25, 1, 5, null, null, false, 1_000_000L, 10_000L, 1, isStrictMode = false
        )
        val (pausedState, _) = FocusSessionMath.pauseFocus(normal, 1_060_000L, 70_000L, 1)
        val pausedEval = FocusSessionMath.evaluate(pausedState, 1_120_000L, 130_000L, 1)
        val decisionWhilePaused = DailyLimitLogic.decideMonitorAction(
            foregroundPackage = blockedPkg,
            foregroundHasLauncherIcon = true,
            alwaysAllowedPackages = emptySet(),
            ruleMode = RuleMode.BLACKLIST,
            ruleForPackage = rule,
            focusEval = pausedEval,
            emergencyStatus = noEmergency,
            settings = AppSettingsEntity(dailyLimitMinutes = 30),
            effectiveDemoMode = false,
            usedBlockedMs = 0L,
            overtimeMs = 0L,
            unlockedAnyway = false,
            smsSentInCycle = false,
            lastSmsEpochMs = 0L,
            nowEpochMs = 1_120_000L
        )
        assertTrue(decisionWhilePaused is MonitorDecision.ShowFocusLock)

        // Demo daily limit triggers at 20s and respects unlockedAnyway
        val settingsDemo = AppSettingsEntity(
            dailyLimitMinutes = 30,
            demoMode = true,
            parentAlertsEnabled = true,
            demoPhone = "+919999900001"
        )
        val demoAtLimit = DailyLimitLogic.decideMonitorAction(
            foregroundPackage = blockedPkg,
            foregroundHasLauncherIcon = true,
            alwaysAllowedPackages = emptySet(),
            ruleMode = RuleMode.BLACKLIST,
            ruleForPackage = rule,
            focusEval = FocusEvaluation.Idle,
            emergencyStatus = noEmergency,
            settings = settingsDemo,
            effectiveDemoMode = true,
            usedBlockedMs = SystemDConfig.DEMO_DAILY_LIMIT_MS,
            overtimeMs = 0L,
            unlockedAnyway = false,
            smsSentInCycle = false,
            lastSmsEpochMs = 0L,
            nowEpochMs = 1_120_000L
        )
        assertTrue(demoAtLimit is MonitorDecision.ShowLimitReached)

        val demoOvertimeCounting = DailyLimitLogic.decideMonitorAction(
            foregroundPackage = blockedPkg,
            foregroundHasLauncherIcon = true,
            alwaysAllowedPackages = emptySet(),
            ruleMode = RuleMode.BLACKLIST,
            ruleForPackage = rule,
            focusEval = FocusEvaluation.Idle,
            emergencyStatus = noEmergency,
            settings = settingsDemo,
            effectiveDemoMode = true,
            usedBlockedMs = SystemDConfig.DEMO_DAILY_LIMIT_MS,
            overtimeMs = 10_000L,
            unlockedAnyway = true,
            smsSentInCycle = false,
            lastSmsEpochMs = 0L,
            nowEpochMs = 1_120_000L
        )
        assertTrue(demoOvertimeCounting is MonitorDecision.AllowOvertimeUnlocked)
        val overtimeDecision = demoOvertimeCounting as MonitorDecision.AllowOvertimeUnlocked
        assertTrue(overtimeDecision.warningState.isOvertimeWarningActive)
        assertTrue(overtimeDecision.warningState.showSmsCountdown)

        val demoAtSmsThreshold = DailyLimitLogic.decideMonitorAction(
            foregroundPackage = blockedPkg,
            foregroundHasLauncherIcon = true,
            alwaysAllowedPackages = emptySet(),
            ruleMode = RuleMode.BLACKLIST,
            ruleForPackage = rule,
            focusEval = FocusEvaluation.Idle,
            emergencyStatus = noEmergency,
            settings = settingsDemo,
            effectiveDemoMode = true,
            usedBlockedMs = SystemDConfig.DEMO_DAILY_LIMIT_MS,
            overtimeMs = SystemDConfig.DEMO_PARENT_SMS_TRIGGER_MS,
            unlockedAnyway = true,
            smsSentInCycle = false,
            lastSmsEpochMs = 0L,
            nowEpochMs = 1_120_000L
        )
        assertTrue(demoAtSmsThreshold is MonitorDecision.ShowLimitReached)
        val overtimeLocked = demoAtSmsThreshold as MonitorDecision.ShowLimitReached
        assertFalse(overtimeLocked.allowUnlockAnyway)
        assertTrue(overtimeLocked.shouldAttemptSms)
    }
}
