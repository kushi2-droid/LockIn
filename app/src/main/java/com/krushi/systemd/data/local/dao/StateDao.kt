package com.krushi.systemd.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.krushi.systemd.data.local.entity.DailyUsageEntity
import com.krushi.systemd.data.local.entity.FocusSessionLogEntity
import com.krushi.systemd.data.local.entity.ProofRecordEntity
import com.krushi.systemd.data.local.entity.TimerStateEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface StateDao {
    @Query("SELECT * FROM timer_state WHERE id = ${TimerStateEntity.SINGLETON_ID}")
    fun observeTimerState(): Flow<TimerStateEntity?>

    @Query("SELECT * FROM timer_state WHERE id = ${TimerStateEntity.SINGLETON_ID}")
    suspend fun getTimerState(): TimerStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTimerState(state: TimerStateEntity)

    @Query("SELECT * FROM daily_usage WHERE date = :date")
    fun observeDailyUsage(date: String): Flow<DailyUsageEntity?>

    @Query("SELECT * FROM daily_usage WHERE date = :date")
    suspend fun getDailyUsage(date: String): DailyUsageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDailyUsage(usage: DailyUsageEntity)

    @Query("SELECT * FROM proof_records ORDER BY verifiedAtEpochMs DESC")
    fun observeProofRecords(): Flow<List<ProofRecordEntity>>

    @Query("SELECT sha256 FROM proof_records")
    suspend fun getAllProofSha256s(): List<String>

    @Query("SELECT perceptualHash FROM proof_records WHERE perceptualHash IS NOT NULL")
    suspend fun getAllPhotoPerceptualHashes(): List<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProofRecord(record: ProofRecordEntity): Long

    @Query("SELECT * FROM focus_session_logs ORDER BY endedAtEpochMs DESC")
    fun observeSessionLogs(): Flow<List<FocusSessionLogEntity>>

    @Query("SELECT * FROM focus_session_logs ORDER BY id DESC LIMIT 1")
    suspend fun getLatestSessionLog(): FocusSessionLogEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSessionLog(log: FocusSessionLogEntity): Long
}
