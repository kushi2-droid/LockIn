package com.krushi.systemd.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.krushi.systemd.data.local.entity.TaskEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TaskDao {
    @Query(
        """
        SELECT * FROM tasks
        WHERE isDone = 0 OR completedDate = :todayDate
        ORDER BY sortOrder ASC, id ASC
        """
    )
    fun observeTodayTasks(todayDate: String): Flow<List<TaskEntity>>

    @Query(
        """
        SELECT title FROM tasks
        WHERE selectedForSession = 1 AND isDone = 0
        ORDER BY sortOrder ASC, id ASC
        """
    )
    suspend fun getActiveSessionTaskTitles(): List<String>

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun getById(id: Long): TaskEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(task: TaskEntity): Long

    @Query("UPDATE tasks SET title = :title WHERE id = :id")
    suspend fun updateTitle(id: Long, title: String)

    @Query("UPDATE tasks SET isDone = :isDone, completedDate = :completedDate WHERE id = :id")
    suspend fun updateDone(id: Long, isDone: Boolean, completedDate: String?)

    @Query("UPDATE tasks SET selectedForSession = :selected WHERE id = :id")
    suspend fun updateSelectedForSession(id: Long, selected: Boolean)

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT COUNT(*) FROM tasks WHERE isDone = 1 AND completedDate IS NOT NULL AND completedDate >= :startDate")
    fun observeTasksDoneSince(startDate: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM tasks WHERE isDone = 0")
    fun observeOpenPendingTaskCount(): Flow<Int>
}
