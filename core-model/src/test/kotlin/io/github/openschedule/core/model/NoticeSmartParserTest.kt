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

    @Test
    fun `parses campus film activity notice accurately without misclassifying as schedule change`() {
        val text = """
            青马班全体学员：

            为深化红色教育，铭记历史、砥砺初心，现组织青马班全体学员集中观看红色主题影片《南京照相馆》，具体安排通知如下：

            活动时间： 今晚（12月6日）19:30
            活动地点： 8703教室

            ⚠️注意事项：
            1. 请全体学员提前10分钟到场签到，准时入座，不得迟到、早退。
            2. 观影期间请将手机调至静音或震动状态，保持会场安静，不随意走动、交头接耳。
            3. 如有特殊情况无法到场，请提前私信我请假。

            收到请回复@全体成员
        """.trimIndent()
        val draft = NoticeSmartParser.parse(text, knownCourses, LocalDateTime.of(2026, 12, 6, 13, 30), zone)

        assertEquals(CampusItemCategory.TODO, draft.category)
        assertEquals("青马班", draft.courseName)
        assertEquals("观看红色主题影片《南京照相馆》", draft.title)
        assertEquals("8703教室", draft.locationHint)
        assertNotNull(draft.dueAtMillis)
        val parsedDt = LocalDateTime.ofInstant(Instant.ofEpochMilli(draft.dueAtMillis!!), zone)
        assertEquals(LocalDateTime.of(2026, 12, 6, 19, 30), parsedDt)
    }

    @Test
    fun `skips time and location metadata headers when extracting roll call title`() {
        val text = """
            时间:周日 17:00
            地点:6107
            本周日晚点名，将采取学习通二维码扫码现场签到，请大家注意，凡未请假的均需现场扫码签到
        """.trimIndent()
        val draft = NoticeSmartParser.parse(text, knownCourses, LocalDateTime.of(2026, 12, 6, 15, 40), zone)

        assertEquals(CampusItemCategory.TODO, draft.category)
        assertEquals("本周日晚点名", draft.title)
        assertEquals("6107", draft.locationHint)
        assertNotNull(draft.dueAtMillis)
        val parsedDt = LocalDateTime.ofInstant(Instant.ofEpochMilli(draft.dueAtMillis!!), zone)
        assertEquals(LocalDateTime.of(2026, 12, 6, 17, 0), parsedDt)
    }
}
