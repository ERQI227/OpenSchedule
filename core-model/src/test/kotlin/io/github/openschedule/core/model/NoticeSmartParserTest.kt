package io.github.openschedule.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class NoticeSmartParserTest {

    private val knownCourses = listOf(
        Course(id = 1L, name = "高等数学A", teacher = "张老师", colorHex = "#FFCC99"),
        Course(id = 2L, name = "计算思维Ⅰ", teacher = "李老师", colorHex = "#99E6FF"),
        Course(id = 3L, name = "计算机网络基础", teacher = "王老师", colorHex = "#C2C2FF")
    )

    private val fixedNow = LocalDateTime.of(2026, 12, 1, 10, 0)
    private val zone = ZoneId.of("Asia/Shanghai")

    @Test
    fun `parses chaoxing homework notice with course match and deadline`() {
        val text = "【学习通作业提醒】高等数学A 发布了新作业：第三章作业，请同学们于12月8日 23:59前在学习通提交。"
        val draft = NoticeSmartParser.parse(text, knownCourses, fixedNow, zone)

        assertEquals(CampusItemCategory.TODO, draft.category)
        assertEquals("高等数学A", draft.courseName)
        assertEquals("#FFCC99", draft.colorHex)
        assertEquals("第三章作业", draft.title)
        assertNotNull(draft.dueAtMillis)
        val parsedDt = LocalDateTime.ofInstant(Instant.ofEpochMilli(draft.dueAtMillis!!), zone)
        assertEquals(LocalDateTime.of(2026, 12, 8, 23, 59), parsedDt)
    }

    @Test
    fun `parses lab report with fuzzy course match and relative date`() {
        val text = "同学们好，计算思维 实验报告3 请在明天晚上8:30之前上传提交！"
        val draft = NoticeSmartParser.parse(text, knownCourses, fixedNow, zone)

        assertEquals(CampusItemCategory.TODO, draft.category)
        assertEquals("计算思维Ⅰ", draft.courseName)
        assertEquals("#99E6FF", draft.colorHex)
        assertEquals("实验报告3", draft.title)
        val parsedDt = LocalDateTime.ofInstant(Instant.ofEpochMilli(draft.dueAtMillis!!), zone)
        assertEquals(LocalDateTime.of(2026, 12, 2, 20, 30), parsedDt)
    }

    @Test
    fun `parses schedule change notice with classroom change`() {
        val text = "【调课通知】本周四计算机网络基础因机房维护，上课教室改为 关山校区实训室8605，请相互转告。"
        val draft = NoticeSmartParser.parse(text, knownCourses, fixedNow, zone)

        assertEquals(CampusItemCategory.SCHEDULE_CHANGE, draft.category)
        assertEquals("计算机网络基础", draft.courseName)
        assertEquals("#C2C2FF", draft.colorHex)
        assertEquals("关山校区实训室8605", draft.locationHint)
        assertTrue(draft.title.contains("8605"))
    }

    @Test
    fun `parses general notice when no todo or change keyword`() {
        val text = "《概率论与数理统计》本周课程PPT课件已上传至群文件，同学们可自行下载预习。"
        val draft = NoticeSmartParser.parse(text, knownCourses, fixedNow, zone)

        assertEquals(CampusItemCategory.NOTICE, draft.category)
        assertEquals("概率论与数理统计", draft.courseName)
    }
}
