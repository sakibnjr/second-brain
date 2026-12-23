package com.planner.android.ui.utils

import com.planner.android.data.models.TaskEntity
import com.planner.android.focus.FocusTimerManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class SmartRescheduleTest {
    private lateinit var originalTimeZone: TimeZone

    @Before
    fun setUp() {
        originalTimeZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(originalTimeZone)
    }

    @Test
    fun smartPlanUsesPriority() {
        val now = calendar(2026, Calendar.DECEMBER, 23, 10)

        assertDate(SmartReschedule.smartTargetMillis("high", now.timeInMillis), 2026, Calendar.DECEMBER, 23)
        assertDate(SmartReschedule.smartTargetMillis("medium", now.timeInMillis), 2026, Calendar.DECEMBER, 24)
        assertDate(SmartReschedule.smartTargetMillis("low", now.timeInMillis), 2026, Calendar.DECEMBER, 28)
    }

    @Test
    fun highPriorityAfterEightMovesToTomorrow() {
        val now = calendar(2026, Calendar.DECEMBER, 23, 20)

        assertDate(SmartReschedule.smartTargetMillis("high", now.timeInMillis), 2026, Calendar.DECEMBER, 24)
    }

    @Test
    fun weekendTargetUsesComingSaturday() {
        val wednesday = calendar(2026, Calendar.DECEMBER, 23, 10)
        val saturday = calendar(2026, Calendar.DECEMBER, 26, 10)

        assertDate(
            SmartReschedule.targetMillis(SmartRescheduleTarget.WEEKEND, wednesday.timeInMillis),
            2026,
            Calendar.DECEMBER,
            26
        )
        assertDate(
            SmartReschedule.targetMillis(SmartRescheduleTarget.WEEKEND, saturday.timeInMillis),
            2026,
            Calendar.DECEMBER,
            26
        )
    }

    @Test
    fun planUsesExistingEndOfDayConvention() {
        val now = calendar(2026, Calendar.DECEMBER, 23, 10)
        val task = TaskEntity(
            id = "task-1",
            title = "Temporary",
            priority = "high",
            createdAt = "2026-12-01T00:00:00Z",
            updatedAt = "2026-12-01T00:00:00Z"
        )

        val result = SmartReschedule.plan(listOf(task), SmartRescheduleTarget.SMART, now.timeInMillis).single()

        assertEquals(DateUtils.localEndOfDayIso(result.targetMillis), result.dueAt)
        assertTrue(result.targetLabel.isNotBlank())
        val dueCalendar = Calendar.getInstance().apply { timeInMillis = result.targetMillis }
        assertEquals(23, dueCalendar.get(Calendar.HOUR_OF_DAY))
        assertEquals(59, dueCalendar.get(Calendar.MINUTE))
        assertEquals(59, dueCalendar.get(Calendar.SECOND))
    }

    @Test
    fun remainingTimeFormatsAndRoundsUp() {
        assertEquals("10:00", FocusTimerManager.formatRemaining(10 * 60_000L))
        assertEquals("01:01", FocusTimerManager.formatRemaining(61_000L))
        assertEquals("00:01", FocusTimerManager.formatRemaining(999L))
        assertEquals("1:00:00", FocusTimerManager.formatRemaining(3_600_000L))
    }

    private fun calendar(year: Int, month: Int, day: Int, hour: Int): Calendar {
        return Calendar.getInstance().apply {
            clear()
            set(year, month, day, hour, 0, 0)
        }
    }

    private fun assertDate(millis: Long, year: Int, month: Int, day: Int) {
        val calendar = Calendar.getInstance().apply { timeInMillis = millis }
        assertEquals(year, calendar.get(Calendar.YEAR))
        assertEquals(month, calendar.get(Calendar.MONTH))
        assertEquals(day, calendar.get(Calendar.DAY_OF_MONTH))
        assertEquals(23, calendar.get(Calendar.HOUR_OF_DAY))
        assertEquals(59, calendar.get(Calendar.MINUTE))
        assertEquals(59, calendar.get(Calendar.SECOND))
    }
}
