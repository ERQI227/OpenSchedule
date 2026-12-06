package io.github.openschedule.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ScheduleDateResolverTest {

    private fun buildBundle(adjustments: List<ScheduleAdjustment>): ScheduleBundle {
        // 2026-09-07（周一）为第 1 周，2026-10-05（周一）为第 5 周（单周），2026-10-10（周六）为第 5 周周六
        val config = ScheduleConfig(
            id = 1L,
            name = "2026秋季",
            startDate = "2026-09-07",
            totalWeeks = 20
        )
        val oddMondayCourse = Course(
            id = 1L,
            name = "大学物理实验（单周）",
            teacher = "赵老师",
            sessions = listOf(
                CourseSession(
                    id = 11L,
                    dayOfWeek = 1,
                    startNode = 1,
                    endNode = 2,
                    weeks = listOf(1, 3, 5, 7, 9),
                    location = "物理楼201"
                )
            )
        )
        val evenMondayCourse = Course(
            id = 2L,
            name = "形势与政策（双周）",
            teacher = "钱老师",
            sessions = listOf(
                CourseSession(
                    id = 12L,
                    dayOfWeek = 1,
                    startNode = 3,
                    endNode = 4,
                    weeks = listOf(2, 4, 6, 8),
                    location = "思政教室102"
                )
            )
        )
        return ScheduleBundle(
            schedule = config,
            timeSlots = DefaultTimeSlots.standard12(),
            courses = listOf(oddMondayCourse, evenMondayCourse),
            adjustments = adjustments
        )
    }

    @Test
    fun `holiday adjustment clears all classes on that date`() {
        val bundle = buildBundle(
            listOf(
                ScheduleAdjustment(
                    date = "2026-10-05",
                    type = AdjustmentType.HOLIDAY,
                    note = "国庆放假"
                )
            )
        )
        val day = ScheduleDateResolver.resolveDay(bundle, LocalDate.of(2026, 10, 5))
        assertTrue(day.isHoliday)
        assertEquals("休", day.badgeLabel)
        assertTrue(ScheduleDateResolver.activeSessionsForDate(bundle, LocalDate.of(2026, 10, 5)).isEmpty())
    }

    @Test
    fun `swap day adjustment inherits source date week and odd-even parity`() {
        // 第 6 周周日（2026-10-18，原本是双周）调休补第 5 周周一（2026-10-05，单周）的课
        val bundle = buildBundle(
            listOf(
                ScheduleAdjustment(
                    date = "2026-10-18",
                    type = AdjustmentType.SWAP_DAY,
                    sourceDate = "2026-10-05",
                    note = "国庆调休"
                )
            )
        )
        val swapDate = LocalDate.of(2026, 10, 18)
        val resolved = ScheduleDateResolver.resolveDay(bundle, swapDate)
        assertFalse(resolved.isHoliday)
        assertEquals(5, resolved.effectiveWeek)
        assertEquals(1, resolved.effectiveDayOfWeek)
        assertEquals("补一", resolved.badgeLabel)

        val classes = ScheduleDateResolver.activeSessionsForDate(bundle, swapDate)
        assertEquals(1, classes.size)
        assertEquals("大学物理实验（单周）", classes.first().course.name)
    }

    @Test
    fun `swap day with only weekday uses current week`() {
        val bundle = buildBundle(
            listOf(
                ScheduleAdjustment(
                    date = "2026-10-17", // 第 6 周周六（双周）
                    type = AdjustmentType.SWAP_DAY,
                    sourceDayOfWeek = 1,
                    note = "补本周周一课"
                )
            )
        )
        val classes = ScheduleDateResolver.activeSessionsForDate(bundle, LocalDate.of(2026, 10, 17))
        assertEquals(1, classes.size)
        assertEquals("形势与政策（双周）", classes.first().course.name)
    }

    @Test
    fun `maps custom time session to visual node range accurately`() {
        val slots = DefaultTimeSlots.standard12()
        // 18:30-20:15 跨越第 9 节(19:00-19:45)与第 10 节(19:55-20:40)
        val eveningCustom = CourseSession(
            dayOfWeek = 3,
            isCustomTime = true,
            customStartTime = "18:30",
            customEndTime = "20:15",
            weeks = listOf(1, 2)
        )
        assertEquals(9..10, ScheduleDateResolver.resolveVisualNodeRange(eveningCustom, slots, 12))

        // 午休时段 12:10-13:20（无直接交集）应就近吸附且不越界
        val noonCustom = CourseSession(
            dayOfWeek = 2,
            isCustomTime = true,
            customStartTime = "12:10",
            customEndTime = "13:20",
            weeks = listOf(1)
        )
        val noonRange = ScheduleDateResolver.resolveVisualNodeRange(noonCustom, slots, 12)
        assertTrue(noonRange.first in 4..5)
        assertTrue(noonRange.last in noonRange.first..12)
    }
}
