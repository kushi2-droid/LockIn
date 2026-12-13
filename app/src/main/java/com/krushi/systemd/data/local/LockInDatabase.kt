package com.krushi.systemd.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.krushi.systemd.data.local.dao.RuleDao
import com.krushi.systemd.data.local.dao.StateDao
import com.krushi.systemd.data.local.dao.TaskDao
import com.krushi.systemd.data.local.entity.AppRuleEntity
import com.krushi.systemd.data.local.entity.AppSettingsEntity
import com.krushi.systemd.data.local.entity.DailyUsageEntity
import com.krushi.systemd.data.local.entity.FocusSessionLogEntity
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
        FocusSessionLogEntity::class
    ],
    version = 1,
    exportSchema = true
)
@TypeConverters(LockInTypeConverters::class)
abstract class LockInDatabase : RoomDatabase() {
    abstract fun taskDao(): TaskDao
    abstract fun ruleDao(): RuleDao
    abstract fun stateDao(): StateDao

    companion object {
        @Volatile
        private var INSTANCE: LockInDatabase? = null

        fun getInstance(context: Context): LockInDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    LockInDatabase::class.java,
                    "lockin.db"
                ).build().also { INSTANCE = it }
            }
    }
}
