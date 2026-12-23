package com.planner.android.ui.utils

import com.planner.android.data.models.TaskEntity
import java.util.Calendar

/** Targets available when bulk-rescheduling overdue tasks. */
enum class SmartRescheduleTarget {
    SMART,
    TODAY,
    TOMORROW,
    WEEKEND
}

data class TaskReschedule(
    val task: TaskEntity,
    val dueAt: String,
    val targetMillis: Long,
    val targetLabel: String
)

/**
 * Priority-based, deterministic reschedule planning.
 *
 * Smart plan:
 * - High: today, or tomorrow when it is already late (20:00+).
 * - Medium: tomorrow.
 * - Low: next Monday.
 *
 * All generated due dates follow the app's existing local end-of-day convention.
 */
object SmartReschedule {

    fun plan(
        tasks: List<TaskEntity>,
        target: SmartRescheduleTarget,
        nowMillis: Long = System.currentTimeMillis()
    ): List<TaskReschedule> {
        return tasks.map { task ->
            val targetMillis = if (target == SmartRescheduleTarget.SMART) {
                smartTargetMillis(task.priority, nowMillis)
            } else {
                targetMillis(target, nowMillis)
            }
            val dueAt = DateUtils.localEndOfDayIso(targetMillis)
            TaskReschedule(
                task = task,
                dueAt = dueAt,
                targetMillis = targetMillis,
                targetLabel = DateUtils.parseSmartDueDate(dueAt)?.label ?: formatTargetDate(targetMillis)
            )
        }
    }

    fun smartTargetMillis(
        priority: String?,
        nowMillis: Long = System.currentTimeMillis()
    ): Long {
        val now = Calendar.getInstance().apply { timeInMillis = nowMillis }
        return when (priority?.lowercase()) {
            "high" -> {
                if (now.get(Calendar.HOUR_OF_DAY) >= 20) {
                    endOfDay(addDays(now, 1))
                } else {
                    endOfDay(now)
                }
            }
            "low" -> endOfDay(nextWeekday(now, Calendar.MONDAY, includeToday = false))
            else -> endOfDay(addDays(now, 1))
        }
    }

    fun targetMillis(
        target: SmartRescheduleTarget,
        nowMillis: Long = System.currentTimeMillis()
    ): Long {
        val now = Calendar.getInstance().apply { timeInMillis = nowMillis }
        return when (target) {
            SmartRescheduleTarget.SMART -> smartTargetMillis("medium", nowMillis)
            SmartRescheduleTarget.TODAY -> endOfDay(now)
            SmartRescheduleTarget.TOMORROW -> endOfDay(addDays(now, 1))
            SmartRescheduleTarget.WEEKEND -> endOfDay(
                nextWeekday(now, Calendar.SATURDAY, includeToday = true)
            )
        }
    }

    fun title(target: SmartRescheduleTarget): String = when (target) {
        SmartRescheduleTarget.SMART -> "Smart plan"
        SmartRescheduleTarget.TODAY -> "Move all to today"
        SmartRescheduleTarget.TOMORROW -> "Move all to tomorrow"
        SmartRescheduleTarget.WEEKEND -> "Move all to weekend"
    }

    fun description(target: SmartRescheduleTarget): String = when (target) {
        SmartRescheduleTarget.SMART -> "High priority soon, medium tomorrow, low next week"
        SmartRescheduleTarget.TODAY -> "Everything due at the end of today"
        SmartRescheduleTarget.TOMORROW -> "Everything due at the end of tomorrow"
        SmartRescheduleTarget.WEEKEND -> "Everything due on the coming Saturday"
    }

    private fun addDays(source: Calendar, days: Int): Calendar {
        return (source.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, days)
        }
    }

    private fun nextWeekday(
        source: Calendar,
        weekday: Int,
        includeToday: Boolean
    ): Calendar {
        val current = source.get(Calendar.DAY_OF_WEEK)
        var days = (weekday - current + 7) % 7
        if (days == 0 && !includeToday) days = 7
        return addDays(source, days)
    }

    private fun endOfDay(source: Calendar): Long {
        return (source.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun formatTargetDate(millis: Long): String {
        return java.text.SimpleDateFormat(
            "EEE, MMM d",
            java.util.Locale.getDefault()
        ).format(java.util.Date(millis))
    }
}
