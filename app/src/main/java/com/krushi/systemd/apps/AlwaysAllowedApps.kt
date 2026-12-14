package com.krushi.systemd.apps

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import android.view.inputmethod.InputMethodManager

/**
 * Resolves packages that LockIn must never block (rules.md: Always allowed).
 */
object AlwaysAllowedApps {

    private val fallbackSystemPackages = setOf(
        "com.android.settings",
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.incallui",
        "com.android.systemui"
    )

    private val protectedActivityClassMarkers = listOf(
        "keyguard",
        "biometric",
        "confirmdevicecredential",
        "chooseLock",
        "proxybillingactivity",
        "billingactivity",
        "inappbilling"
    )

    fun isProtectedActivity(className: String?): Boolean {
        val clean = className?.trim()?.lowercase() ?: return false
        if (clean.isEmpty()) return false
        return protectedActivityClassMarkers.any { marker ->
            clean.contains(marker.lowercase())
        }
    }

    fun resolvePermanent(context: Context): Set<String> {
        val pm = context.packageManager
        val allowed = LinkedHashSet<String>()

        // This app
        allowed.add(context.packageName)
        allowed.addAll(fallbackSystemPackages)

        // Android Settings
        resolveDefaultAndMatching(pm, Intent(Settings.ACTION_SETTINGS), allowed)

        // Default SMS app
        runCatching { Telephony.Sms.getDefaultSmsPackage(context) }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?.let { allowed.add(it) }
        resolveDefault(
            pm,
            Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")),
            allowed
        )

        // Phone dialer & emergency calls
        val telecom = context.getSystemService(TelecomManager::class.java)
        runCatching { telecom?.defaultDialerPackage }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?.let { allowed.add(it) }
        resolveDefault(pm, Intent(Intent.ACTION_DIAL), allowed)
        resolveMatching(pm, Intent("android.intent.action.DIAL_EMERGENCY"), allowed)

        // Launchers
        resolveMatching(
            pm,
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            allowed
        )

        // Keyboards (IMEs)
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.enabledInputMethodList?.forEach { allowed.add(it.packageName) }
        imm?.inputMethodList?.forEach { allowed.add(it.packageName) }

        // Payment apps & NFC tap-to-pay services resolved from Android OS (never hardcoded guesses).
        resolveMatching(pm, Intent(Intent.ACTION_VIEW, Uri.parse("upi://pay")), allowed)
        resolveMatchingServices(pm, Intent("android.nfc.cardemulation.action.HOST_APDU_SERVICE"), allowed)

        return allowed
    }

    /**
     * Packages additionally allowed while the user is actively capturing/picking proof (Stage 6).
     */
    fun resolveProofUploadTemporary(context: Context): Set<String> {
        val pm = context.packageManager
        val allowed = LinkedHashSet<String>()
        allowed.add("com.android.documentsui")
        allowed.add("com.google.android.documentsui")
        resolveMatching(pm, Intent(MediaStore.ACTION_IMAGE_CAPTURE), allowed)
        resolveMatching(pm, Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/pdf"), allowed)
        resolveMatching(pm, Intent(Intent.ACTION_CHOOSER), allowed)
        return allowed
    }

    fun resolveLaunchers(context: Context): Set<String> {
        val pm = context.packageManager
        val launchers = LinkedHashSet<String>()
        resolveMatching(
            pm,
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            launchers
        )
        return launchers
    }

    private fun resolveDefaultAndMatching(
        pm: PackageManager,
        intent: Intent,
        out: MutableSet<String>
    ) {
        resolveDefault(pm, intent, out)
        resolveMatching(pm, intent, out)
    }

    private fun resolveDefault(
        pm: PackageManager,
        intent: Intent,
        out: MutableSet<String>
    ) {
        runCatching {
            pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
                ?.activityInfo
                ?.packageName
        }.getOrNull()?.let { out.add(it) }
    }

    private fun resolveMatching(
        pm: PackageManager,
        intent: Intent,
        out: MutableSet<String>
    ) {
        runCatching {
            pm.queryIntentActivities(intent, 0).forEach { info ->
                info.activityInfo?.packageName?.let { out.add(it) }
            }
        }
    }

    private fun resolveMatchingServices(
        pm: PackageManager,
        intent: Intent,
        out: MutableSet<String>
    ) {
        runCatching {
            pm.queryIntentServices(intent, 0).forEach { info ->
                info.serviceInfo?.packageName?.let { out.add(it) }
            }
        }
    }
}
