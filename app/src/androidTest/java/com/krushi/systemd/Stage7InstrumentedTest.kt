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
import com.krushi.systemd.data.local.entity.FocusSessionLogEntity
import com.krushi.systemd.data.local.entity.ProofRecordEntity
import com.krushi.systemd.data.repository.LockInRepository
import com.krushi.systemd.reality.AppDailyAverageUsage
import com.krushi.systemd.reality.RealityReportData
import com.krushi.systemd.reality.TimeReportExporter
import com.krushi.systemd.sms.ParentSmsSender
import com.krushi.systemd.timer.DeviceClock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId

private class Stage7Clock(
    var epochMs: Long = 1_765_700_000_000L,
    var elapsedMs: Long = 3_000_000L,
    var boot: Int = 9
) : DeviceClock {
    override fun nowEpochMs(): Long = epochMs
    override fun nowElapsedMs(): Long = elapsedMs
    override fun bootCount(): Int = boot
}

@RunWith(AndroidJUnit4::class)
class Stage7InstrumentedTest {

    @Test
    fun migration6To7AddsParentAlertLogsAndPreservesSettings() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dbName = "lockin_v6_v7_migration_test.db"
        context.deleteDatabase(dbName)

        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(dbName)
            .callback(object : SupportSQLiteOpenHelper.Callback(6) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE IF NOT EXISTS `tasks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `createdDate` TEXT NOT NULL, `selectedForSession` INTEGER NOT NULL, `isDone` INTEGER NOT NULL, `completedDate` TEXT, `sortOrder` INTEGER NOT NULL)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `app_rules` (`packageName` TEXT NOT NULL, `appName` TEXT NOT NULL, `blacklisted` INTEGER NOT NULL, `whitelisted` INTEGER NOT NULL, `pendingBlacklisted` INTEGER, `pendingWhitelisted` INTEGER, `updatedAtEpochMs` INTEGER NOT NULL, PRIMARY KEY(`packageName`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `app_settings` (`id` INTEGER NOT NULL, `ruleMode` TEXT NOT NULL, `dailyLimitMinutes` INTEGER NOT NULL, `deferredRuleEffectiveDate` TEXT, `pendingRuleModeName` TEXT, `pendingDailyLimitMinutes` INTEGER, `demoMode` INTEGER NOT NULL, `studentName` TEXT NOT NULL, `parentPhone` TEXT NOT NULL, `demoPhone` TEXT NOT NULL, `parentAlertsEnabled` INTEGER NOT NULL, `parentSmsSubscriptionId` INTEGER NOT NULL, `lastSmsStatus` TEXT NOT NULL, `lastSmsStatusDetail` TEXT NOT NULL, `lastSmsStatusEpochMs` INTEGER NOT NULL, `demoLastSmsStatus` TEXT NOT NULL, `demoLastSmsStatusDetail` TEXT NOT NULL, `demoLastSmsStatusEpochMs` INTEGER NOT NULL, `pauseSmsStatus` TEXT NOT NULL, `pauseSmsStatusDetail` TEXT NOT NULL, `pauseSmsStatusEpochMs` INTEGER NOT NULL, `demoPauseSmsStatus` TEXT NOT NULL, `demoPauseSmsStatusDetail` TEXT NOT NULL, `demoPauseSmsStatusEpochMs` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `timer_state` (`id` INTEGER NOT NULL, `isSessionActive` INTEGER NOT NULL, `presetMinutes` INTEGER NOT NULL, `totalFocusDurationMs` INTEGER NOT NULL, `demoModeAtStart` INTEGER NOT NULL, `sessionStartEpochMs` INTEGER NOT NULL, `sessionEndEpochMs` INTEGER NOT NULL, `sessionEndElapsedRealtimeMs` INTEGER NOT NULL, `focusedAccumulatedMs` INTEGER NOT NULL, `isOnBreak` INTEGER NOT NULL, `breakEndEpochMs` INTEGER NOT NULL, `breakEndElapsedRealtimeMs` INTEGER NOT NULL, `pausedFocusRemainingMs` INTEGER NOT NULL, `breaksRemaining` INTEGER NOT NULL, `breakLengthMinutes` INTEGER NOT NULL, `breakDurationMs` INTEGER NOT NULL, `savedBootCount` INTEGER NOT NULL, `allowedStudyAppPackage` TEXT, `allowedStudyAppLabel` TEXT, `isStrictMode` INTEGER NOT NULL, `isPaused` INTEGER NOT NULL, `lastCompletedScheduledEpochMs` INTEGER NOT NULL, `lastCompletedActualEpochMs` INTEGER NOT NULL, `emergencyExitUntilEpochMs` INTEGER NOT NULL, `emergencyExitUntilElapsedMs` INTEGER NOT NULL, `emergencyCooldownUntilEpochMs` INTEGER NOT NULL, `emergencyCooldownUntilElapsedMs` INTEGER NOT NULL, `emergencyBootCount` INTEGER NOT NULL, `lastSmsEpochMs` INTEGER NOT NULL, `demoUsedBlockedMs` INTEGER NOT NULL, `demoOvertimeMs` INTEGER NOT NULL, `demoUnlockedAnyway` INTEGER NOT NULL, `demoSmsSent` INTEGER NOT NULL, `demoLastSmsEpochMs` INTEGER NOT NULL, `pauseLimitMinutes` INTEGER NOT NULL, `pauseLimitMs` INTEGER NOT NULL, `pausedAccumulatedMs` INTEGER NOT NULL, `pauseStartEpochMs` INTEGER NOT NULL, `pauseStartElapsedRealtimeMs` INTEGER NOT NULL, `pauseWarningNotified` INTEGER NOT NULL, `pauseExhausted` INTEGER NOT NULL, `pauseExhaustedLogged` INTEGER NOT NULL, `lastPauseSmsEpochMs` INTEGER NOT NULL, `demoLastPauseSmsEpochMs` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `daily_usage` (`date` TEXT NOT NULL, `usedBlockedMs` INTEGER NOT NULL, `overtimeMs` INTEGER NOT NULL, `unlockedAnyway` INTEGER NOT NULL, `smsSent` INTEGER NOT NULL, PRIMARY KEY(`date`))")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `proof_records` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `taskId` INTEGER, `taskTitle` TEXT NOT NULL, `sha256` TEXT NOT NULL, `perceptualHash` INTEGER, `sourceType` TEXT NOT NULL, `verifiedAtEpochMs` INTEGER NOT NULL)")
                    db.execSQL("CREATE TABLE IF NOT EXISTS `focus_session_logs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `date` TEXT NOT NULL, `startedAtEpochMs` INTEGER NOT NULL, `endedAtEpochMs` INTEGER NOT NULL, `focusedDurationMs` INTEGER NOT NULL, `completed` INTEGER NOT NULL, `endedByProof` INTEGER NOT NULL, `endedByEmergencyExit` INTEGER NOT NULL)")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            })
            .build()

