package com.krushi.systemd.sms

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import com.krushi.systemd.permissions.PermissionChecker

data class SimOption(
    val subscriptionId: Int,
    val label: String,
    val isDefaultSms: Boolean
)

data class SimInspectionResult(
    val defaultSmsSubId: Int,
    val availableSims: List<SimOption>,
    val canReadSimList: Boolean
) {
    val hasDefaultSmsSim: Boolean
        get() = defaultSmsSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && defaultSmsSubId >= 0
}

sealed interface SmsDispatchResult {
    data class DispatchedPendingConfirmation(val usedSubscriptionId: Int) : SmsDispatchResult
    data class FailedImmediately(val reason: String) : SmsDispatchResult
}

object ParentSmsSender {

    const val EXTRA_IS_DEMO = "extra_is_demo"
    const val EXTRA_ATTEMPT_EPOCH_MS = "extra_attempt_epoch_ms"
    const val EXTRA_SMS_KIND = "extra_sms_kind"
    const val SMS_KIND_OVERTIME = "OVERTIME"
    const val SMS_KIND_PAUSE = "PAUSE"
    private const val REQUEST_CODE_SMS_SENT_REAL = 5001
    private const val REQUEST_CODE_SMS_SENT_DEMO = 5002
    private const val REQUEST_CODE_PAUSE_SMS_SENT_REAL = 5003
    private const val REQUEST_CODE_PAUSE_SMS_SENT_DEMO = 5004

    fun inspectSims(context: Context): SimInspectionResult {
        val defaultSmsSubId = runCatching {
            SubscriptionManager.getDefaultSmsSubscriptionId()
        }.getOrDefault(SubscriptionManager.INVALID_SUBSCRIPTION_ID)

        val subManager = context.getSystemService(SubscriptionManager::class.java)
        var canRead = true
        val sims = try {
            @SuppressLint("MissingPermission")
            val active = subManager?.activeSubscriptionInfoList.orEmpty()
            active.map { info ->
                val carrier = info.carrierName?.toString()?.takeIf { it.isNotBlank() }
                    ?: info.displayName?.toString()?.takeIf { it.isNotBlank() }
                    ?: "SIM ${info.simSlotIndex + 1}"
                val slotNum = info.simSlotIndex + 1
                val suffix = if (info.subscriptionId == defaultSmsSubId) " (Default SMS)" else ""
                SimOption(
                    subscriptionId = info.subscriptionId,
                    label = "SIM $slotNum · $carrier$suffix",
                    isDefaultSms = info.subscriptionId == defaultSmsSubId
                )
            }
        } catch (_: SecurityException) {
            canRead = false
            emptyList()
        }

        return SimInspectionResult(
            defaultSmsSubId = defaultSmsSubId,
            availableSims = sims,
            canReadSimList = canRead
        )
    }

    fun resolveEffectiveSubscriptionId(context: Context, savedSubId: Int): Int {
        val defaultSubId = runCatching {
            SubscriptionManager.getDefaultSmsSubscriptionId()
        }.getOrDefault(SubscriptionManager.INVALID_SUBSCRIPTION_ID)

        // rules.md: Sent on the default SMS SIM; fall back to saved student selection when default is unset.
        if (defaultSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && defaultSubId >= 0) {
            return defaultSubId
        }
        return if (savedSubId >= 0) savedSubId else SubscriptionManager.INVALID_SUBSCRIPTION_ID
    }

    fun dispatchSms(
        context: Context,
        destinationPhone: String,
        message: String,
        savedSubId: Int,
        isDemo: Boolean,
        attemptEpochMs: Long,
        smsKind: String = SMS_KIND_OVERTIME
    ): SmsDispatchResult {
        val appContext = context.applicationContext
        if (!PermissionChecker.hasSendSmsPermission(appContext)) {
            return SmsDispatchResult.FailedImmediately("SEND_SMS permission is not granted.")
        }

        val cleanPhone = destinationPhone.trim()
        if (cleanPhone.isEmpty()) {
            return SmsDispatchResult.FailedImmediately("Destination phone number is blank.")
        }

        val subId = resolveEffectiveSubscriptionId(appContext, savedSubId)
        if (subId == SubscriptionManager.INVALID_SUBSCRIPTION_ID || subId < 0) {
            return SmsDispatchResult.FailedImmediately("No SMS SIM selected. Set a default SMS SIM or pick one in Parent Alert.")
        }

        val smsManager = resolveSmsManagerForSubId(appContext, subId)
            ?: return SmsDispatchResult.FailedImmediately("SmsManager unavailable for SIM subscription $subId.")

        val sentIntent = buildSentPendingIntent(appContext, isDemo, attemptEpochMs, smsKind)
        return try {
            val parts = smsManager.divideMessage(message)
            if (parts.size <= 1) {
                smsManager.sendTextMessage(cleanPhone, null, message, sentIntent, null)
            } else {
                val sentIntents = ArrayList<PendingIntent>(parts.size).apply {
                    add(sentIntent)
                    for (i in 1 until parts.size) {
                        add(buildNoopPendingIntent(appContext, isDemo, i))
                    }
                }
                smsManager.sendMultipartTextMessage(cleanPhone, null, parts, sentIntents, null)
            }
            SmsDispatchResult.DispatchedPendingConfirmation(usedSubscriptionId = subId)
        } catch (e: SecurityException) {
            SmsDispatchResult.FailedImmediately("SEND_SMS blocked by system: ${e.message ?: "SecurityException"}")
        } catch (e: IllegalArgumentException) {
            SmsDispatchResult.FailedImmediately("Invalid phone number or SIM argument.")
        } catch (e: Exception) {
            SmsDispatchResult.FailedImmediately("Failed to dispatch SMS: ${e.javaClass.simpleName}")
        }
    }

    private fun resolveSmsManagerForSubId(context: Context, subId: Int): SmsManager? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(SmsManager::class.java)?.createForSubscriptionId(subId)
            } else {
                @Suppress("DEPRECATION")
                SmsManager.getSmsManagerForSubscriptionId(subId)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun buildSentPendingIntent(
        context: Context,
        isDemo: Boolean,
        attemptEpochMs: Long,
        smsKind: String
    ): PendingIntent {
        val intent = Intent(context, SmsSentReceiver::class.java).apply {
            putExtra(EXTRA_IS_DEMO, isDemo)
            putExtra(EXTRA_ATTEMPT_EPOCH_MS, attemptEpochMs)
            putExtra(EXTRA_SMS_KIND, smsKind)
        }
        val code = when {
            smsKind == SMS_KIND_PAUSE && isDemo -> REQUEST_CODE_PAUSE_SMS_SENT_DEMO
            smsKind == SMS_KIND_PAUSE -> REQUEST_CODE_PAUSE_SMS_SENT_REAL
            isDemo -> REQUEST_CODE_SMS_SENT_DEMO
            else -> REQUEST_CODE_SMS_SENT_REAL
        }
        return PendingIntent.getBroadcast(
            context,
            code,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildNoopPendingIntent(
        context: Context,
        isDemo: Boolean,
        partIndex: Int
    ): PendingIntent {
        val intent = Intent("com.krushi.systemd.SMS_PART_SENT").setPackage(context.packageName)
        val code = (if (isDemo) 5200 else 5100) + partIndex
        return PendingIntent.getBroadcast(
            context,
            code,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
