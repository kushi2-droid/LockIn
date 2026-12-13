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
                alwaysAllowedPackages = alwaysAllowed,
                hasLauncherIcon = true
            )
        )
        assertFalse(
            RuleEngine.isAppBlocked(
                packageName = "com.instagram.android",
                mode = RuleMode.BLACKLIST,
                rule = AppRuleEntity("com.instagram.android", "Instagram", blacklisted = false, whitelisted = true),
                alwaysAllowedPackages = alwaysAllowed,
                hasLauncherIcon = true
            )
        )
        assertTrue(
            RuleEngine.isAppBlocked(
                packageName = "com.instagram.android",
                mode = RuleMode.BLACKLIST,
                rule = AppRuleEntity("com.instagram.android", "Instagram", blacklisted = true, whitelisted = false),
                alwaysAllowedPackages = alwaysAllowed,
                hasLauncherIcon = true
            )
        )
    }

    @Test
    fun whitelistModeBlocksAppsWithLauncherIconIncludingNewInstalls() {
        // Existing unconfigured launcher app starts blocked
        assertTrue(
            RuleEngine.isAppBlocked(
                packageName = "com.instagram.android",
                mode = RuleMode.WHITELIST,
                rule = null,
                alwaysAllowedPackages = alwaysAllowed,
                hasLauncherIcon = true
            )
        )
        // Newly installed app with a launcher icon (never seen in DB) also starts blocked
        assertTrue(
            RuleEngine.isAppBlocked(
                packageName = "com.example.installedlater",
                mode = RuleMode.WHITELIST,
                rule = null,
                alwaysAllowedPackages = alwaysAllowed,
                hasLauncherIcon = true
            )
        )
        // Explicitly turning switch OFF (whitelisted = true) allows it
        assertFalse(
            RuleEngine.isAppBlocked(
                packageName = "com.classroom.app",
                mode = RuleMode.WHITELIST,
                rule = AppRuleEntity("com.classroom.app", "Classroom", blacklisted = false, whitelisted = true),
                alwaysAllowedPackages = alwaysAllowed,
                hasLauncherIcon = true
            )
        )
    }

    @Test
    fun whitelistModeNeverBlocksSystemComponentsWithoutLauncherIcon() {
        val systemComponents = listOf(
            "com.android.systemui",
            "com.google.android.permissioncontroller",
            "com.android.permissioncontroller",
            "android"
        )
        systemComponents.forEach { pkg ->
            assertFalse(
                "Expected $pkg without launcher icon not to be blocked in Whitelist mode",
                RuleEngine.isAppBlocked(
                    packageName = pkg,
                    mode = RuleMode.WHITELIST,
                    rule = null,
                    alwaysAllowedPackages = alwaysAllowed,
                    hasLauncherIcon = false
                )
            )
            assertFalse(
                "Expected $pkg without launcher icon not to be blocked in Blacklist mode",
                RuleEngine.isAppBlocked(
                    packageName = pkg,
                    mode = RuleMode.BLACKLIST,
                    rule = AppRuleEntity(pkg, pkg, blacklisted = true, whitelisted = false),
                    alwaysAllowedPackages = alwaysAllowed,
                    hasLauncherIcon = false
                )
            )
        }
    }

    @Test
    fun alwaysAllowedPackagesAreNeverBlockedInEitherMode() {
        alwaysAllowed.forEach { pkg ->
            val hostileRule = AppRuleEntity(pkg, pkg, blacklisted = true, whitelisted = false)
            assertFalse(RuleEngine.isAppBlocked(pkg, RuleMode.BLACKLIST, hostileRule, alwaysAllowed, hasLauncherIcon = true))
            assertFalse(RuleEngine.isAppBlocked(pkg, RuleMode.WHITELIST, hostileRule, alwaysAllowed, hasLauncherIcon = true))
            assertFalse(RuleEngine.isAppBlocked(pkg, RuleMode.WHITELIST, null, alwaysAllowed, hasLauncherIcon = true))
        }
    }
}