        val v6Helper = FrameworkSQLiteOpenHelperFactory().create(config)
        v6Helper.writableDatabase.insert("app_settings", SQLiteDatabase.CONFLICT_REPLACE, ContentValues().apply {
            put("id", 1)
            put("ruleMode", "BLACKLIST")
            put("dailyLimitMinutes", 45)
            put("demoMode", 0)
            put("studentName", "Aarav")
            put("parentPhone", "+910000000001")
            put("demoPhone", "")
            put("parentAlertsEnabled", 1)
            put("parentSmsSubscriptionId", 1)
            put("lastSmsStatus", "")
            put("lastSmsStatusDetail", "")
            put("lastSmsStatusEpochMs", 0L)
            put("demoLastSmsStatus", "")
            put("demoLastSmsStatusDetail", "")
            put("demoLastSmsStatusEpochMs", 0L)
            put("pauseSmsStatus", "")
            put("pauseSmsStatusDetail", "")
            put("pauseSmsStatusEpochMs", 0L)
            put("demoPauseSmsStatus", "")
            put("demoPauseSmsStatusDetail", "")
            put("demoPauseSmsStatusEpochMs", 0L)
        })
        v6Helper.close()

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
                val repo = LockInRepository(migrated, Stage7Clock()) { "2026-12-14" }
                repo.ensureDefaults()
                val settings = repo.getSettings()
                assertEquals("Aarav", settings.studentName)
                assertTrue(settings.parentAlertsEnabled)
                assertEquals(0, migrated.stateDao().observeParentAlertCountSince("2026-12-08").first())
            }
        } finally {
            migrated.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun weeklySummaryAggregatesFocusTasksProofsAndNonDemoParentAlerts() = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LockInDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val endDate = LocalDate.of(2026, 12, 14)
        val startDate = endDate.minusDays((SystemDConfig.WAKING_YEARS_WINDOW_DAYS - 1).toLong())
        val zone = ZoneId.systemDefault()
        val startEpochMs = startDate.atStartOfDay(zone).toInstant().toEpochMilli()
        val todayNoonMs = endDate.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

        val clock = Stage7Clock(epochMs = todayNoonMs)
        var dateCursor = endDate.toString()
        val repo = LockInRepository(db, clock) { dateCursor }

        try {
            repo.ensureDefaults()

            // Completed focus session inside week
            db.stateDao().insertSessionLog(
                FocusSessionLogEntity(
                    date = endDate.toString(),
                    startedAtEpochMs = todayNoonMs - 25 * 60_000L,
                    endedAtEpochMs = todayNoonMs,
                    focusedDurationMs = 25 * 60_000L,
                    completed = true,
                    endedByProof = false,
                    endedByEmergencyExit = false
                )
            )
            // Old focus session outside 7d window -> ignored
            db.stateDao().insertSessionLog(
                FocusSessionLogEntity(
                    date = startDate.minusDays(2).toString(),
                    startedAtEpochMs = startEpochMs - 2 * 86_400_000L,
                    endedAtEpochMs = startEpochMs - 2 * 86_400_000L + 10_000L,
                    focusedDurationMs = 25 * 60_000L,
                    completed = true,
                    endedByProof = false,
                    endedByEmergencyExit = false
                )
            )

            // Tasks done today + pending task + out-of-window done task
            val doneToday = repo.addTask("Finish notes", false)!!
            repo.toggleTaskDone(doneToday)
            repo.addTask("Open task", false)
            dateCursor = startDate.minusDays(3).toString()
            val doneOld = repo.addTask("Old done", false)!!
            repo.toggleTaskDone(doneOld)
            dateCursor = endDate.toString()

            // Proof record inside week
            db.stateDao().insertProofRecord(
                ProofRecordEntity(
                    taskId = doneToday,
                    taskTitle = "Finish notes",
                    sha256 = "abc",
                    perceptualHash = 123L,
                    sourceType = "PHOTO",
                    verifiedAtEpochMs = todayNoonMs
                )
            )

            // Real Overtime SMS + Real Pause SMS + Demo SMS (demo excluded from Parent Alerts Sent!)
            repo.recordSmsSendConfirmed(false, todayNoonMs, ParentSmsSender.SMS_KIND_OVERTIME)
            repo.recordSmsSendConfirmed(false, todayNoonMs + 1_000L, ParentSmsSender.SMS_KIND_PAUSE)
            repo.recordSmsSendConfirmed(true, todayNoonMs + 2_000L, ParentSmsSender.SMS_KIND_PAUSE)

            val summary = repo.observeWeeklyStatsSummary(startDate.toString(), startEpochMs).first()
            assertEquals(25 * 60_000L, summary.focusTimeMs)
            assertEquals(1, summary.completedSessions)
            assertEquals(1, summary.tasksDone)
            assertEquals(2, summary.tasksTotal)
            assertEquals(1, summary.proofsAccepted)
            assertEquals(2, summary.parentAlertsSent)
        } finally {
            db.close()
        }
    }

    @Test
    fun exporterWritesValidPngAndPdfFilesToMediaStore() = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val endDate = LocalDate.of(2026, 12, 14)
        val report = RealityReportData(
            dateRangeLabel = "Dec 8 – Dec 14, 2026",
            startDate = endDate.minusDays(6),
            endDate = endDate,
            daysBasedOn = 7,
            hasFullSevenDays = true,
            dailyAverageBlockedMs = 3 * 3_600_000L + 30 * 60_000L,
            wakingYears = 10.9,
            wakingSharePercent = 22,
            basisLine = "at 3h 30m a day, over 50 years",
            appBars = listOf(
                AppDailyAverageUsage("com.instagram.android", "Instagram", 14 * 3_600_000L, 2 * 3_600_000L),
                AppDailyAverageUsage("com.google.android.youtube", "YouTube", 10 * 3_600_000L + 30 * 60_000L, 90 * 60_000L)
            ),
            focusTimeThisWeekMs = 150 * 60_000L,
            completedSessionsThisWeek = 4,
            tasksDoneThisWeek = 11,
            tasksTotalThisWeek = 12,
            proofsAcceptedThisWeek = 2,
            parentAlertsSentThisWeek = 1
        )

        val pngRes = TimeReportExporter.exportPng(context, report, nowEpochMs = 1_765_700_000_000L)
        assertTrue(pngRes.isSuccess)
        val png = pngRes.getOrThrow()
        assertEquals("Pictures/LockIn", png.folderPath)
        val pngBytes = context.contentResolver.openInputStream(png.uri)?.use { it.readBytes() } ?: ByteArray(0)
        assertTrue(pngBytes.size > 1000)
        // PNG magic bytes: 0x89 P N G
        assertEquals(0x89.toByte(), pngBytes[0])
        assertEquals('P'.code.toByte(), pngBytes[1])
        assertEquals('N'.code.toByte(), pngBytes[2])
        assertEquals('G'.code.toByte(), pngBytes[3])

        val pdfRes = TimeReportExporter.exportPdf(context, report, nowEpochMs = 1_765_700_000_000L)
        assertTrue(pdfRes.isSuccess)
        val pdf = pdfRes.getOrThrow()
        assertEquals("Downloads/LockIn", pdf.folderPath)
        val pdfBytes = context.contentResolver.openInputStream(pdf.uri)?.use { it.readBytes() } ?: ByteArray(0)
        assertTrue(pdfBytes.size > 1000)
        assertEquals("%PDF-", String(pdfBytes.copyOfRange(0, 5)))

        // Clean up test exports
        context.contentResolver.delete(png.uri, null, null)
        context.contentResolver.delete(pdf.uri, null, null)
    }
}
