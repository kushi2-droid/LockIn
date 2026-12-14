package com.krushi.systemd.data.model

import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.data.local.entity.AppSettingsEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OvertimeLogicTest {

    @Test
    fun alertMessageFormatsStudentNameOrDefault() {
        assertEquals(
            "LockIn: Aarav used locked apps for 10 minutes after the daily limit.",
            OvertimeLogic.formatAlertMessage("  Aarav ")
        )
        assertEquals(
            "LockIn: Your student used locked apps for 10 minutes after the daily limit.",
            OvertimeLogic.formatAlertMessage("   ")
        )
    }

    @Test
    fun demoModeRequiresSeparatePhoneNumberNeverParentNumber() {
        val sameNumberSettings = AppSettingsEntity(
            parentPhone = "+91 98765 43210",
            demoPhone = "9876543210",
            parentAlertsEnabled = true
        )
        assertEquals(
            SmsRecipientResult.DemoMatchesParentNumber,
            OvertimeLogic.resolveSmsRecipient(sameNumberSettings, effectiveDemoMode = true)
        )
        assertFalse(
            OvertimeLogic.canDispatchSms(
                settings = sameNumberSettings,
                effectiveDemoMode = true,
                overtimeMs = SystemDConfig.DEMO_PARENT_SMS_TRIGGER_MS,
                smsSentInCycle = false,
                lastSmsEpochMs = 0L,
                nowEpochMs = 1_000_000L
            )
        )

        val missingDemoSettings = sameNumberSettings.copy(demoPhone = " ")
        assertEquals(
            SmsRecipientResult.MissingDemoNumber,
            OvertimeLogic.resolveSmsRecipient(missingDemoSettings, effectiveDemoMode = true)
        )

        val validDemoSettings = sameNumberSettings.copy(demoPhone = "9999988888")
        assertEquals(
            SmsRecipientResult.Valid("9999988888", isDemo = true),
            OvertimeLogic.resolveSmsRecipient(validDemoSettings, effectiveDemoMode = true)
        )
        assertTrue(
            OvertimeLogic.canDispatchSms(
                settings = validDemoSettings,
                effectiveDemoMode = true,
                overtimeMs = SystemDConfig.DEMO_PARENT_SMS_TRIGGER_MS,
                smsSentInCycle = false,
                lastSmsEpochMs = 0L,
                nowEpochMs = 1_000_000L
            )
        )
    }

    @Test
    fun warningHeadingsAndPillTextReflectAlertsCountdownThresholdAndCooldown() {
        // 8:15 overtime in Normal mode with alerts ON -> 01:45 countdown
        val countingDown = OvertimeLogic.evaluateWarningState(
            overtimeMs = 8 * 60_000L + 15_000L,
            alertsEnabled = true,
            smsSentInCycle = false,
            lastSmsEpochMs = 0L,
            nowEpochMs = 50_000_000L,
            effectiveDemoMode = false
        )
        assertTrue(countingDown.isOvertimeWarningActive)
        assertTrue(countingDown.showSmsCountdown)
        assertEquals("PARENT SMS IN 01:45", OvertimeLogic.buildWarningHeading(countingDown))
        assertEquals("SMS IN 01:45 · CLOSE APP", OvertimeLogic.buildWarningPillText(countingDown))

        // >= 10:00 (20s Demo): pill must read OVER LIMIT · CLOSE APP
        val pastThreshold = OvertimeLogic.evaluateWarningState(
            overtimeMs = 20_000L,
            alertsEnabled = true,
            smsSentInCycle = false,
            lastSmsEpochMs = 0L,
            nowEpochMs = 50_000_000L,
            effectiveDemoMode = true
        )
        assertTrue(pastThreshold.isOvertimeWarningActive)
        assertTrue(pastThreshold.isPastSmsThreshold)
        assertFalse(pastThreshold.showSmsCountdown)
        assertEquals("OVER YOUR LIMIT", OvertimeLogic.buildWarningHeading(pastThreshold))
        assertEquals("OVER LIMIT · CLOSE APP", OvertimeLogic.buildWarningPillText(pastThreshold))

        // Alerts OFF at 8:00: never mention SMS
        val alertsOff = OvertimeLogic.evaluateWarningState(
            overtimeMs = 8 * 60_000L,
            alertsEnabled = false,
            smsSentInCycle = false,
            lastSmsEpochMs = 0L,
            nowEpochMs = 50_000_000L,
            effectiveDemoMode = false
        )
        assertTrue(alertsOff.isOvertimeWarningActive)
        assertFalse(alertsOff.showSmsCountdown)
        assertEquals("OVER YOUR LIMIT", OvertimeLogic.buildWarningHeading(alertsOff))
        assertEquals("OVER LIMIT · CLOSE APP", OvertimeLogic.buildWarningPillText(alertsOff))
    }

    @Test
    fun smsCooldownEnforcesOneSmsPer24Hours() {
        val settings = AppSettingsEntity(
            parentPhone = "9876543210",
            parentAlertsEnabled = true
        )
        val sentAt = 100_000_000L
        assertFalse(
            OvertimeLogic.canDispatchSms(
                settings = settings,
                effectiveDemoMode = false,
                overtimeMs = SystemDConfig.PARENT_SMS_TRIGGER_MS,
                smsSentInCycle = false,
                lastSmsEpochMs = sentAt,
                nowEpochMs = sentAt + 23 * 60 * 60_000L
            )
        )
        assertTrue(
            OvertimeLogic.canDispatchSms(
                settings = settings,
                effectiveDemoMode = false,
                overtimeMs = SystemDConfig.PARENT_SMS_TRIGGER_MS,
                smsSentInCycle = false,
                lastSmsEpochMs = sentAt,
                nowEpochMs = sentAt + SystemDConfig.PARENT_SMS_COOLDOWN_MS
            )
        )
    }

    @Test
    fun pauseAlertMessageAnd24HourCooldownAreIndependentFromOvertime() {
        assertEquals(
            "LockIn: Aarav paused a study session for more than 15 minutes.",
            OvertimeLogic.formatPauseAlertMessage("  Aarav ", 15)
        )
        assertEquals(
            "LockIn: Your student paused a study session for more than 20 minutes.",
            OvertimeLogic.formatPauseAlertMessage("   ", 20)
        )

        val settings = AppSettingsEntity(
            parentPhone = "9876543210",
            parentAlertsEnabled = true
        )
        val sentAt = 200_000_000L
        assertFalse(
            OvertimeLogic.canDispatchPauseSms(
                settings = settings,
                effectiveDemoMode = false,
                lastPauseSmsEpochMs = sentAt,
                nowEpochMs = sentAt + 23 * 60 * 60_000L
            )
        )
        assertTrue(
            OvertimeLogic.canDispatchPauseSms(
                settings = settings,
                effectiveDemoMode = false,
                lastPauseSmsEpochMs = sentAt,
                nowEpochMs = sentAt + SystemDConfig.PARENT_SMS_COOLDOWN_MS
            )
        )

        // Separate from overtime cooldown
        assertTrue(
            OvertimeLogic.canDispatchSms(
                settings = settings,
                effectiveDemoMode = false,
                overtimeMs = SystemDConfig.PARENT_SMS_TRIGGER_MS,
                smsSentInCycle = false,
                lastSmsEpochMs = 0L,
                nowEpochMs = sentAt + 60_000L
            )
        )
    }
}
