package com.krushi.systemd

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.krushi.systemd.data.local.LockInDatabase
import com.krushi.systemd.data.model.MonitorDecision
import com.krushi.systemd.data.model.RuleMode
import com.krushi.systemd.data.model.RuleUpdateOutcome
import com.krushi.systemd.data.repository.LockInRepository
import com.krushi.systemd.timer.DeviceClock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

private class Stage4Clock(
    var epochMs: Long = 10_000_000L,
    var elapsedMs: Long = 100_000L,
    var boot: Int = 2
) : DeviceClock {
    override fun nowEpochMs(): Long = epochMs
    override fun nowElapsedMs(): Long = elapsedMs
    override fun bootCount(): Int = boot
}

@RunWith(AndroidJUnit4::class)
class Stage4InstrumentedTest {

    @Test
    fun roomMigration3To4AddsPendingRuleAndEmergencyBootColumns() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dbName = "lockin_mig_3_4.db"
        context.deleteDatabase(dbName)

        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE IF NOT EXISTS `tasks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `createdDate` TEXT NOT NULL, `selectedForSession` INTEGER NOT NULL, `isDone` INTEGER NOT NULL, `completedDate` TEXT, `sortOrder` INTEGER NOT NULL)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `app_rules` (`packageName` TEXT NOT NULL, `appName` TEXT NOT NULL, `blacklisted` INTEGER NOT NULL, `whitelisted` INTEGER NOT NULL, `updatedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`packageName`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `app_settings` (`id` INTEGER NOT NULL, `ruleMode` TEXT NOT NULL, `dailyLimitMinutes` INTEGER NOT NULL, `demoMode` INTEGER NOT NULL, `studentName` TEXT NOT NULL, `parentPhone` TEXT NOT NULL, `parentAlertsEnabled` INTEGER NOT NULL, `parentSmsSubscriptionId` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `timer_state` (`id` INTEGER NOT NULL, `isSessionActive` INTEGER NOT NULL, `presetMinutes` INTEGER NOT NULL, `totalFocusDurationMs` INTEGER NOT NULL, `demoModeAtStart` INTEGER NOT NULL, `sessionStartEpochMs` INTEGER NOT NULL, `sessionEndEpochMs` INTEGER NOT NULL, `sessionEndElapsedRealtimeMs` INTEGER NOT NULL, `focusedAccumulatedMs` INTEGER NOT NULL, `isOnBreak` INTEGER NOT NULL, `breakEndEpochMs` INTEGER NOT NULL, `breakEndElapsedRealtimeMs` INTEGER NOT NULL, `pausedFocusRemainingMs` INTEGER NOT NULL, `breaksRemaining` INTEGER NOT NULL, `breakLengthMinutes` INTEGER NOT NULL, `breakDurationMs` INTEGER NOT NULL, `savedBootCount` INTEGER NOT NULL, `allowedStudyAppPackage` TEXT, `allowedStudyAppLabel` TEXT, `isStrictMode` INTEGER NOT NULL, `isPaused` INTEGER NOT NULL, `lastCompletedScheduledEpochMs` INTEGER NOT NULL, `lastCompletedActualEpochMs` INTEGER NOT NULL, `emergencyExitUntilEpochMs` INTEGER NOT NULL, `emergencyExitUntilElapsedMs` INTEGER NOT NULL, `emergencyCooldownUntilEpochMs` INTEGER NOT NULL, `emergencyCooldownUntilElapsedMs` INTEGER NOT NULL, `lastSmsEpochMs` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `daily_usage` (`date` TEXT NOT NULL, `usedBlockedMs` INTEGER NOT NULL, `overtimeMs` INTEGER NOT NULL, `unlockedAnyway` INTEGER NOT NULL, `smsSent` INTEGER NOT NULL, PRIMARY KEY(`date`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `proof_records` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `taskId` INTEGER, `taskTitle` TEXT NOT NULL, `sha256` TEXT NOT NULL, `perceptualHash` INTEGER, `sourceType` TEXT NOT NULL, `verifiedAtEpochMs` INTEGER NOT NULL)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `focus_session_logs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `date` TEXT NOT NULL, `startedAtEpochMs` INTEGER NOT NULL, `endedAtEpochMs` INTEGER NOT NULL, `focusedDurationMs` INTEGER NOT NULL, `completed` INTEGER NOT NULL, `endedByProof` INTEGER NOT NULL, `endedByEmergencyExit` INTEGER NOT NULL)")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        val v3Helper = FrameworkSQLiteOpenHelperFactory().create(config)
        v3Helper.writableDatabase.insert("app_settings", SQLiteDatabase.CONFLICT_REPLACE, ContentValues().apply {
            put("id", 1)
            put("ruleMode", "BLACKLIST")
            put("dailyLimitMinutes", 45)
            put("demoMode", 0)
            put("studentName", "")
            put("parentPhone", "")
            put("parentAlertsEnabled", 0)
            put("parentSmsSubscriptionId", -1)
        })
        v3Helper.close()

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
                val settings = migrated.ruleDao().getSettings()
                assertNotNull(settings)
                assertEquals(45, settings!!.dailyLimitMinutes)
                assertEquals(RuleMode.BLACKLIST, settings.ruleMode)
            }
        } finally {
            migrated.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun exhaustedDailyLimitDefersLooseningUntilNextDayAndEmergencyExitUnlocksFiveMinutes() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LockInDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val clock = Stage4Clock()
        var currentDate = "2026-12-13"
        val repo = LockInRepository(db, clock) { currentDate }

        try {
            repo.ensureDefaults()
            assertEquals(RuleUpdateOutcome.APPLIED_NOW, repo.setDailyLimitMinutesWithOutcome(30))
            assertEquals(
                RuleUpdateOutcome.APPLIED_NOW,
                repo.setAppBlockedWithOutcome("com.instagram.android", "Instagram", true, emptySet())
            )

            // Use 30m limit -> hits limit and shows Limit Reached
            val reachedDecision = repo.evaluateForegroundAndRecordUsage(
                foregroundPackage = "com.instagram.android",
                foregroundHasLauncherIcon = true,
                alwaysAllowedPackages = emptySet(),
                attributionDeltasMs = mapOf("com.instagram.android" to 30 * 60_000L)
            )
            assertTrue(reachedDecision is MonitorDecision.ShowLimitReached)

            // Turning daily limit off or unblocking Instagram after limit is deferred to tomorrow
            assertEquals(RuleUpdateOutcome.DEFERRED_UNTIL_TOMORROW, repo.setDailyLimitMinutesWithOutcome(0))
            assertEquals(
                RuleUpdateOutcome.DEFERRED_UNTIL_TOMORROW,
                repo.setAppBlockedWithOutcome("com.instagram.android", "Instagram", false, emptySet())
            )
            // Today still blocks Instagram
            assertTrue(repo.isPackageBlocked("com.instagram.android", emptySet(), hasLauncherIcon = true))

            // Emergency exit gives 5m temporary unlock on Limit Reached screen
            val exitStatus = repo.triggerEmergencyExit()
            assertTrue(exitStatus.isUnlocked)
            val duringUnlock = repo.evaluateForegroundAndRecordUsage(
                foregroundPackage = "com.instagram.android",
                foregroundHasLauncherIcon = true,
                alwaysAllowedPackages = emptySet(),
                attributionDeltasMs = mapOf("com.instagram.android" to 5_000L)
            )
            assertTrue(duringUnlock is MonitorDecision.AllowUnmonitored)

            // Advance to next day: deferred rules take effect
            currentDate = "2026-12-14"
            assertTrue(repo.promotePendingRulesIfNeeded())
            val settingsNextDay = repo.getSettings()
            assertEquals(0, settingsNextDay.dailyLimitMinutes)
            assertFalse(repo.isPackageBlocked("com.instagram.android", emptySet(), hasLauncherIcon = true))
        } finally {
            db.close()
        }
    }

    @Test
    fun strictSessionEmergencyExitLogsIncompleteAndPausedNormalRemainsLocked() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LockInDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val clock = Stage4Clock()
        val repo = LockInRepository(db, clock) { "2026-12-13" }

        try {
            repo.ensureDefaults()
            repo.setAppBlocked("com.instagram.android", "Instagram", true, emptySet())

            // Normal paused mode still locks blocked apps
            repo.startFocusSession(25, 0, 0, null, null, isStrictMode = false)
            clock.epochMs += 30_000L
            clock.elapsedMs += 30_000L
            repo.pauseFocus()
            val decisionPaused = repo.evaluateForegroundAndRecordUsage(
                foregroundPackage = "com.instagram.android",
                foregroundHasLauncherIcon = true,
                alwaysAllowedPackages = emptySet(),
                attributionDeltasMs = emptyMap()
            )
            assertTrue(decisionPaused is MonitorDecision.ShowFocusLock)

            // Emergency exit from Strict session clears active session and logs incomplete
            repo.triggerEmergencyExit()
            clock.epochMs += 11 * 60_000L
            clock.elapsedMs += 11 * 60_000L
            repo.startFocusSession(25, 0, 0, null, null, isStrictMode = true)
            clock.epochMs += 60_000L
            clock.elapsedMs += 60_000L
            val afterExit = repo.triggerEmergencyExit()
            assertTrue(afterExit.isUnlocked)
            assertFalse(repo.getTimerState().isSessionActive)

            val logs = db.stateDao().observeSessionLogs().first()
            assertEquals(2, logs.size)
            assertTrue(logs.all { !it.completed && it.endedByEmergencyExit })
        } finally {
            db.close()
        }
    }
}
