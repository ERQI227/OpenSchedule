package io.github.openschedule.widget

import io.github.openschedule.core.model.Course
import io.github.openschedule.core.model.CourseSession
import io.github.openschedule.core.model.DefaultTimeSlots
import io.github.openschedule.core.model.ScheduleBundle
import io.github.openschedule.core.model.ScheduleConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class ScheduleWidgetDataTest {

    private fun sampleBundle(): ScheduleBundle {
        // 2026-09-07 为周一（第 1 周）
        val schedule = ScheduleConfig(
            id = 1L,
            name = "2026秋季课表",
            startDate = "2026-09-07",
            totalWeeks = 20,
            weekStartDay = 1,
            isCurrent = true
        )
        val mondayCourse1 = Course(
            id = 10L,
            name = "高等数学",
            teacher = "张教授",
            colorHex = "#FFE0B2",
            sessions = listOf(
                CourseSession(
                    id = 100L,
                    dayOfWeek = 1,
                    startNode = 1,
                    endNode = 2,
                    weeks = (1..16).toList(),
                    location = "教A-101"
                )
            )
        )
        val mondayCourse2 = Course(
            id = 11L,
            name = "数据结构",
            teacher = "李老师",
            colorHex = "#C8E6C9",
            sessions = listOf(
                CourseSession(
                    id = 101L,
                    dayOfWeek = 1,
                    startNode = 3,
                    endNode = 4,
                    weeks = (1..16).toList(),
                    location = "实验楼302"
                )
            )
        )
        val tuesdayCourse = Course(
            id = 12L,
            name = "计算机网络",
            teacher = "王老师",
            colorHex = "#BBDEFB",
            sessions = listOf(
                CourseSession(
                    id = 102L,
                    dayOfWeek = 2,
                    startNode = 1,
                    endNode = 2,
                    weeks = (1..16).toList(),
                    location = "信息楼205"
                )
            )
        )
        return ScheduleBundle(
            schedule = schedule,
            timeSlots = DefaultTimeSlots.standard12(),
            courses = listOf(mondayCourse1, mondayCourse2, tuesdayCourse)
        )
    }

    @Test
    fun `collectCoursesForDate classifies finished, in_progress and next accurately`() {
        val bundle = sampleBundle()
        val monday = LocalDate.of(2026, 9, 7)

        // 08:30：第一节正在上，第二节待上（标记为 NEXT）
        val morning = ScheduleWidgetData.collectCoursesForDate(
            bundle = bundle,
            targetDate = monday,
            nowDate = monday,
            nowTime = LocalTime.of(8, 30)
        )
        assertEquals(2, morning.size)
        assertEquals(WidgetClassStatus.IN_PROGRESS, morning[0].status)
        assertEquals(WidgetClassStatus.NEXT, morning[1].status)

        // 09:50：第一节刚结束，第二节是下节课
        val between = ScheduleWidgetData.collectCoursesForDate(
            bundle = bundle,
            targetDate = monday,
            nowDate = monday,
            nowTime = LocalTime.of(9, 50)
        )
        assertEquals(WidgetClassStatus.FINISHED, between[0].status)
        assertEquals(WidgetClassStatus.NEXT, between[1].status)
    }

    @Test
    fun `findNextClass switches to tomorrow first class after today finishes`() {
        val bundle = sampleBundle()
        val monday = LocalDate.of(2026, 9, 7)

        val duringFirst = ScheduleWidgetData.findNextClass(bundle, monday, LocalTime.of(8, 15))
        assertEquals("上课中", duringFirst.badgeText)
        assertEquals("高等数学", duringFirst.courseName)

        val afterToday = ScheduleWidgetData.findNextClass(bundle, monday, LocalTime.of(19, 0))
        assertEquals("明日首节", afterToday.badgeText)
        assertEquals("计算机网络", afterToday.courseName)
        assertTrue(afterToday.locationLine.contains("信息楼205"))
    }

    @Test
    fun `findNextClass returns prompt when bundle is null`() {
        val empty = ScheduleWidgetData.findNextClass(null, LocalDate.of(2026, 9, 7), LocalTime.of(9, 0))
        assertEquals("点击导入课表", empty.courseName)
    }

    @Test
    fun `parseColorIntSafe parses 6 and 8 digit hex safely`() {
        assertEquals(0xFF93C5FD.toInt(), ScheduleWidgetData.parseColorIntSafe("#93C5FD"))
        assertEquals(0x80123456.toInt(), ScheduleWidgetData.parseColorIntSafe("#80123456"))
        assertEquals(0xFFFFCC99.toInt(), ScheduleWidgetData.parseColorIntSafe("invalid"))
    }

    @Test
    fun `buildSmartDayFeed switches to tomorrow courses when today has no remaining classes or todos`() {
        val bundle = sampleBundle()
        val monday = LocalDate.of(2026, 9, 7)
        val zone = java.time.ZoneId.of("Asia/Shanghai")
        val eveningMillis = monday.atTime(19, 0).atZone(zone).toInstant().toEpochMilli()

        // 1. 周一 19:00 课程全部已结束且无待办 -> 自动切到周二课程
        val feedNoTodo = ScheduleWidgetData.buildSmartDayFeed(
            bundle = bundle,
            campusItems = emptyList(),
            nowDate = monday,
            nowTime = LocalTime.of(19, 0),
            nowMillis = eveningMillis,
            zone = zone
        )
        assertTrue(feedNoTodo.isShowingTomorrow)
        assertEquals(monday.plusDays(1), feedNoTodo.displayDate)
        assertEquals(1, feedNoTodo.courses.size)
        assertEquals("计算机网络", feedNoTodo.courses.first().courseName)

        // 2. 周一 19:00 若还有 21:00 截止的未完成待办 -> 仍保持今日视图展示待办
        val pendingTodo = io.github.openschedule.core.model.CampusItem(
            id = 1L,
            title = "提交实验报告",
            dueAtMillis = monday.atTime(21, 0).atZone(zone).toInstant().toEpochMilli(),
            isCompleted = false
        )
        val feedWithTodo = ScheduleWidgetData.buildSmartDayFeed(
            bundle = bundle,
            campusItems = listOf(pendingTodo),
            nowDate = monday,
            nowTime = LocalTime.of(19, 0),
            nowMillis = eveningMillis,
            zone = zone
        )
        assertEquals(false, feedWithTodo.isShowingTomorrow)
        assertEquals(monday, feedWithTodo.displayDate)
        assertEquals(1, feedWithTodo.todos.size)
    }
}
