package com.krushi.systemd.data.model

import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.data.local.entity.AppSettingsEntity
import com.krushi.systemd.timer.FocusSessionMath

sealed interface SmsRecipientResult {
    data class Valid(val phoneNumber: String, val isDemo: Boolean) : SmsRecipientResult
    data object MissingParentNumber : SmsRecipientResult
    data object MissingDemoNumber : SmsRecipientResult
    data object DemoMatchesParentNumber : SmsRecipientResult
}

data class OvertimeWarningState(
    val isOvertimeWarningActive: Boolean,
    val remainingUntilSmsMs: Long,
    val isPastSmsThreshold: Boolean,
    val showSmsCountdown: Boolean
)

/**
 * Pure Stage 5 overtime, warning banner, SMS cooldown, and Demo recipient rules.
 */
object OvertimeLogic {
    const val SMS_STATUS_NONE = ""
    const val SMS_STATUS_SENDING = "SENDING"
    const val SMS_STATUS_SENT = "SENT"
    const val SMS_STATUS_FAILED = "FAILED"

    fun formatAlertMessage(studentName: String): String {
        val cleanName = studentName.trim().ifEmpty { "Your student" }
        return "LockIn: $cleanName used locked apps for 10 minutes after the daily limit."
    }

    fun formatPauseAlertMessage(studentName: String, pauseLimitMinutes: Int): String {
        val cleanName = studentName.trim().ifEmpty { "Your student" }
        return "LockIn: $cleanName paused a study session for more than $pauseLimitMinutes minutes."
    }

    fun canDispatchPauseSms(
        settings: AppSettingsEntity,
        effectiveDemoMode: Boolean,
        lastPauseSmsEpochMs: Long,
        nowEpochMs: Long
    ): Boolean {
        if (!settings.parentAlertsEnabled) return false
        if (isWithinSmsCooldown(lastPauseSmsEpochMs, nowEpochMs, smsSentInCycle = false)) return false
        return resolveSmsRecipient(settings, effectiveDemoMode) is SmsRecipientResult.Valid
    }

    fun normalizePhoneForComparison(phone: String): String {
        val trimmed = phone.trim()
        if (trimmed.isEmpty()) return ""
        return buildString {
            for (ch in trimmed) {
                if (ch.isDigit()) append(ch)
            }
        }
    }

    fun phonesReferToSameNumber(first: String, second: String): Boolean {
        val normA = normalizePhoneForComparison(first)
        val normB = normalizePhoneForComparison(second)
        if (normA.isEmpty() || normB.isEmpty()) return false
        if (normA == normB) return true
        // Compare trailing 10 digits to catch country-code vs local-number duplicates (+91XXXXXXXXXX vs XXXXXXXXXX).
        return normA.length >= 10 && normB.length >= 10 &&
            normA.takeLast(10) == normB.takeLast(10)
    }

    fun resolveSmsRecipient(
        settings: AppSettingsEntity,
        effectiveDemoMode: Boolean
    ): SmsRecipientResult {
        val parent = settings.parentPhone.trim()
        val demo = settings.demoPhone.trim()
        return if (effectiveDemoMode) {
            when {
                demo.isEmpty() -> SmsRecipientResult.MissingDemoNumber
                parent.isNotEmpty() && phonesReferToSameNumber(demo, parent) ->
                    SmsRecipientResult.DemoMatchesParentNumber
                else -> SmsRecipientResult.Valid(phoneNumber = demo, isDemo = true)
            }
        } else {
            if (parent.isEmpty()) {
                SmsRecipientResult.MissingParentNumber
            } else {
                SmsRecipientResult.Valid(phoneNumber = parent, isDemo = false)
            }
        }
    }

    fun isWithinSmsCooldown(
        lastSmsEpochMs: Long,
        nowEpochMs: Long,
        smsSentInCycle: Boolean
    ): Boolean {
        if (smsSentInCycle) return true
        if (lastSmsEpochMs <= 0L) return false
        return (nowEpochMs - lastSmsEpochMs) < SystemDConfig.PARENT_SMS_COOLDOWN_MS
    }

    fun canDispatchSms(
        settings: AppSettingsEntity,
        effectiveDemoMode: Boolean,
        overtimeMs: Long,
        smsSentInCycle: Boolean,
        lastSmsEpochMs: Long,
        nowEpochMs: Long
    ): Boolean {
        if (!settings.parentAlertsEnabled) return false
        if (overtimeMs < SystemDConfig.parentSmsThresholdMs(effectiveDemoMode)) return false
        if (isWithinSmsCooldown(lastSmsEpochMs, nowEpochMs, smsSentInCycle)) return false
        return resolveSmsRecipient(settings, effectiveDemoMode) is SmsRecipientResult.Valid
    }

    fun evaluateWarningState(
        overtimeMs: Long,
        alertsEnabled: Boolean,
        smsSentInCycle: Boolean,
        lastSmsEpochMs: Long,
        nowEpochMs: Long,
        effectiveDemoMode: Boolean
    ): OvertimeWarningState {
        val warningAt = SystemDConfig.overtimeWarningThresholdMs(effectiveDemoMode)
        val smsAt = SystemDConfig.parentSmsThresholdMs(effectiveDemoMode)
        if (overtimeMs < warningAt) {
            return OvertimeWarningState(
                isOvertimeWarningActive = false,
                remainingUntilSmsMs = (smsAt - overtimeMs).coerceAtLeast(0L),
                isPastSmsThreshold = false,
                showSmsCountdown = false
            )
        }

        val isPastSms = overtimeMs >= smsAt
        val remaining = (smsAt - overtimeMs).coerceAtLeast(0L)
        val cooldown = isWithinSmsCooldown(lastSmsEpochMs, nowEpochMs, smsSentInCycle)
        // Only show the SMS countdown when alerts are enabled, < 10:00 (20s demo), and not already sent in 24h.
        val showCountdown = alertsEnabled && !isPastSms && !cooldown
        return OvertimeWarningState(
            isOvertimeWarningActive = true,
            remainingUntilSmsMs = remaining,
            isPastSmsThreshold = isPastSms,
            showSmsCountdown = showCountdown
        )
    }

    fun buildWarningHeading(warningState: OvertimeWarningState): String =
        if (warningState.showSmsCountdown) {
            "PARENT SMS IN ${FocusSessionMath.formatMmSs(warningState.remainingUntilSmsMs)}"
        } else {
            "OVER YOUR LIMIT"
        }

    fun buildWarningPillText(warningState: OvertimeWarningState): String =
        if (warningState.showSmsCountdown) {
            "SMS IN ${FocusSessionMath.formatMmSs(warningState.remainingUntilSmsMs)} · CLOSE APP"
        } else {
            "OVER LIMIT · CLOSE APP"
        }
}
