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
            put("demoMode", 0)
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
                LockInDatabase.MIGRATION_4_5
            )
            .allowMainThreadQueries()
            .build()

        try {
            runBlocking {
                val settings = migrated.ruleDao().getSettings()!!
                assertEquals("Krushi", settings.studentName)
                assertEquals("+910000000001", settings.parentPhone)
                assertEquals("", settings.demoPhone)
                assertEquals("", settings.lastSmsStatus)
                assertEquals("", settings.demoLastSmsStatus)

                val timer = migrated.stateDao().getTimerState()!!
                assertEquals(12345L, timer.lastSmsEpochMs)
                assertEquals(0L, timer.demoUsedBlockedMs)
                assertEquals(0L, timer.demoOvertimeMs)
                assertFalse(timer.demoUnlockedAnyway)
                assertFalse(timer.demoSmsSent)
            }
        } finally {
            migrated.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun demoModeIsolatesCountersAndSmsStatusAndResetsOnEnable() = runBlocking {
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
                demoPhone = "+910000000020",
                parentAlertsEnabled = true,
                parentSmsSubscriptionId = 1
            )

            // Real mode accumulates 12s usage first
            repo.evaluateForegroundAndRecordUsage(
                foregroundPackage = "com.instagram.android",
                foregroundHasLauncherIcon = true,
                alwaysAllowedPackages = emptySet(),
                attributionDeltasMs = mapOf("com.instagram.android" to 12_000L)
            )
            assertEquals(12_000L, repo.observeDailyUsage("2026-12-13").first().usedBlockedMs)

            // Turn Demo mode ON -> starts clean at 0 without changing real usage
            repo.setDemoMode(true)
            assertEquals(0L, repo.observeDailyUsage("2026-12-13").first().usedBlockedMs)

            // Reach 20s Demo limit, unlock anyway, count 20s Demo overtime, send & confirm Demo SMS
            repo.evaluateForegroundAndRecordUsage(
                foregroundPackage = "com.instagram.android",
                foregroundHasLauncherIcon = true,
                alwaysAllowedPackages = emptySet(),
                attributionDeltasMs = mapOf("com.instagram.android" to SystemDConfig.DEMO_DAILY_LIMIT_MS)
            )
            repo.unlockDailyLimitAnyway()
            val overtimeDecision = repo.evaluateForegroundAndRecordUsage(
                foregroundPackage = "com.instagram.android",
                foregroundHasLauncherIcon = true,
                alwaysAllowedPackages = emptySet(),
                attributionDeltasMs = mapOf("com.instagram.android" to SystemDConfig.DEMO_PARENT_SMS_TRIGGER_MS)
            ) as MonitorDecision.ShowLimitReached
            assertFalse(overtimeDecision.allowUnlockAnyway)
            assertTrue(overtimeDecision.shouldAttemptSms)

            val req = repo.tryAcquireSmsDispatch()
            assertNotNull(req)
            assertEquals("+910000000020", req!!.phoneNumber)
            assertTrue(req.isDemo)
            assertFalse(repo.observeDailyUsage("2026-12-13").first().smsSent)

            repo.recordSmsSendConfirmed(isDemo = true, confirmedEpochMs = clock.epochMs)
            assertTrue(repo.observeDailyUsage("2026-12-13").first().smsSent)
            assertEquals(OvertimeLogic.SMS_STATUS_SENT, repo.getSettings().demoLastSmsStatus)

            // Switching Demo OFF leaves real counters & real SMS cooldown completely clean
            repo.setDemoMode(false)
            val realUsage = repo.observeDailyUsage("2026-12-13").first()
            assertEquals(12_000L, realUsage.usedBlockedMs)
            assertEquals(0L, realUsage.overtimeMs)
            assertFalse(realUsage.unlockedAnyway)
            assertFalse(realUsage.smsSent)
            assertEquals(0L, repo.getTimerState().lastSmsEpochMs)

            // Turning Demo ON again resets every Demo counter and Demo SMS status
            repo.setDemoMode(true)
            val resetDemoUsage = repo.observeDailyUsage("2026-12-13").first()
            assertEquals(0L, resetDemoUsage.usedBlockedMs)
            assertEquals(0L, resetDemoUsage.overtimeMs)
            assertFalse(resetDemoUsage.unlockedAnyway)
            assertFalse(resetDemoUsage.smsSent)
            assertEquals(OvertimeLogic.SMS_STATUS_NONE, repo.getSettings().demoLastSmsStatus)
        } finally {
            db.close()
        }
    }

    @Test
    fun failedSmsDoesNotStartCooldownAndDemoRefusesParentNumber() = runBlocking {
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
            repo.setDemoMode(true)

            // Matching parent & demo numbers must block Demo dispatch
            repo.saveParentAlertSettings(
                studentName = "Student",
                parentPhone = "+91 98765 00001",
                demoPhone = "9876500001",
                parentAlertsEnabled = true,
                parentSmsSubscriptionId = 1
            )
            repo.evaluateForegroundAndRecordUsage(
                foregroundPackage = "com.instagram.android",
                foregroundHasLauncherIcon = true,
                alwaysAllowedPackages = emptySet(),
                attributionDeltasMs = mapOf("com.instagram.android" to SystemDConfig.DEMO_DAILY_LIMIT_MS)
            )
            repo.unlockDailyLimitAnyway()
            repo.evaluateForegroundAndRecordUsage(
                foregroundPackage = "com.instagram.android",
                foregroundHasLauncherIcon = true,
                alwaysAllowedPackages = emptySet(),
                attributionDeltasMs = mapOf("com.instagram.android" to SystemDConfig.DEMO_PARENT_SMS_TRIGGER_MS)
            )
            assertNull(repo.tryAcquireSmsDispatch())

            // Update to distinct demo number and simulate failed carrier delivery
            repo.saveParentAlertSettings(
                studentName = "Student",
                parentPhone = "+91 98765 00001",
                demoPhone = "+91 98765 00002",
                parentAlertsEnabled = true,
                parentSmsSubscriptionId = 1
            )
            val dispatch = repo.tryAcquireSmsDispatch()
            assertNotNull(dispatch)
            assertEquals("+91 98765 00002", dispatch!!.phoneNumber)

            repo.recordSmsSendFailed(isDemo = true, reason = "Radio off", atEpochMs = clock.epochMs)
            assertFalse(repo.observeDailyUsage("2026-12-13").first().smsSent)
            assertEquals(OvertimeLogic.SMS_STATUS_FAILED, repo.getSettings().demoLastSmsStatus)
            assertEquals("Radio off", repo.getSettings().demoLastSmsStatusDetail)
            assertEquals(0L, repo.getTimerState().demoLastSmsEpochMs)

            // Focus session freezes parent alert edits
            repo.startFocusSession(25, 0, 0, null, null)
            assertEquals(
                RuleUpdateOutcome.BLOCKED_BY_SESSION,
                repo.saveParentAlertSettings("Other", "123", "456", false, -1)
            )
        } finally {
            db.close()
        }
    }
}
