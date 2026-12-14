package com.krushi.systemd.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.krushi.systemd.data.local.dao.RuleDao
import com.krushi.systemd.data.local.dao.StateDao
import com.krushi.systemd.data.local.dao.TaskDao
import com.krushi.systemd.data.local.entity.AppRuleEntity
import com.krushi.systemd.data.local.entity.AppSettingsEntity
import com.krushi.systemd.data.local.entity.DailyUsageEntity
import com.krushi.systemd.data.local.entity.FocusSessionLogEntity
import com.krushi.systemd.data.local.entity.ParentAlertLogEntity
import com.krushi.systemd.data.local.entity.ProofRecordEntity
import com.krushi.systemd.data.local.entity.TaskEntity
import com.krushi.systemd.data.local.entity.TimerStateEntity

@Database(
    entities = [
        TaskEntity::class,
        AppRuleEntity::class,
        AppSettingsEntity::class,
        TimerStateEntity::class,
        DailyUsageEntity::class,
        ProofRecordEntity::class,
        FocusSessionLogEntity::class,
        ParentAlertLogEntity::class
    ],
    version = 7,
    exportSchema = true
)
@TypeConverters(LockInTypeConverters::class)
abstract class LockInDatabase : RoomDatabase() {
    abstract fun taskDao(): TaskDao
    abstract fun ruleDao(): RuleDao
    abstract fun stateDao(): StateDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE timer_state ADD COLUMN totalFocusDurationMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE timer_state ADD COLUMN demoModeAtStart INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE timer_state ADD COLUMN isOnBreak INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE timer_state ADD COLUMN pausedFocusRemainingMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE timer_state ADD COLUMN breakDurationMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE timer_state ADD COLUMN savedBootCount INTEGER NOT NULL DEFAULT -1")
                db.execSQL("ALTER TABLE timer_state ADD COLUMN allowedStudyAppLabel TEXT")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE timer_state ADD COLUMN isStrictMode INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE timer_state ADD COLUMN isPaused INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE timer_state ADD COLUMN lastCompletedScheduledEpochMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE timer_state ADD COLUMN lastCompletedActualEpochMs INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE app_rules ADD COLUMN pendingBlacklisted INTEGER")
                db.execSQL("ALTER TABLE app_rules ADD COLUMN pendingWhitelisted INTEGER")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN deferredRuleEffectiveDate TEXT")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN pendingRuleModeName TEXT")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN pendingDailyLimitMinutes INTEGER")
                db.execSQL("ALTER TABLE timer_state ADD COLUMN emergencyBootCount INTEGER NOT NULL DEFAULT -1")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE app_settings ADD COLUMN demoPhone TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN lastSmsStatus TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN lastSmsStatusDetail TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN lastSmsStatusEpochMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN demoLastSmsStatus TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN demoLastSmsStatusDetail TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN demoLastSmsStatusEpochMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE timer_state ADD COLUMN demoUsedBlockedMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE timer_state ADD COLUMN demoOvertimeMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE timer_state ADD COLUMN demoUnlockedAnyway INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE timer_state ADD COLUMN demoSmsSent INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE timer_state ADD COLUMN demoLastSmsEpochMs INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE app_settings ADD COLUMN pauseSmsStatus TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN pauseSmsStatusDetail TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN pauseSmsStatusEpochMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN demoPauseSmsStatus TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN demoPauseSmsStatusDetail TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE app_settings ADD COLUMN demoPauseSmsStatusEpochMs INTEGER NOT NULL DEFAULT 0")
                // Require re-agreement once pause-limit alerts are introduced alongside overtime alerts.
                db.execSQL("UPDATE app_settings SET parentAlertsEnabled = 0")
                db.execSQL("ALTER TABLE timer_state ADD COLUMN pauseLimitMinutes INTEGER NOT NULL DEFAULT 15")
                db.execSQL("ALTER TABLE timer_state ADD COLUMN pauseLimitMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE timer_state ADD COLUMN pausedAccumulatedMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE timer_state ADD COLUMN pauseStartEpochMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE timer_state ADD COLUMN pauseStartElapsedRealtimeMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE timer_state ADD COLUMN pauseWarningNotified INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE timer_state ADD COLUMN pauseExhausted INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE timer_state ADD COLUMN pauseExhaustedLogged INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE timer_state ADD COLUMN lastPauseSmsEpochMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE timer_state ADD COLUMN demoLastPauseSmsEpochMs INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `parent_alert_logs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `date` TEXT NOT NULL, `smsKind` TEXT NOT NULL, `sentAtEpochMs` INTEGER NOT NULL)")
            }
        }

        @Volatile
        private var INSTANCE: LockInDatabase? = null

        fun getInstance(context: Context): LockInDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    LockInDatabase::class.java,
                    "lockin.db"
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7
                    )
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
