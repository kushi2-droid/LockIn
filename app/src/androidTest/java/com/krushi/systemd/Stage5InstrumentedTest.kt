package com.krushi.systemd

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.data.local.LockInDatabase
import com.krushi.systemd.data.model.MonitorDecision
import com.krushi.systemd.data.model.OvertimeLogic
import com.krushi.systemd.data.model.RuleUpdateOutcome
import com.krushi.systemd.data.repository.LockInRepository
import com.krushi.systemd.timer.DeviceClock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

private class Stage5Clock(
    var epochMs: Long = 100_000_000L,
    var elapsedMs: Long = 500_000L,
    var boot: Int = 2
) : DeviceClock {
    override fun nowEpochMs(): Long = epochMs
    override fun nowElapsedMs(): Long = elapsedMs
    override fun bootCount(): Int = boot
}

@RunWith(AndroidJUnit4::class)
class Stage5InstrumentedTest {

    @Test
    fun roomMigration4To5PreservesSettingsAndAddsStage5Columns() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dbName = "lockin_mig_4_5.db"
        context.deleteDatabase(dbName)

        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE IF NOT EXISTS `tasks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `createdDate` TEXT NOT NULL, `selectedForSession` INTEGER NOT NULL, `isDone` INTEGER NOT NULL, `completedDate` TEXT, `sortOrder` INTEGER NOT NULL)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `app_rules` (`packageName` TEXT NOT NULL, `appName` TEXT NOT NULL, `blacklisted` INTEGER NOT NULL, `whitelisted` INTEGER NOT NULL, `pendingBlacklisted` INTEGER, `pendingWhitelisted` INTEGER, `updatedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`packageName`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `app_settings` (`id` INTEGER NOT NULL, `ruleMode` TEXT NOT NULL, `dailyLimitMinutes` INTEGER NOT NULL, `deferredRuleEffectiveDate` TEXT, `pendingRuleModeName` TEXT, `pendingDailyLimitMinutes` INTEGER, `demoMode` INTEGER NOT NULL, `studentName` TEXT NOT NULL, `parentPhone` TEXT NOT NULL, `parentAlertsEnabled` INTEGER NOT NULL, `parentSmsSubscriptionId` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `timer_state` (`id` INTEGER NOT NULL, `isSessionActive` INTEGER NOT NULL, `presetMinutes` INTEGER NOT NULL, `totalFocusDurationMs` INTEGER NOT NULL, `demoModeAtStart` INTEGER NOT NULL, `sessionStartEpochMs` INTEGER NOT NULL, `sessionEndEpochMs` INTEGER NOT NULL, `sessionEndElapsedRealtimeMs` INTEGER NOT NULL, `focusedAccumulatedMs` INTEGER NOT NULL, `isOnBreak` INTEGER NOT NULL, `breakEndEpochMs` INTEGER NOT NULL, `breakEndElapsedRealtimeMs` INTEGER NOT NULL, `pausedFocusRemainingMs` INTEGER NOT NULL, `breaksRemaining` INTEGER NOT NULL, `breakLengthMinutes` INTEGER NOT NULL, `breakDurationMs` INTEGER NOT NULL, `savedBootCount` INTEGER NOT NULL, `allowedStudyAppPackage` TEXT, `allowedStudyAppLabel` TEXT, `isStrictMode` INTEGER NOT NULL, `isPaused` INTEGER NOT NULL, `lastCompletedScheduledEpochMs` INTEGER NOT NULL, `lastCompletedActualEpochMs` INTEGER NOT NULL, `emergencyExitUntilEpochMs` INTEGER NOT NULL, `emergencyExitUntilElapsedMs` INTEGER NOT NULL, `emergencyCooldownUntilEpochMs` INTEGER NOT NULL, `emergencyCooldownUntilElapsedMs` INTEGER NOT NULL, `emergencyBootCount` INTEGER NOT NULL, `lastSmsEpochMs` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `daily_usage` (`date` TEXT NOT NULL, `usedBlockedMs` INTEGER NOT NULL, `overtimeMs` INTEGER NOT NULL, `unlockedAnyway` INTEGER NOT NULL, `smsSent` INTEGER NOT NULL, PRIMARY KEY(`date`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `proof_records` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `taskId` INTEGER, `taskTitle` TEXT NOT NULL, `sha256` TEXT NOT NULL, `perceptualHash` INTEGER, `sourceType` TEXT NOT NULL, `verifiedAtEpochMs` INTEGER NOT NULL)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `focus_session_logs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `date` TEXT NOT NULL, `startedAtEpochMs` INTEGER NOT NULL, `endedAtEpochMs` INTEGER NOT NULL, `focusedDurationMs` INTEGER NOT NULL, `completed` INTEGER NOT NULL, `endedByProof` INTEGER NOT NULL, `endedByEmergencyExit` INTEGER NOT NULL)")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        val v4Helper = FrameworkSQLiteOpenHelperFactory().create(config)
        v4Helper.writableDatabase.insert("app_settings", SQLiteDatabase.CONFLICT_REPLACE, ContentValues().apply {
            put("id", 1)
            put("ruleMode", "BLACKLIST")
            put("dailyLimitMinutes", 30)
            put("demoMode", 1)
            put("studentName", "Krushi")
            put("parentPhone", "+910000000001")
            put("parentAlertsEnabled", 1)
            put("parentSmsSubscriptionId", 2)
        })
        v4Helper.writableDatabase.insert("timer_state", SQLiteDatabase.CONFLICT_REPLACE, ContentValues().apply {
            put("id", 1)
            put("isSessionActive", 0)
            put("presetMinutes", 25)
            put("totalFocusDurationMs", 0L)
            put("demoModeAtStart", 0)
            put("sessionStartEpochMs", 0L)
            put("sessionEndEpochMs", 0L)
            put("sessionEndElapsedRealtimeMs", 0L)
            put("focusedAccumulatedMs", 0L)
            put("isOnBreak", 0)
            put("breakEndEpochMs", 0L)
            put("breakEndElapsedRealtimeMs", 0L)
            put("pausedFocusRemainingMs", 0L)
            put("breaksRemaining", 0)
            put("breakLengthMinutes", 0)
            put("breakDurationMs", 0L)
            put("savedBootCount", -1)
            put("isStrictMode", 0)
            put("isPaused", 0)
            put("lastCompletedScheduledEpochMs", 0L)
            put("lastCompletedActualEpochMs", 0L)
            put("emergencyExitUntilEpochMs", 0L)
            put("emergencyExitUntilElapsedMs", 0L)
            put("emergencyCooldownUntilEpochMs", 0L)
            put("emergencyCooldownUntilElapsedMs", 0L)
            put("emergencyBootCount", -1)
            put("lastSmsEpochMs", 12345L)
        })
        v4Helper.close()

        val migrated = Room.databaseBuilder(context, LockInDatabase::class.java, dbName)
            .addMigrations(
                LockInDatabase.MIGRATION_1_2,
                LockInDatabase.MIGRATION_2_3,
                LockInDatabase.MIGRATION_3_4,
                LockInDatabase.MIGRATION_4_5,
                LockInDatabase.MIGRATION_5_6,
                LockInDatabase.MIGRATION_6_7
            )
            .allowMainThreadQueries()
            .build()

        try {
            runBlocking {
                val repo = LockInRepository(migrated, Stage5Clock()) { "2026-12-13" }
                repo.ensureDefaults()
                val settings = repo.getSettings()
                assertEquals("Krushi", settings.studentName)
                assertEquals("+910000000001", settings.parentPhone)
                assertFalse(settings.parentAlertsEnabled)
                assertEquals("", settings.lastSmsStatus)

                val timer = migrated.stateDao().getTimerState()!!
                assertEquals(12345L, timer.lastSmsEpochMs)
            }
        } finally {
            migrated.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun overtimeLocksAtTenMinutesAndMarksSmsSentOnlyWhenConfirmed() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LockInDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val clock = Stage5Clock()
        val repo = LockInRepository(db, clock) { "2026-12-13" }

        try {
            repo.ensureDefaults()
            repo.setDailyLimitMinutes(30)
            repo.setAppBlocked("com.instagram.android", "Instagram", true, emptySet())
            repo.saveParentAlertSettings(
                studentName = "Student",
                parentPhone = "+910000000010",
                demoPhone = "",
                parentAlertsEnabled = true,
                parentSmsSubscriptionId = 1
            )

            // Debug build enables Demo toggle, then switches back to normal 30m limit
            repo.setDemoMode(true)
            assertTrue(repo.getSettings().demoMode)
            repo.setDemoMode(false)
            assertFalse(repo.getSettings().demoMode)

            // Exhaust 30m limit, unlock anyway, reach 8m overtime warning
            repo.evaluateForegroundAndRecordUsage(
                foregroundPackage = "com.instagram.android",
                foregroundHasLauncherIcon = true,
                alwaysAllowedPackages = emptySet(),
                attributionDeltasMs = mapOf("com.instagram.android" to 30 * 60_000L)
            )
            repo.unlockDailyLimitAnyway()

            val warnDecision = repo.evaluateForegroundAndRecordUsage(
                foregroundPackage = "com.instagram.android",
                foregroundHasLauncherIcon = true,
                alwaysAllowedPackages = emptySet(),
                attributionDeltasMs = mapOf("com.instagram.android" to SystemDConfig.OVERTIME_WARNING_MS)
            ) as MonitorDecision.AllowOvertimeUnlocked
            assertTrue(warnDecision.warningState.isOvertimeWarningActive)
            assertTrue(warnDecision.warningState.showSmsCountdown)

            // Reach 10m overtime -> hard lock + SMS eligible, not marked sent until confirmed
            val lockDecision = repo.evaluateForegroundAndRecordUsage(
                foregroundPackage = "com.instagram.android",
                foregroundHasLauncherIcon = true,
                alwaysAllowedPackages = emptySet(),
                attributionDeltasMs = mapOf("com.instagram.android" to 2 * 60_000L)
            ) as MonitorDecision.ShowLimitReached
            assertFalse(lockDecision.allowUnlockAnyway)
            assertTrue(lockDecision.shouldAttemptSms)

            val req = repo.tryAcquireSmsDispatch()
            assertNotNull(req)
            assertEquals("+910000000010", req!!.phoneNumber)
            assertFalse(req.isDemo)
            assertFalse(repo.observeDailyUsage("2026-12-13").first().smsSent)

            repo.recordSmsSendConfirmed(isDemo = false, confirmedEpochMs = clock.epochMs)
            assertTrue(repo.observeDailyUsage("2026-12-13").first().smsSent)
            assertEquals(OvertimeLogic.SMS_STATUS_SENT, repo.getSettings().lastSmsStatus)
            assertNull(repo.tryAcquireSmsDispatch())
        } finally {
            db.close()
        }
    }

    @Test
    fun failedSmsDoesNotStartCooldownAndFocusSessionFreezesParentSettings() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LockInDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val clock = Stage5Clock()
        val repo = LockInRepository(db, clock) { "2026-12-13" }

        try {
            repo.ensureDefaults()
            repo.setDailyLimitMinutes(30)
            repo.setAppBlocked("com.instagram.android", "Instagram", true, emptySet())
            repo.saveParentAlertSettings(
                studentName = "Student",
                parentPhone = "+910000000011",
                demoPhone = "",
                parentAlertsEnabled = true,
                parentSmsSubscriptionId = 1
            )
            repo.evaluateForegroundAndRecordUsage(
                foregroundPackage = "com.instagram.android",
                foregroundHasLauncherIcon = true,
                alwaysAllowedPackages = emptySet(),
                attributionDeltasMs = mapOf("com.instagram.android" to 30 * 60_000L)
            )
            repo.unlockDailyLimitAnyway()
            repo.evaluateForegroundAndRecordUsage(
                foregroundPackage = "com.instagram.android",
                foregroundHasLauncherIcon = true,
                alwaysAllowedPackages = emptySet(),
                attributionDeltasMs = mapOf("com.instagram.android" to SystemDConfig.PARENT_SMS_TRIGGER_MS)
            )

            val dispatch = repo.tryAcquireSmsDispatch()
            assertNotNull(dispatch)
            repo.recordSmsSendFailed(isDemo = false, reason = "Radio off", atEpochMs = clock.epochMs)
            assertFalse(repo.observeDailyUsage("2026-12-13").first().smsSent)
            assertEquals(OvertimeLogic.SMS_STATUS_FAILED, repo.getSettings().lastSmsStatus)
            assertEquals("Radio off", repo.getSettings().lastSmsStatusDetail)
            assertEquals(0L, repo.getTimerState().lastSmsEpochMs)

            repo.startFocusSession(25, 0, 0, null, null)
            assertEquals(
                RuleUpdateOutcome.BLOCKED_BY_SESSION,
                repo.saveParentAlertSettings("Other", "123", "", false, -1)
            )
        } finally {
            db.close()
        }
    }
}
