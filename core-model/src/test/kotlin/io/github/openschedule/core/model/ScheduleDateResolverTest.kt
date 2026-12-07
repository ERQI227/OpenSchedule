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

    @Test
    fun `out of term dates before semester or during vacation produce no classes`() {
        val bundle = buildBundle(emptyList())
        // 开学前一天 2026-09-06（周日）与开学前一周周一 2026-08-31
        val dayBeforeStart = LocalDate.of(2026, 9, 6)
        val weekBeforeStart = LocalDate.of(2026, 8, 31)
        // 寒假第 22 周周一 2027-02-01（总周数 20 周）
        val vacationMonday = LocalDate.of(2027, 2, 1)

        assertTrue(ScheduleDateResolver.resolveDay(bundle, dayBeforeStart).isOutOfTerm)
        assertTrue(ScheduleDateResolver.resolveDay(bundle, weekBeforeStart).isOutOfTerm)
        assertTrue(ScheduleDateResolver.resolveDay(bundle, vacationMonday).isOutOfTerm)

        assertTrue(ScheduleDateResolver.activeSessionsForDate(bundle, dayBeforeStart).isEmpty())
        assertTrue(ScheduleDateResolver.activeSessionsForDate(bundle, weekBeforeStart).isEmpty())
        assertTrue(ScheduleDateResolver.activeSessionsForDate(bundle, vacationMonday).isEmpty())
    }

    @Test
    fun `sunday week start keeps dateForWeekAndDay and rawWeekIndex strictly aligned`() {
        // 开学日设为周日 2026-09-06（当用户按周日起始校准开学日时的真实形态）
        val sundayConfig = ScheduleConfig(
            id = 2L,
            name = "周日起始测试",
            startDate = "2026-09-06",
            totalWeeks = 20,
            weekStartDay = 7
        )
        // 第 1 周周日应为 2026-09-06，第 1 周周一应为 2026-09-07，第 2 周周日应为 2026-09-13
        val w1Sun = ScheduleDateResolver.dateForWeekAndDay(sundayConfig, week = 1, dayOfWeek = 7)
        val w1Mon = ScheduleDateResolver.dateForWeekAndDay(sundayConfig, week = 1, dayOfWeek = 1)
        val w2Sun = ScheduleDateResolver.dateForWeekAndDay(sundayConfig, week = 2, dayOfWeek = 7)

        assertEquals(LocalDate.of(2026, 9, 6), w1Sun)
        assertEquals(LocalDate.of(2026, 9, 7), w1Mon)
        assertEquals(LocalDate.of(2026, 9, 13), w2Sun)

        assertEquals(1, ScheduleDateResolver.rawWeekIndex(sundayConfig.startDate, w1Sun!!, weekStartDay = 7))
        assertEquals(1, ScheduleDateResolver.rawWeekIndex(sundayConfig.startDate, w1Mon!!, weekStartDay = 7))
        assertEquals(2, ScheduleDateResolver.rawWeekIndex(sundayConfig.startDate, w2Sun!!, weekStartDay = 7))
        assertEquals(2, WeekUtils.currentWeekIndex(sundayConfig.startDate, w2Sun, totalWeeks = 20, weekStartDay = 7))
    }

    @Test
    fun `course overrides support cancel once, modify once, and extra class without affecting other weeks`() {
        // 2026-09-07（第 1 周周一，单周）有「大学物理实验（单周）」1-2节 物理楼201
        // 2026-09-21（第 3 周周一，单周）同样有该课
        val base = buildBundle(emptyList())
        val withOverrides = base.copy(
            courseOverrides = listOf(
                // 仅 09-07 换教室并改到第 3-4 节
                CourseOverride(
                    id = 1L,
                    date = "2026-09-07",
                    type = CourseOverrideType.MODIFY_ONCE,
                    courseName = "大学物理实验（单周）",
                    targetStartNode = 1,
                    targetEndNode = 2,
                    newStartNode = 3,
                    newEndNode = 4,
                    newLocation = "实验中心B402"
                ),
                // 仅 09-21 单次停课
                CourseOverride(
                    id = 2L,
                    date = "2026-09-21",
                    type = CourseOverrideType.CANCEL_ONCE,
                    courseName = "大学物理实验（单周）",
                    targetStartNode = 1,
                    targetEndNode = 2
                ),
                // 09-21 临时加一节补课
                CourseOverride(
                    id = 3L,
                    date = "2026-09-21",
                    type = CourseOverrideType.EXTRA_ONCE,
                    courseName = "考前串讲补课",
                    newStartNode = 5,
                    newEndNode = 6,
                    newLocation = "明理楼101"
                )
            )
        )

        val day1 = ScheduleDateResolver.activeSessionsForDate(withOverrides, LocalDate.of(2026, 9, 7))
        assertEquals(1, day1.size)
        assertEquals("临调", day1.first().overrideBadge)
        assertEquals("实验中心B402", day1.first().location)
        assertEquals(3, day1.first().session.startNode)
        assertEquals(4, day1.first().session.endNode)

        val day3 = ScheduleDateResolver.activeSessionsForDate(withOverrides, LocalDate.of(2026, 9, 21))
        assertEquals(1, day3.size)
        assertEquals("考前串讲补课", day3.first().course.name)
        assertEquals("加课", day3.first().overrideBadge)
        assertEquals("明理楼101", day3.first().location)

        // 第 5 周周一 2026-10-05 不受任何单节微调影响，恢复原样
        val day5 = ScheduleDateResolver.activeSessionsForDate(withOverrides, LocalDate.of(2026, 10, 5))
        assertEquals(1, day5.size)
        assertEquals("物理楼201", day5.first().location)
        assertEquals(1, day5.first().session.startNode)
        assertEquals(null, day5.first().overrideBadge)
    }
}
