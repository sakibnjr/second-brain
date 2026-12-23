package com.planner.android.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.planner.android.data.dao.MutationQueueDao
import com.planner.android.data.models.IdeaEntity
import com.planner.android.data.models.LearningResourceEntity
import com.planner.android.data.models.TaskEntity
import com.planner.android.data.repository.IdeaRepository
import com.planner.android.data.repository.LearningRepository
import com.planner.android.data.repository.TaskRepository
import com.planner.android.ui.utils.DateUtils
import com.planner.android.ui.utils.TaskStatus
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class DashboardState(
    val todayTasks: List<TaskEntity> = emptyList(),
    val completedTodayCount: Int = 0,
    val overdueCount: Int = 0,
    val activeLearningCount: Int = 0,
    val topLearningResource: LearningResourceEntity? = null,
    val ideasCount: Int = 0,
    val latestIdea: IdeaEntity? = null,
    val pendingSyncCount: Int = 0
)

class DashboardViewModel(
    private val taskRepository: TaskRepository,
    private val ideaRepository: IdeaRepository,
    private val learningRepository: LearningRepository,
    private val mutationQueueDao: MutationQueueDao
) : ViewModel() {

    val uiState: StateFlow<DashboardState> = combine(
        taskRepository.allTasks,
        learningRepository.allResources,
        ideaRepository.activeIdeas,
        mutationQueueDao.getPendingCountFlow()
    ) { allTasks, learning, ideas, pendingCount ->
        val visibleLearning = learning.filter { it.status != TaskStatus.COMPLETED }
        val today = DateUtils.todayKey()
        val activeTasks = allTasks.filter { it.deletedAt == null }
        val todayCohort = activeTasks.filter { DateUtils.localDateKey(it.dueAt) == today }
        val todayTasks = todayCohort.filter { it.status != TaskStatus.COMPLETED }
        val completedToday = todayCohort.count { it.status == TaskStatus.COMPLETED }
        val overdueCount = activeTasks.count {
            it.status != TaskStatus.COMPLETED &&
                    DateUtils.parseSmartDueDate(it.dueAt)?.isOverdue == true
        }

        DashboardState(
            todayTasks = todayTasks,
            completedTodayCount = completedToday,
            overdueCount = overdueCount,
            activeLearningCount = visibleLearning.size,
            topLearningResource = visibleLearning.firstOrNull(),
            ideasCount = ideas.size,
            latestIdea = ideas.firstOrNull(),
            pendingSyncCount = pendingCount
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DashboardState())

    fun quickAddTask(title: String) {
        if (title.isBlank()) return
        val todayDue = DateUtils.localEndOfDayIso()
        viewModelScope.launch {
            taskRepository.createTask(
                title = title.trim(),
                priority = "medium",
                dueAt = todayDue
            )
        }
    }

    fun setTaskStatus(task: TaskEntity, newStatus: String) {
        if (!TaskStatus.isValid(newStatus) || task.status == newStatus) return
        viewModelScope.launch {
            taskRepository.updateTaskStatus(task, newStatus)
        }
    }

    fun toggleTask(task: TaskEntity) {
        val next = if (task.status == TaskStatus.COMPLETED) TaskStatus.TODO else TaskStatus.COMPLETED
        setTaskStatus(task, next)
    }

    fun updateTask(task: TaskEntity) {
        viewModelScope.launch {
            taskRepository.updateTask(task)
        }
    }

    fun deleteTask(id: String, onDeleted: (TaskEntity) -> Unit = {}) {
        viewModelScope.launch {
            val deleted = taskRepository.deleteTask(id) ?: return@launch
            onDeleted(deleted)
        }
    }

    fun restoreTask(task: TaskEntity) {
        viewModelScope.launch {
            taskRepository.restoreTask(task)
        }
    }

    fun updateLearningProgress(resource: LearningResourceEntity, delta: Int) {
        val newProgress = (resource.progressPercent + delta).coerceIn(0, 100)
        viewModelScope.launch {
            learningRepository.updateProgress(resource.id, newProgress)
        }
    }
}

class DashboardViewModelFactory(
    private val taskRepository: TaskRepository,
    private val ideaRepository: IdeaRepository,
    private val learningRepository: LearningRepository,
    private val mutationQueueDao: MutationQueueDao
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(DashboardViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return DashboardViewModel(taskRepository, ideaRepository, learningRepository, mutationQueueDao) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
