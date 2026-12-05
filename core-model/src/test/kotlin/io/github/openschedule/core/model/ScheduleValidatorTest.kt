package io.github.openschedule.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleValidatorTest {

    @Test
    fun `formatWeeks formats continuous odd even and discrete weeks`() {
        assertEquals("1-4周", WeekUtils.formatWeeks(listOf(4, 1, 2, 3)))
        assertEquals("1-7周(单)", WeekUtils.formatWeeks(listOf(1, 3, 5, 7)))
        assertEquals("2-8周(双)", WeekUtils.formatWeeks(listOf(2, 4, 6, 8)))
        assertEquals("1-3,6,8-10周", WeekUtils.formatWeeks(listOf(1, 2, 3, 6, 8, 9, 10)))
    }

    @Test
    fun `validate catches conflict and deduplicates exact duplicate sessions`() {
        val bundle = ScheduleBundle(
            schedule = ScheduleConfig(
                name = "2026秋",
                startDate = "2026-09-07",
                totalWeeks = 16,
                maxNodesPerDay = 12
            ),
            courses = listOf(
                Course(
                    name = "高等数学",
                    sessions = listOf(
                        CourseSession(dayOfWeek = 1, startNode = 1, endNode = 2, weeks = listOf(1, 2, 3), location = "A101"),
                        CourseSession(dayOfWeek = 1, startNode = 1, endNode = 2, weeks = listOf(1, 2, 3), location = "A101")
                    )
                ),
                Course(
                    name = "大学英语",
                    sessions = listOf(
                        CourseSession(dayOfWeek = 1, startNode = 2, endNode = 3, weeks = listOf(2, 4), location = "B202")
                    )
                )
            )
        )

        val report = ScheduleValidator.validate(bundle)
        assertTrue(report.canImport)
        assertEquals(1, report.skippedDuplicateCount)
        assertEquals(1, report.normalizedBundle.courses.first().sessions.size)
        assertEquals(1, report.conflicts.size)
    }

    @Test
    fun `validate blocks invalid node range and custom time`() {
        val bundle = ScheduleBundle(
            schedule = ScheduleConfig(name = "异常课表", startDate = "2026-09-07", totalWeeks = 16, maxNodesPerDay = 12),
            courses = listOf(
                Course(
                    name = "测试课",
                    sessions = listOf(
                        CourseSession(dayOfWeek = 1, startNode = 5, endNode = 3, weeks = listOf(1)),
                        CourseSession(
                            dayOfWeek = 2,
                            isCustomTime = true,
                            customStartTime = "19:00",
                            customEndTime = "18:00",
                            weeks = listOf(1)
                        )
                    )
                )
            )
        )

        val report = ScheduleValidator.validate(bundle)
        assertFalse(report.canImport)
        assertEquals(2, report.blockers.size)
    }
}
