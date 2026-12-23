package com.planner.android.ui.utils

object TaskStatus {
    const val TODO = "todo"
    const val IN_PROGRESS = "in_progress"
    const val COMPLETED = "completed"

    val all = listOf(TODO, IN_PROGRESS, COMPLETED)

    fun isValid(status: String): Boolean = status in all

    fun label(status: String): String = when (status) {
        TODO -> "To Do"
        IN_PROGRESS -> "Doing"
        COMPLETED -> "Done"
        else -> status.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }
}

object TaskFilters {
    const val ALL = "all"
    const val TODAY = "today"
    const val OVERDUE = "overdue"

    fun label(filter: String): String = when (filter) {
        ALL -> "All"
        TODAY -> "Today"
        OVERDUE -> "Overdue"
        else -> TaskStatus.label(filter)
    }
}
