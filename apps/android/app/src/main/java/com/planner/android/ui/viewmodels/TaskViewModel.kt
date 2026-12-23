package com.planner.android.ui.viewmodels

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.planner.android.data.models.TaskEntity
import com.planner.android.data.repository.TaskRepository
import com.planner.android.ui.utils.DateUtils
import com.planner.android.ui.utils.TaskReschedule
import com.planner.android.ui.utils.TaskFilters
import com.planner.android.ui.utils.TaskStatus
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class TaskViewModel(
    private val repository: TaskRepository,
    private val savedStateHandle: SavedStateHandle
) : ViewModel() {
    val searchQuery: StateFlow<String> = savedStateHandle.getStateFlow(KEY_SEARCH_QUERY, "")
    val statusFilter: StateFlow<String> = savedStateHandle.getStateFlow(KEY_STATUS_FILTER, TaskFilters.ALL)

    val allTasks: StateFlow<List<TaskEntity>> = repository.allTasks.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        emptyList()
    )

    val tasks: StateFlow<List<TaskEntity>> = combine(
        allTasks,
        searchQuery,
        statusFilter
    ) { allTasks, query, filter ->
        val today = DateUtils.todayKey()
        allTasks.filter { task ->
            val matchesFilter = when (filter) {
                TaskFilters.ALL -> true
                TaskFilters.TODAY -> DateUtils.localDateKey(task.dueAt) == today
                TaskFilters.OVERDUE -> task.status != TaskStatus.COMPLETED &&
                        DateUtils.parseSmartDueDate(task.dueAt)?.isOverdue == true
                else -> task.status == filter
            }
            val matchesQuery = query.isBlank() ||
                    task.title.contains(query, ignoreCase = true) ||
                    (task.description?.contains(query, ignoreCase = true) == true)
            matchesFilter && matchesQuery
        }.sortedBy { task ->
            // Keep incomplete work first without changing order within each status group.
            if (task.status == TaskStatus.COMPLETED) 1 else 0
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val overdueTasks: StateFlow<List<TaskEntity>> = allTasks.map { all ->
        all.filter { task ->
            task.status != TaskStatus.COMPLETED &&
                    DateUtils.parseSmartDueDate(task.dueAt)?.isOverdue == true
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun setSearchQuery(query: String) {
        savedStateHandle[KEY_SEARCH_QUERY] = query
    }

    fun setStatusFilter(filter: String) {
        savedStateHandle[KEY_STATUS_FILTER] = filter
    }

    fun createTask(
        title: String,
        description: String? = null,
        priority: String = "medium",
        dueAt: String? = null,
        reminderAt: String? = null
    ) {
        if (title.isBlank()) return
        viewModelScope.launch {
            repository.createTask(
                title = title.trim(),
                description = description?.trim(),
                priority = priority,
                dueAt = dueAt?.ifBlank { null },
                reminderAt = reminderAt?.ifBlank { null }
            )
        }
    }

    fun setTaskStatus(task: TaskEntity, newStatus: String) {
        if (!TaskStatus.isValid(newStatus) || task.status == newStatus) return
        viewModelScope.launch {
            repository.updateTaskStatus(task, newStatus)
        }
    }

    fun toggleTaskStatus(task: TaskEntity) {
        val nextStatus = if (task.status == TaskStatus.COMPLETED) TaskStatus.TODO else TaskStatus.COMPLETED
        setTaskStatus(task, nextStatus)
    }

    fun updateTask(task: TaskEntity) {
        viewModelScope.launch {
            repository.updateTask(task)
        }
    }

    fun reschedulePlan(
        plan: List<TaskReschedule>,
        onComplete: (Int) -> Unit = {}
    ) {
        if (plan.isEmpty()) {
            onComplete(0)
            return
        }
        viewModelScope.launch {
            plan.forEach { item ->
                // Apply exactly the tasks and dates shown in the preview.
                repository.updateTask(
                    item.task.copy(dueAt = item.dueAt, reminderAt = null)
                )
            }
            onComplete(plan.size)
        }
    }

    fun deleteTask(taskId: String, onDeleted: (TaskEntity) -> Unit = {}) {
        viewModelScope.launch {
            val deleted = repository.deleteTask(taskId) ?: return@launch
            onDeleted(deleted)
        }
    }

    fun restoreTask(task: TaskEntity) {
        viewModelScope.launch {
            repository.restoreTask(task)
        }
    }

    private companion object {
        const val KEY_SEARCH_QUERY = "task_search_query"
        const val KEY_STATUS_FILTER = "task_status_filter"
    }
}

class TaskViewModelFactory(private val repository: TaskRepository) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(TaskViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return TaskViewModel(repository, SavedStateHandle()) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }

    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
        if (modelClass.isAssignableFrom(TaskViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return TaskViewModel(repository, extras.createSavedStateHandle()) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
