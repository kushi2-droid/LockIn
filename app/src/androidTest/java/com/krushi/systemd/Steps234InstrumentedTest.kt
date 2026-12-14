package com.krushi.systemd

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.krushi.systemd.apps.AlwaysAllowedApps
import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.data.local.LockInDatabase
import com.krushi.systemd.data.model.MonitorDecision
import com.krushi.systemd.data.model.OvertimeLogic
import com.krushi.systemd.data.repository.LockInRepository
import com.krushi.systemd.logging.DebugMonitorLogger
import com.krushi.systemd.monitor.ForegroundEntryEvent
import com.krushi.systemd.sms.ParentSmsSender
import com.krushi.systemd.timer.DeviceClock
import com.krushi.systemd.timer.FocusEvaluation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

private class Steps234Clock(
    var epochMs: Long = 500_000_000L,
    var elapsedMs: Long = 2_000_000L,
    var boot: Int = 7
) : DeviceClock {
    override fun nowEpochMs(): Long = epochMs
    override fun nowElapsedMs(): Long = elapsedMs
    override fun bootCount(): Int = boot
}

@RunWith(AndroidJUnit4::class)
class Steps234InstrumentedTest {

    @Test
    fun migration5To6ResetsParentAlertsForReagreementAndAddsPauseColumns() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dbName = "lockin_v5_v6_migration_test.db"
        context.deleteDatabase(dbName)

        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(5) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE IF NOT EXISTS `tasks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `createdDate` TEXT NOT NULL, `selectedForSession` INTEGER NOT NULL, `isDone` INTEGER NOT NULL, `completedDate` TEXT, `sortOrder` INTEGER NOT NULL)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `app_rules` (`packageName` TEXT NOT NULL, `appName` TEXT NOT NULL, `blacklisted` INTEGER NOT NULL, `whitelisted` INTEGER NOT NULL, `pendingBlacklisted` INTEGER, `pendingWhitelisted` INTEGER, `updatedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`packageName`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `app_settings` (`id` INTEGER NOT NULL, `ruleMode` TEXT NOT NULL, `dailyLimitMinutes` INTEGER NOT NULL, `deferredRuleEffectiveDate` TEXT, `pendingRuleModeName` TEXT, `pendingDailyLimitMinutes` INTEGER, `demoMode` INTEGER NOT NULL, `studentName` TEXT NOT NULL, `parentPhone` TEXT NOT NULL, `demoPhone` TEXT NOT NULL, `parentAlertsEnabled` INTEGER NOT NULL, `parentSmsSubscriptionId` INTEGER NOT NULL, `lastSmsStatus` TEXT NOT NULL, `lastSmsStatusDetail` TEXT NOT NULL, `lastSmsStatusEpochMs` INTEGER NOT NULL, `demoLastSmsStatus` TEXT NOT NULL, `demoLastSmsStatusDetail` TEXT NOT NULL, `demoLastSmsStatusEpochMs` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `timer_state` (`id` INTEGER NOT NULL, `isSessionActive` INTEGER NOT NULL, `presetMinutes` INTEGER NOT NULL, `totalFocusDurationMs` INTEGER NOT NULL, `demoModeAtStart` INTEGER NOT NULL, `sessionStartEpochMs` INTEGER NOT NULL, `sessionEndEpochMs` INTEGER NOT NULL, `sessionEndElapsedRealtimeMs` INTEGER NOT NULL, `focusedAccumulatedMs` INTEGER NOT NULL, `isOnBreak` INTEGER NOT NULL, `breakEndEpochMs` INTEGER NOT NULL, `breakEndElapsedRealtimeMs` INTEGER NOT NULL, `pausedFocusRemainingMs` INTEGER NOT NULL, `breaksRemaining` INTEGER NOT NULL, `breakLengthMinutes` INTEGER NOT NULL, `breakDurationMs` INTEGER NOT NULL, `savedBootCount` INTEGER NOT NULL, `allowedStudyAppPackage` TEXT, `allowedStudyAppLabel` TEXT, `isStrictMode` INTEGER NOT NULL, `isPaused` INTEGER NOT NULL, `lastCompletedScheduledEpochMs` INTEGER NOT NULL, `lastCompletedActualEpochMs` INTEGER NOT NULL, `emergencyExitUntilEpochMs` INTEGER NOT NULL, `emergencyExitUntilElapsedMs` INTEGER NOT NULL, `emergencyCooldownUntilEpochMs` INTEGER NOT NULL, `emergencyCooldownUntilElapsedMs` INTEGER NOT NULL, `emergencyBootCount` INTEGER NOT NULL, `lastSmsEpochMs` INTEGER NOT NULL, `demoUsedBlockedMs` INTEGER NOT NULL, `demoOvertimeMs` INTEGER NOT NULL, `demoUnlockedAnyway` INTEGER NOT NULL, `demoSmsSent` INTEGER NOT NULL, `demoLastSmsEpochMs` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `daily_usage` (`date` TEXT NOT NULL, `usedBlockedMs` INTEGER NOT NULL, `overtimeMs` INTEGER NOT NULL, `unlockedAnyway` INTEGER NOT NULL, `smsSent` INTEGER NOT NULL, PRIMARY KEY(`date`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `proof_records` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `taskId` INTEGER, `taskTitle` TEXT NOT NULL, `sha256` TEXT NOT NULL, `perceptualHash` INTEGER, `sourceType` TEXT NOT NULL, `verifiedAtEpochMs` INTEGER NOT NULL)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `focus_session_logs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `date` TEXT NOT NULL, `startedAtEpochMs` INTEGER NOT NULL, `endedAtEpochMs` INTEGER NOT NULL, `focusedDurationMs` INTEGER NOT NULL, `completed` INTEGER NOT NULL, `endedByProof` INTEGER NOT NULL, `endedByEmergencyExit` INTEGER NOT NULL)")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        val v5Helper = FrameworkSQLiteOpenHelperFactory().create(config)
        v5Helper.writableDatabase.insert("app_settings", SQLiteDatabase.CONFLICT_REPLACE, ContentValues().apply {
            put("id", 1)
            put("ruleMode", "BLACKLIST")
            put("dailyLimitMinutes", 45)
            put("demoMode", 0)
            put("studentName", "Aarav")
            put("parentPhone", "+910000000001")
            put("demoPhone", "")
            put("parentAlertsEnabled", 1)
            put("parentSmsSubscriptionId", 1)
            put("lastSmsStatus", "SENT")
            put("lastSmsStatusDetail", "Confirmed")
            put("lastSmsStatusEpochMs", 1000L)
            put("demoLastSmsStatus", "")
            put("demoLastSmsStatusDetail", "")
            put("demoLastSmsStatusEpochMs", 0L)
        })
        v5Helper.writableDatabase.insert("timer_state", SQLiteDatabase.CONFLICT_REPLACE, ContentValues().apply {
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
            put("lastSmsEpochMs", 0L)
            put("demoUsedBlockedMs", 0L)
            put("demoOvertimeMs", 0L)
            put("demoUnlockedAnyway", 0)
            put("demoSmsSent", 0)
            put("demoLastSmsEpochMs", 0L)
        })
        v5Helper.close()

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
                val repo = LockInRepository(migrated, Steps234Clock()) { "2026-12-14" }
                repo.ensureDefaults()
                val settings = repo.getSettings()
                assertEquals("Aarav", settings.studentName)
                assertFalse("Migration 5->6 must reset parentAlertsEnabled until re-agreed", settings.parentAlertsEnabled)
                assertEquals("", settings.pauseSmsStatus)

                val timer = migrated.stateDao().getTimerState()!!
                assertEquals(15, timer.pauseLimitMinutes)
                assertFalse(timer.pauseExhausted)
            }
        } finally {
            migrated.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun normalPauseExhaustionLogsIncompleteKeepsAppsLockedAndUsesSeparatePauseSmsCooldown() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LockInDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val clock = Steps234Clock()
        val repo = LockInRepository(db, clock) { "2026-12-14" }

        try {
            repo.ensureDefaults()
            repo.setAppBlocked("com.instagram.android", "Instagram", true, emptySet())
            repo.setDailyLimitMinutes(30)
            repo.saveParentAlertSettings(
                studentName = "Aarav",
                parentPhone = "+910000000010",
                demoPhone = "+910000000099",
                parentAlertsEnabled = true,
                parentSmsSubscriptionId = 1
            )

            repo.startFocusSession(
                presetMinutes = 25,
                breakCount = 0,
                breakMinutesEach = 0,
                allowedStudyAppPackage = null,
                allowedStudyAppLabel = null,
                isStrictMode = false,
                pauseLimitMinutes = 10
            )
            clock.epochMs += 60_000L
            clock.elapsedMs += 60_000L

            repo.pauseFocus()
            val pauseStartedAt = clock.epochMs
            // Advance 8m -> 2m remaining -> warning fires
            clock.epochMs += 8 * 60_000L
            clock.elapsedMs += 8 * 60_000L
            val warnEval = repo.syncTimerState() as FocusEvaluation.Running
            assertTrue(warnEval.snapshot.isPauseWarningActive)
            assertEquals(2 * 60_000L, warnEval.snapshot.pauseRemainingMs)

            // Advance 3m more (1m past 10m limit) -> logs incomplete at scheduled expiry, keeps paused & locked
            clock.epochMs += 3 * 60_000L
            clock.elapsedMs += 3 * 60_000L
            val expiredEval = repo.syncTimerState() as FocusEvaluation.Running
            assertTrue(expiredEval.snapshot.isPaused)
            assertTrue(expiredEval.snapshot.isPauseExhausted)

            val sessionLogs = db.stateDao().observeSessionLogs().first()
            assertEquals(1, sessionLogs.size)
            val incompleteLog = sessionLogs.single()
            assertFalse(incompleteLog.completed)
            assertFalse(incompleteLog.endedByEmergencyExit)
            assertFalse(incompleteLog.endedByProof)
            assertEquals(pauseStartedAt + 10 * 60_000L, incompleteLog.endedAtEpochMs)

            // Cannot resume after exhaustion, and blocked app still triggers Focus lock
            val resumeResult = repo.resumeFocus() as FocusEvaluation.Running
            assertTrue(resumeResult.snapshot.isPaused)
            assertTrue(resumeResult.snapshot.isPauseExhausted)

            val blockedDecision = repo.evaluateForegroundAndRecordUsage(
                foregroundPackage = "com.instagram.android",
                foregroundHasLauncherIcon = true,
                alwaysAllowedPackages = emptySet(),
                attributionDeltasMs = emptyMap()
            )
            assertTrue(blockedDecision is MonitorDecision.ShowFocusLock)

            // Pause SMS dispatches with exact format and does NOT block Overtime SMS cooldown
            val pauseReq = repo.tryAcquirePauseSmsDispatch(10)
            assertNotNull(pauseReq)
            assertEquals(ParentSmsSender.SMS_KIND_PAUSE, pauseReq!!.smsKind)
            assertEquals("+910000000010", pauseReq.phoneNumber)
            assertEquals(
                "LockIn: Aarav paused a study session for more than 10 minutes.",
                pauseReq.message
            )
            repo.recordSmsSendConfirmed(
                isDemo = false,
                confirmedEpochMs = clock.epochMs,
                smsKind = ParentSmsSender.SMS_KIND_PAUSE
            )
            assertNull(repo.tryAcquirePauseSmsDispatch(10))

            // Emergency exit does NOT send pause SMS and does not log duplicate incomplete row
            val afterExit = repo.triggerEmergencyExit()
            assertTrue(afterExit.isUnlocked)
            assertFalse(repo.getTimerState().isSessionActive)
            assertEquals(1, db.stateDao().observeSessionLogs().first().size)

            // Overtime SMS remains independently eligible within the same 24h window
            clock.epochMs += 6 * 60_000L
            clock.elapsedMs += 6 * 60_000L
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
            val overtimeReq = repo.tryAcquireSmsDispatch()
            assertNotNull(overtimeReq)
            assertEquals(ParentSmsSender.SMS_KIND_OVERTIME, overtimeReq!!.smsKind)
        } finally {
            db.close()
        }
    }

    @Test
    fun demoPauseLimitUses10sLimit5sWarningAndDemoNumberOnly() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LockInDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val clock = Steps234Clock()
        val repo = LockInRepository(db, clock) { "2026-12-14" }

        try {
            repo.ensureDefaults()
            repo.saveParentAlertSettings(
                studentName = "Aarav",
                parentPhone = "+910000000010",
                demoPhone = "+910000000099",
                parentAlertsEnabled = true,
                parentSmsSubscriptionId = 1
            )
            repo.setDemoMode(true)
            assertTrue(repo.getSettings().demoMode)

            repo.startFocusSession(
                presetMinutes = 25,
                breakCount = 0,
                breakMinutesEach = 0,
                allowedStudyAppPackage = null,
                allowedStudyAppLabel = null,
                isStrictMode = false,
                pauseLimitMinutes = 20
            )
            repo.pauseFocus()
            clock.epochMs += 5_000L
            clock.elapsedMs += 5_000L
            val warn = repo.syncTimerState() as FocusEvaluation.Running
            assertTrue(warn.snapshot.isPauseWarningActive)
            assertEquals(5_000L, warn.snapshot.pauseRemainingMs)

            clock.epochMs += 5_000L
            clock.elapsedMs += 5_000L
            val exhausted = repo.syncTimerState() as FocusEvaluation.Running
            assertTrue(exhausted.snapshot.isPauseExhausted)

            val demoPauseReq = repo.tryAcquirePauseSmsDispatch(20)
            assertNotNull(demoPauseReq)
            assertTrue(demoPauseReq!!.isDemo)
            assertEquals("+910000000099", demoPauseReq.phoneNumber)

            // Turning Demo on again resets demo pause SMS cooldown
            repo.recordSmsSendConfirmed(isDemo = true, confirmedEpochMs = clock.epochMs, smsKind = ParentSmsSender.SMS_KIND_PAUSE)
            assertNull(repo.tryAcquirePauseSmsDispatch(20))
            repo.setDemoMode(true)
            assertNotNull(repo.tryAcquirePauseSmsDispatch(20))
        } finally {
            db.close()
        }
    }

    @Test
    fun entryPollTriggersLockImmediatelyEvenWhenAppResumedAndPausedInSameWindow() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LockInDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val clock = Steps234Clock()
        val repo = LockInRepository(db, clock) { "2026-12-14" }

        try {
            repo.ensureDefaults()
            repo.setAppBlocked("com.instagram.android", "Instagram", true, emptySet())
            repo.startFocusSession(25, 0, 0, null, null, isStrictMode = false)

            // Current foreground already moved to launcher, but poll contains Instagram ACTIVITY_RESUMED entry
            val pollEval = repo.evaluateForegroundPoll(
                foregroundPackage = "com.bbk.launcher2",
                foregroundClassName = "com.bbk.launcher2.Launcher",
                foregroundHasLauncherIcon = true,
                alwaysAllowedPackages = AlwaysAllowedApps.resolvePermanent(context),
                attributionDeltasMs = emptyMap(),
                newlyResumedEntries = listOf(
                    ForegroundEntryEvent(
                        packageName = "com.instagram.android",
                        className = "com.instagram.mainactivity.MainActivity",
                        timestampMs = clock.epochMs
                    )
                ),
                entryHasLauncherIcon = { pkg -> pkg == "com.instagram.android" }
            )

            assertTrue(pollEval.decision is MonitorDecision.ShowFocusLock)
            assertEquals("com.instagram.android", pollEval.triggeredEntryPackage)
            assertEquals("com.instagram.mainactivity.MainActivity", pollEval.triggeredEntryClassName)
        } finally {
            db.close()
        }
    }

    @Test
    fun alwaysAllowedAndProtectedActivitiesExcludeUnlockSettingsPaymentAndProofFlows() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val permanent = AlwaysAllowedApps.resolvePermanent(context)
        assertTrue(permanent.contains("com.android.settings"))
        assertTrue(permanent.contains("com.android.systemui"))
        assertTrue(AlwaysAllowedApps.resolveLaunchers(context).isNotEmpty())
        assertTrue(AlwaysAllowedApps.resolveProofUploadTemporary(context).contains("com.android.documentsui"))

        assertTrue(AlwaysAllowedApps.isProtectedActivity("com.android.systemui.keyguard.KeyguardView"))
        assertTrue(AlwaysAllowedApps.isProtectedActivity("com.android.settings.biometric.BiometricEnrollActivity"))
        assertTrue(AlwaysAllowedApps.isProtectedActivity("com.android.vending.billing.ProxyBillingActivity"))
        assertFalse(AlwaysAllowedApps.isProtectedActivity("com.instagram.mainactivity.InstagramMainActivity"))
    }

    @Test
    fun debugMediaStoreLoggerWritesSharesAndDeletesWithoutSensitiveData() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        DebugMonitorLogger.deleteAllLogs(context)

        DebugMonitorLogger.logLifecycleEvent(
            context = context,
            epochMs = 1_700_000_000_000L,
            event = "SERVICE_START"
        )
        DebugMonitorLogger.logEntryTrigger(
            context = context,
            epochMs = 1_700_000_001_000L,
            packageName = "com.example.blockedapp",
            className = "com.example.MainActivity",
            lockShown = true,
            reason = "focus_locked"
        )
        DebugMonitorLogger.logSmsEvent(
            context = context,
            epochMs = 1_700_000_002_000L,
            event = "SMS_SENT",
            smsKind = ParentSmsSender.SMS_KIND_PAUSE,
            reason = "delivered"
        )

        val summary = DebugMonitorLogger.refreshSummary(context)
        assertTrue(summary.enabled)
        assertTrue(summary.fileCount >= 1)
        assertTrue(summary.todayBytes > 0L)

        val uri = DebugMonitorLogger.getShareableLatestLogUri(context)
        assertNotNull(uri)
        val content = context.contentResolver.openInputStream(uri!!)?.bufferedReader()?.use { it.readText() }.orEmpty()
        assertTrue(content.contains("SERVICE_START"))
        assertTrue(content.contains("pkg=com.example.blockedapp"))
        assertTrue(content.contains("cls=com.example.MainActivity"))
        assertTrue(content.contains("lock=true"))
        assertTrue(content.contains("reason=focus_locked"))
        assertTrue(content.contains("SMS_SENT"))
        assertTrue(content.contains("kind=PAUSE"))

        val deleted = DebugMonitorLogger.deleteAllLogs(context)
        assertTrue(deleted >= 1)
        assertEquals(0, DebugMonitorLogger.refreshSummary(context).fileCount)
    }
}
