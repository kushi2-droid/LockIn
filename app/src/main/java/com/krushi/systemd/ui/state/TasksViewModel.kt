package com.krushi.systemd.ui.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.krushi.systemd.data.local.entity.ProofRecordEntity
import com.krushi.systemd.data.local.entity.TaskCounts
import com.krushi.systemd.data.local.entity.TaskEntity
import com.krushi.systemd.data.local.entity.TaskLogic
import com.krushi.systemd.data.repository.LockInRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class TaskListTab(val label: String) {
    TODAY("TODAY"),
    SESSION("SESSION")
}

data class TasksUiState(
    val activeTab: TaskListTab = TaskListTab.TODAY,
    val todayTasks: List<TaskEntity> = emptyList(),
    val sessionTasks: List<TaskEntity> = emptyList(),
    val todayCounts: TaskCounts = TaskCounts(0, 0),
    val sessionCounts: TaskCounts = TaskCounts(0, 0),
    val draftTitle: String = "",
    val editingTask: TaskEntity? = null,
    val editDraftTitle: String = "",
    val proofRecords: List<ProofRecordEntity> = emptyList()
) {
    val visibleTasks: List<TaskEntity>
        get() = if (activeTab == TaskListTab.TODAY) todayTasks else sessionTasks

    val activeCounts: TaskCounts
        get() = if (activeTab == TaskListTab.TODAY) todayCounts else sessionCounts
}

@OptIn(ExperimentalCoroutinesApi::class)
class TasksViewModel(
    private val repository: LockInRepository
) : ViewModel() {

    private val todayDateFlow = MutableStateFlow(repository.todayDate())
    private val activeTabFlow = MutableStateFlow(TaskListTab.TODAY)
    private val draftTitleFlow = MutableStateFlow("")
    private val editingTaskFlow = MutableStateFlow<TaskEntity?>(null)
    private val editDraftTitleFlow = MutableStateFlow("")

    private val tasksFlow = todayDateFlow.flatMapLatest { date ->
        repository.observeTodayTasks(date)
    }

    val uiState: StateFlow<TasksUiState> = combine(
        tasksFlow,
        activeTabFlow,
        draftTitleFlow,
        editingTaskFlow,
        editDraftTitleFlow,
        repository.observeProofRecords()
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val todayTasks = values[0] as List<TaskEntity>
        val tab = values[1] as TaskListTab
        val draft = values[2] as String
        val editingTask = values[3] as TaskEntity?
        val editDraft = values[4] as String
        @Suppress("UNCHECKED_CAST")
        val proofs = values[5] as List<ProofRecordEntity>
        val sessionTasks = TaskLogic.filterSessionTasks(todayTasks)
        TasksUiState(
            activeTab = tab,
            todayTasks = todayTasks,
            sessionTasks = sessionTasks,
            todayCounts = TaskLogic.countDone(todayTasks),
            sessionCounts = TaskLogic.countDone(sessionTasks),
            draftTitle = draft,
            editingTask = editingTask,
            editDraftTitle = editDraft,
            proofRecords = proofs
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = TasksUiState()
    )

    fun refreshDate() {
        val current = repository.todayDate()
        if (todayDateFlow.value != current) {
            todayDateFlow.value = current
        }
    }

    fun selectTab(tab: TaskListTab) {
        activeTabFlow.value = tab
    }

    fun onDraftTitleChange(value: String) {
        draftTitleFlow.value = value
    }

    fun addTask() {
        val title = draftTitleFlow.value.trim()
        if (title.isEmpty()) return
        val selectForSession = activeTabFlow.value == TaskListTab.SESSION
        draftTitleFlow.value = ""
        viewModelScope.launch {
            repository.addTask(title = title, selectForSession = selectForSession)
        }
    }

    fun toggleTaskDone(taskId: Long) {
        viewModelScope.launch {
            repository.toggleTaskDone(taskId)
        }
    }

    fun toggleTaskForSession(taskId: Long) {
        viewModelScope.launch {
            repository.toggleTaskForSession(taskId)
        }
    }

    fun startEditing(task: TaskEntity) {
        editingTaskFlow.value = task
        editDraftTitleFlow.value = task.title
    }

    fun onEditDraftChange(value: String) {
        editDraftTitleFlow.value = value
    }

    fun cancelEditing() {
        editingTaskFlow.value = null
        editDraftTitleFlow.value = ""
    }

    fun saveEdit() {
        val target = editingTaskFlow.value ?: return
        val newTitle = editDraftTitleFlow.value.trim()
        if (newTitle.isEmpty()) return
        editingTaskFlow.value = null
        editDraftTitleFlow.value = ""
        viewModelScope.launch {
            repository.editTaskTitle(target.id, newTitle)
        }
    }

    fun deleteTask(taskId: Long) {
        if (editingTaskFlow.value?.id == taskId) {
            cancelEditing()
        }
        viewModelScope.launch {
            repository.deleteTask(taskId)
        }
    }

    class Factory(private val repository: LockInRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            TasksViewModel(repository) as T
    }
}
