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
import com.krushi.systemd.data.model.RuleMode
import com.krushi.systemd.data.repository.LockInRepository
import com.krushi.systemd.timer.AndroidDeviceClock
import com.krushi.systemd.timer.DeviceClock
import com.krushi.systemd.timer.FocusEvaluation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

private class FakeDeviceClock(
    var epochMs: Long = 10_000_000L,
    var elapsedMs: Long = 100_000L,
    var boot: Int = 2
) : DeviceClock {
    override fun nowEpochMs(): Long = epochMs
    override fun nowElapsedMs(): Long = elapsedMs
    override fun bootCount(): Int = boot
}

@RunWith(AndroidJUnit4::class)
class Stage3InstrumentedTest {

    @Test
    fun deviceProvidesValidBootCountForRebootDetection() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val bootCount = AndroidDeviceClock(context).bootCount()
        assertTrue("Expected non-negative BOOT_COUNT on device, got $bootCount", bootCount >= 0)
    }

    @Test
    fun roomMigration1To2PreservesTasksAndAppRules() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dbName = "lockin_migration_test.db"
        context.deleteDatabase(dbName)

        // Build v1 schema manually and insert v1 data
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE IF NOT EXISTS `tasks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `createdDate` TEXT NOT NULL, `selectedForSession` INTEGER NOT NULL, `isDone` INTEGER NOT NULL, `completedDate` TEXT, `sortOrder` INTEGER NOT NULL)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `app_rules` (`packageName` TEXT NOT NULL, `appName` TEXT NOT NULL, `blacklisted` INTEGER NOT NULL, `whitelisted` INTEGER NOT NULL, `updatedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`packageName`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `app_settings` (`id` INTEGER NOT NULL, `ruleMode` TEXT NOT NULL, `dailyLimitMinutes` INTEGER NOT NULL, `demoMode` INTEGER NOT NULL, `studentName` TEXT NOT NULL, `parentPhone` TEXT NOT NULL, `parentAlertsEnabled` INTEGER NOT NULL, `parentSmsSubscriptionId` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `timer_state` (`id` INTEGER NOT NULL, `isSessionActive` INTEGER NOT NULL, `presetMinutes` INTEGER NOT NULL, `sessionStartEpochMs` INTEGER NOT NULL, `sessionEndEpochMs` INTEGER NOT NULL, `sessionEndElapsedRealtimeMs` INTEGER NOT NULL, `focusedAccumulatedMs` INTEGER NOT NULL, `breakEndEpochMs` INTEGER NOT NULL, `breakEndElapsedRealtimeMs` INTEGER NOT NULL, `breaksRemaining` INTEGER NOT NULL, `breakLengthMinutes` INTEGER NOT NULL, `allowedStudyAppPackage` TEXT, `emergencyExitUntilEpochMs` INTEGER NOT NULL, `emergencyExitUntilElapsedMs` INTEGER NOT NULL, `emergencyCooldownUntilEpochMs` INTEGER NOT NULL, `emergencyCooldownUntilElapsedMs` INTEGER NOT NULL, `lastSmsEpochMs` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `daily_usage` (`date` TEXT NOT NULL, `usedBlockedMs` INTEGER NOT NULL, `overtimeMs` INTEGER NOT NULL, `unlockedAnyway` INTEGER NOT NULL, `smsSent` INTEGER NOT NULL, PRIMARY KEY(`date`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `proof_records` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `taskId` INTEGER, `taskTitle` TEXT NOT NULL, `sha256` TEXT NOT NULL, `perceptualHash` INTEGER, `sourceType` TEXT NOT NULL, `verifiedAtEpochMs` INTEGER NOT NULL)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `focus_session_logs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `date` TEXT NOT NULL, `startedAtEpochMs` INTEGER NOT NULL, `endedAtEpochMs` INTEGER NOT NULL, `focusedDurationMs` INTEGER NOT NULL, `completed` INTEGER NOT NULL, `endedByProof` INTEGER NOT NULL, `endedByEmergencyExit` INTEGER NOT NULL)")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        val v1Helper = FrameworkSQLiteOpenHelperFactory().create(config)
        val v1Db = v1Helper.writableDatabase
        v1Db.insert("tasks", SQLiteDatabase.CONFLICT_REPLACE, ContentValues().apply {
            put("title", "Preserved Task")
            put("createdDate", "2026-12-13")
            put("selectedForSession", 1)
            put("isDone", 0)
            put("sortOrder", 100L)
        })
        v1Db.insert("app_rules", SQLiteDatabase.CONFLICT_REPLACE, ContentValues().apply {
            put("packageName", "com.instagram.android")
            put("appName", "Instagram")
            put("blacklisted", 1)
            put("whitelisted", 0)
            put("updatedAtEpochMs", 500L)
        })
        v1Db.insert("timer_state", SQLiteDatabase.CONFLICT_REPLACE, ContentValues().apply {
            put("id", 1)
            put("isSessionActive", 0)
            put("presetMinutes", 25)
            put("sessionStartEpochMs", 0L)
            put("sessionEndEpochMs", 0L)
            put("sessionEndElapsedRealtimeMs", 0L)
            put("focusedAccumulatedMs", 0L)
            put("breakEndEpochMs", 0L)
            put("breakEndElapsedRealtimeMs", 0L)
            put("breaksRemaining", 0)
            put("breakLengthMinutes", 0)
            put("emergencyExitUntilEpochMs", 0L)
            put("emergencyExitUntilElapsedMs", 0L)
            put("emergencyCooldownUntilEpochMs", 0L)
            put("emergencyCooldownUntilElapsedMs", 0L)
            put("lastSmsEpochMs", 0L)
        })
        v1Helper.close()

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
                val tasks = migrated.taskDao().observeTodayTasks("2026-12-13").first()
                assertEquals(listOf("Preserved Task"), tasks.map { it.title })
                val rule = migrated.ruleDao().getRule("com.instagram.android")
                assertNotNull(rule)
                assertTrue(rule!!.blacklisted)
                assertNotNull(migrated.stateDao().getTimerState())
            }
        } finally {
            migrated.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun repositoryFreezesRulesDuringSessionAndLogsScheduledEndOnce() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LockInDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val clock = FakeDeviceClock()
        val repo = LockInRepository(db, clock) { "2026-12-13" }

        try {
            repo.ensureDefaults()
            val started = repo.startFocusSession(
                presetMinutes = 25,
                breakCount = 1,
                breakMinutesEach = 5,
                allowedStudyAppPackage = null,
                allowedStudyAppLabel = null
            )
            assertTrue(started.isSessionActive)

            // Rules, limits, and app toggles are frozen while a session runs
            assertFalse(repo.setRuleMode(RuleMode.WHITELIST))
            assertFalse(repo.setDailyLimitMinutes(60))
            assertFalse(repo.setAppBlocked("com.instagram.android", "Instagram", true, emptySet()))

            // Take a 5-minute break at +60s
            clock.epochMs += 60_000L
            clock.elapsedMs += 60_000L
            val breakEval = repo.startBreak() as FocusEvaluation.Running
            assertTrue(breakEval.snapshot.isOnBreak)
            val expectedScheduledEnd = clock.epochMs + 5 * 60_000L + 24 * 60_000L

            // Simulate waking 4 minutes AFTER scheduled completion
            clock.epochMs = expectedScheduledEnd + 4 * 60_000L
            clock.elapsedMs += 33 * 60_000L

            val firstSync = repo.syncTimerState() as FocusEvaluation.Completed
            assertEquals(expectedScheduledEnd, firstSync.scheduledEndEpochMs)

            // Calling syncTimerState again is idempotent and does not duplicate the log
            val secondSync = repo.syncTimerState()
            assertEquals(FocusEvaluation.Idle, secondSync)

            val logs = db.stateDao().observeSessionLogs().first()
            assertEquals(1, logs.size)
            assertEquals(expectedScheduledEnd, logs[0].endedAtEpochMs)
            assertEquals(25 * 60_000L, logs[0].focusedDurationMs)

            // Rules unlock after completion and completion timing is stored
            assertTrue(repo.setRuleMode(RuleMode.WHITELIST))
            val completedState = repo.getTimerState()
            assertEquals(expectedScheduledEnd, completedState.lastCompletedScheduledEpochMs)
            assertEquals(expectedScheduledEnd + 4 * 60_000L, completedState.lastCompletedActualEpochMs)
        } finally {
            db.close()
        }
    }

    @Test
    fun strictAndNormalModesEnforcePauseRulesInRepository() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LockInDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val clock = FakeDeviceClock()
        val repo = LockInRepository(db, clock) { "2026-12-13" }

        try {
            repo.ensureDefaults()

            // Normal mode supports pause & resume
            repo.startFocusSession(25, 0, 0, null, null, isStrictMode = false)
            clock.epochMs += 60_000L
            clock.elapsedMs += 60_000L
            val paused = repo.pauseFocus() as FocusEvaluation.Running
            assertTrue(paused.snapshot.isPaused)
            assertFalse(paused.snapshot.isStrictMode)
            assertEquals(24 * 60_000L, paused.snapshot.focusRemainingMs)

            clock.epochMs += 180_000L
            clock.elapsedMs += 180_000L
            val resumed = repo.resumeFocus() as FocusEvaluation.Running
            assertFalse(resumed.snapshot.isPaused)
            assertEquals(24 * 60_000L, resumed.snapshot.focusRemainingMs)

            // Strict mode cannot pause
            repo.startFocusSession(25, 0, 0, null, null, isStrictMode = true)
            clock.epochMs += 60_000L
            clock.elapsedMs += 60_000L
            val afterStrictPause = repo.pauseFocus() as FocusEvaluation.Running
            assertTrue(afterStrictPause.snapshot.isStrictMode)
            assertFalse(afterStrictPause.snapshot.isPaused)
        } finally {
            db.close()
        }
    }
}
