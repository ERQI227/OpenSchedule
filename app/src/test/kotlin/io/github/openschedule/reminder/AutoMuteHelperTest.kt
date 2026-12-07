package io.github.openschedule.reminder

import io.github.openschedule.core.model.Course
import io.github.openschedule.core.model.CourseSession
import io.github.openschedule.core.model.ResolvedCourseSession
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalTime

class AutoMuteHelperTest {

    private fun makeSession(name: String, start: String, end: String): ResolvedCourseSession {
        val st = LocalTime.parse(start)
        val et = LocalTime.parse(end)
        val s = CourseSession(dayOfWeek = 1, startNode = 1, endNode = 2, weeks = listOf(1))
        return ResolvedCourseSession(
            course = Course(name = name, sessions = listOf(s)),
            session = s,
            startTimeStr = start,
            endTimeStr = end,
            startTime = st,
            endTime = et,
            teacher = "",
            location = ""
        )
    }

    @Test
    fun `merges back-to-back morning classes within 25min gap and keeps afternoon separate`() {
        val sessions = listOf(
            makeSession("高数", "08:00", "09:40"),
            makeSession("英语", "10:00", "11:40"), // 间隔 20 分钟 -> 合并
            makeSession("数据结构", "14:00", "15:40") // 午休间隔 140 分钟 -> 独立
        )

        val merged = AutoMuteHelper.mergeMuteWindows(sessions, mergeContinuous = true)
        assertEquals(2, merged.size)
        assertEquals(AutoMuteWindow(LocalTime.of(8, 0), LocalTime.of(11, 40)), merged[0])
        assertEquals(AutoMuteWindow(LocalTime.of(14, 0), LocalTime.of(15, 40)), merged[1])

        // 关闭连堂合并时拆回 3 段
        val unmerged = AutoMuteHelper.mergeMuteWindows(sessions, mergeContinuous = false)
        assertEquals(3, unmerged.size)
        assertEquals(AutoMuteWindow(LocalTime.of(8, 0), LocalTime.of(9, 40)), unmerged[0])
        assertEquals(AutoMuteWindow(LocalTime.of(10, 0), LocalTime.of(11, 40)), unmerged[1])
        assertEquals(AutoMuteWindow(LocalTime.of(14, 0), LocalTime.of(15, 40)), unmerged[2])
    }
}
