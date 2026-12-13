package com.krushi.systemd.data.model

import com.krushi.systemd.data.local.entity.AppRuleEntity

enum class RuleMode {
    BLACKLIST,
    WHITELIST
}

/**
 * Pure blocking-rule evaluator shared across UI switches, Stage 3/4 enforcement, and JVM tests.
 */
object RuleEngine {

    /**
     * Returns true when [packageName] is blocked under [mode].
     * Non-launcher system components ([hasLauncherIcon] == false) and always-allowed packages
     * (LockIn, Settings, default SMS, dialer, launcher, keyboards) are never blocked.
     * In WHITELIST mode, any launchable non-exempt app starts blocked (including newly installed
     * apps with null rule) until explicitly whitelisted (switch turned OFF).
     * In BLACKLIST mode, every app starts allowed until explicitly blacklisted (switch turned ON).
     */
    fun isAppBlocked(
        packageName: String,
        mode: RuleMode,
        rule: AppRuleEntity?,
        alwaysAllowedPackages: Set<String>,
        hasLauncherIcon: Boolean
    ): Boolean {
        if (!hasLauncherIcon) return false
        if (alwaysAllowedPackages.contains(packageName)) return false
        return when (mode) {
            RuleMode.BLACKLIST -> rule?.blacklisted == true
            RuleMode.WHITELIST -> rule?.whitelisted != true
        }
    }
}
