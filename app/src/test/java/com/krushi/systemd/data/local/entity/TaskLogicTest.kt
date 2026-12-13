package com.krushi.systemd.data.local.entity

import org.junit.Assert.assertEquals
import org.junit.Test

class TaskLogicTest {

    @Test
    fun todayListKeepsYesterdayUnfinishedAndHidesYesterdayCompleted() {
        val today = "2026-12-13"
        val yesterday = "2026-12-12"

        val tasks = listOf(
            TaskEntity(
                id = 1,
                title = "Carry-over unfinished",
                createdDate = yesterday,
                isDone = false,
                completedDate = null,
                selectedForSession = true
            ),
            TaskEntity(
                id = 2,
                title = "Yesterday completed",
                createdDate = yesterday,
                isDone = true,
                completedDate = yesterday,
                selectedForSession = true
            ),
            TaskEntity(
                id = 3,
                title = "Today completed",
                createdDate = today,
                isDone = true,
                completedDate = today,
                selectedForSession = true
            ),
            TaskEntity(
                id = 4,
                title = "Today unfinished",
                createdDate = today,
                isDone = false,
                completedDate = null,
                selectedForSession = false
            )
        )

        val todayList = TaskLogic.filterTodayTasks(tasks, today)
        assertEquals(listOf(1L, 3L, 4L), todayList.map { it.id })
        assertEquals("1 of 3 done", TaskLogic.countDone(todayList).formatLabel())

        val sessionList = TaskLogic.filterSessionTasks(todayList)
        assertEquals(listOf(1L, 3L), sessionList.map { it.id })
        assertEquals("1 of 2 done", TaskLogic.countDone(sessionList).formatLabel())
    }

    @Test
    fun twoOfFourDoneMatchesRuleExample() {
        val today = "2026-12-13"
        val tasks = listOf(
            TaskEntity(id = 1, title = "A", createdDate = today, isDone = true, completedDate = today, selectedForSession = true),
            TaskEntity(id = 2, title = "B", createdDate = today, isDone = true, completedDate = today, selectedForSession = false),
            TaskEntity(id = 3, title = "C", createdDate = today, isDone = false, selectedForSession = true),
            TaskEntity(id = 4, title = "D", createdDate = today, isDone = false, selectedForSession = false)
        )
        assertEquals("2 of 4 done", TaskLogic.countDone(tasks).formatLabel())
        val sessionTasks = TaskLogic.filterSessionTasks(tasks)
        assertEquals("1 of 2 done", TaskLogic.countDone(sessionTasks).formatLabel())
    }
}
