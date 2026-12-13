package com.krushi.systemd.data.model

import com.krushi.systemd.data.local.entity.AppRuleEntity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppBlockingRuleTest {

    private val alwaysAllowed = setOf(
        "com.krushi.systemd",
        "com.android.settings",
        "com.google.android.apps.messaging",
        "com.google.android.dialer",
        "com.android.launcher3",
        "com.google.android.inputmethod.latin"
    )

    @Test
    fun blacklistModeStartsEveryAppAllowedAndBlocksOnlyToggledOn() {
        assertFalse(
            RuleEngine.isAppBlocked(
                packageName = "com.instagram.android",
                mode = RuleMode.BLACKLIST,
                rule = null,
                alwaysAllowedPackages = alwaysAllowed
            )
        )
        assertFalse(
            RuleEngine.isAppBlocked(
                packageName = "com.instagram.android",
                mode = RuleMode.BLACKLIST,
                rule = AppRuleEntity("com.instagram.android", "Instagram", blacklisted = false, whitelisted = true),
                alwaysAllowedPackages = alwaysAllowed
            )
        )
        assertTrue(
            RuleEngine.isAppBlocked(
                packageName = "com.instagram.android",
                mode = RuleMode.BLACKLIST,
                rule = AppRuleEntity("com.instagram.android", "Instagram", blacklisted = true, whitelisted = false),
                alwaysAllowedPackages = alwaysAllowed
            )
        )
    }

    @Test
    fun whitelistModeStartsEveryAppBlockedIncludingFutureInstalls() {
        // Existing unconfigured app starts blocked
        assertTrue(
            RuleEngine.isAppBlocked(
                packageName = "com.instagram.android",
                mode = RuleMode.WHITELIST,
                rule = null,
                alwaysAllowedPackages = alwaysAllowed
            )
        )
        // App installed later (never seen in DB) also starts blocked
        assertTrue(
            RuleEngine.isAppBlocked(
                packageName = "com.example.installedlater",
                mode = RuleMode.WHITELIST,
                rule = null,
                alwaysAllowedPackages = alwaysAllowed
            )
        )
        // Explicitly turning switch OFF (whitelisted = true) allows it
        assertFalse(
            RuleEngine.isAppBlocked(
                packageName = "com.classroom.app",
                mode = RuleMode.WHITELIST,
                rule = AppRuleEntity("com.classroom.app", "Classroom", blacklisted = false, whitelisted = true),
                alwaysAllowedPackages = alwaysAllowed
            )
        )
    }

    @Test
    fun alwaysAllowedPackagesAreNeverBlockedInEitherMode() {
        alwaysAllowed.forEach { pkg ->
            // Even if a stale DB row marked it blacklisted and unwhitelisted
            val hostileRule = AppRuleEntity(pkg, pkg, blacklisted = true, whitelisted = false)
            assertFalse(RuleEngine.isAppBlocked(pkg, RuleMode.BLACKLIST, hostileRule, alwaysAllowed))
            assertFalse(RuleEngine.isAppBlocked(pkg, RuleMode.WHITELIST, hostileRule, alwaysAllowed))
            assertFalse(RuleEngine.isAppBlocked(pkg, RuleMode.WHITELIST, null, alwaysAllowed))
        }
    }
}
