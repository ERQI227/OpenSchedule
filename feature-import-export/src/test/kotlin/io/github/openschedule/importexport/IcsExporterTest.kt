package io.github.openschedule.importexport

import io.github.openschedule.core.model.AdjustmentType
import io.github.openschedule.core.model.Course
import io.github.openschedule.core.model.CourseSession
import io.github.openschedule.core.model.DefaultTimeSlots
import io.github.openschedule.core.model.ScheduleAdjustment
import io.github.openschedule.core.model.ScheduleBundle
import io.github.openschedule.core.model.ScheduleConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class IcsExporterTest {

    @Test
    fun `export generates valid RFC5545 calendar honoring holiday and swap day`() {
        // 2026-09-07（周一）第 1 周，共 2 周
        // 第 1 周周一（09-07）放假；第 1 周周六（09-12）补 09-07（第 1 周周一）的课
        val bundle = ScheduleBundle(
            schedule = ScheduleConfig(
                id = 1L,
                name = "测试学期",
                startDate = "2026-09-07",
                totalWeeks = 2
            ),
            timeSlots = DefaultTimeSlots.standard12(),
            courses = listOf(
                Course(
                    id = 10L,
                    name = "高等数学,上;测试",
                    teacher = "张教授",
                    sessions = listOf(
                        CourseSession(
                            id = 100L,
                            dayOfWeek = 1,
                            startNode = 1,
                            endNode = 2,
                            weeks = listOf(1, 2),
                            location = "教A-101"
                        )
                    )
                )
            ),
            adjustments = listOf(
                ScheduleAdjustment(
                    date = "2026-09-07",
                    type = AdjustmentType.HOLIDAY,
                    note = "放假"
                ),
                ScheduleAdjustment(
                    date = "2026-09-12",
                    type = AdjustmentType.SWAP_DAY,
                    sourceDate = "2026-09-07",
                    note = "周末补周一课"
                )
            )
        )

        val result = IcsExporter.export(
            bundle = bundle,
            alarmMinutesBefore = 15,
            dtStampInstant = Instant.parse("2026-09-01T00:00:00Z")
        )

        // 09-07 停课跳过，09-12 补上第 1 周周一，09-14 正常第 2 周周一 => 共 2 条事件
        assertEquals(2, result.eventCount)
        assertTrue(result.content.startsWith("BEGIN:VCALENDAR\r\n"))
        assertTrue(result.content.contains("SUMMARY:高等数学\\,上\\;测试\r\n"))
        assertTrue(result.content.contains("DTSTART;TZID=Asia/Shanghai:20260912T080000\r\n"))
        assertTrue(result.content.contains("DTEND;TZID=Asia/Shanghai:20260912T094000\r\n"))
        assertTrue(result.content.contains("DTSTART;TZID=Asia/Shanghai:20260914T080000\r\n"))
        assertFalse(result.content.contains("DTSTART;TZID=Asia/Shanghai:20260907T080000"))
        assertTrue(result.content.contains("TRIGGER:-PT15M\r\n"))
    }

    @Test
    fun `export includes week 1 sunday class when weekStartDay is Sunday`() {
        // 开学周日 2026-09-06，第 1 周周日有课，不应漏导出
        val bundle = ScheduleBundle(
            schedule = ScheduleConfig(
                id = 2L,
                name = "周日起始学期",
                startDate = "2026-09-07",
                totalWeeks = 1,
                weekStartDay = 7
            ),
            timeSlots = DefaultTimeSlots.standard12(),
            courses = listOf(
                Course(
                    id = 20L,
                    name = "周末选修课",
                    sessions = listOf(
                        CourseSession(
                            id = 201L,
                            dayOfWeek = 7,
                            startNode = 1,
                            endNode = 2,
                            weeks = listOf(1),
                            location = "报告厅"
                        )
                    )
                )
            )
        )
        val result = IcsExporter.export(
            bundle = bundle,
            alarmMinutesBefore = 0,
            dtStampInstant = Instant.parse("2026-09-01T00:00:00Z")
        )
        assertEquals(1, result.eventCount)
        assertTrue(result.content.contains("DTSTART;TZID=Asia/Shanghai:20260906T080000\r\n"))
    }
}
