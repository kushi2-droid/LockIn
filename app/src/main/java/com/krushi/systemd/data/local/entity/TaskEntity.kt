package com.krushi.systemd.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "tasks")
data class TaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val createdDate: String,
    val selectedForSession: Boolean = false,
    val isDone: Boolean = false,
    val completedDate: String? = null,
    val sortOrder: Long = System.currentTimeMillis()
)

data class TaskCounts(
    val done: Int,
    val total: Int
) {
    fun formatLabel(): String = "$done of $total done"
}

object TaskLogic {
    /**
     * Today's list includes every unfinished task (carried over from previous days as well as today's)
     * plus tasks completed today.
     */
    fun isVisibleToday(task: TaskEntity, todayDate: String): Boolean =
        !task.isDone || task.completedDate == todayDate

    fun filterTodayTasks(allTasks: List<TaskEntity>, todayDate: String): List<TaskEntity> =
        allTasks.filter { isVisibleToday(it, todayDate) }

    fun filterSessionTasks(todayTasks: List<TaskEntity>): List<TaskEntity> =
        todayTasks.filter { it.selectedForSession }

    fun countDone(tasks: List<TaskEntity>): TaskCounts =
        TaskCounts(
            done = tasks.count { it.isDone },
            total = tasks.size
        )
}
