package io.github.openschedule.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

    @Test
    fun `parses structured internship notice with tortoise brackets and earlier gather time`() {
        val text = """
            重要通知
            事项：〔岗位认知实习〕
            时间：〔12月10日13：30出发，本周四下午〕大家需要在13:15前集合，清点人数
            地点：〔湖北科技馆〕
            方式：〔校车接送〕
            参加人员：〔全体人员〕
            跟队老师：鲍毅
        """.trimIndent()
        val draft = NoticeSmartParser.parse(text, knownCourses, LocalDateTime.of(2026, 12, 7, 16, 0), zone)

        assertEquals(CampusItemCategory.TODO, draft.category)
        assertEquals("岗位认知实习", draft.title)
        assertEquals("湖北科技馆", draft.locationHint)
        assertNotNull(draft.dueAtMillis)
        val parsedDt = LocalDateTime.ofInstant(Instant.ofEpochMilli(draft.dueAtMillis!!), zone)
        // 同日优先提取更早的集合时间 13:15，避免错过集合清点人数
        assertEquals(LocalDateTime.of(2026, 12, 10, 13, 15), parsedDt)
    }

    @Test
    fun `parses lecture notice with Chinese half-hour expression and corner brackets`() {
        val text = """
            【学术讲座】
            主题：「大模型时代的前端工程实践」
            主讲人：李明教授
            时间：明天晚上7点半
            地点：【学术报告厅201】
            参与人员：全院本科生
        """.trimIndent()
        val draft = NoticeSmartParser.parse(text, knownCourses, fixedNow, zone)

        assertEquals(CampusItemCategory.TODO, draft.category)
        assertEquals("大模型时代的前端工程实践", draft.title)
        assertEquals("学术报告厅201", draft.locationHint)
        assertEquals("学术讲座", draft.courseName)
        val parsedDt = LocalDateTime.ofInstant(Instant.ofEpochMilli(draft.dueAtMillis!!), zone)
        assertEquals(LocalDateTime.of(2026, 12, 2, 19, 30), parsedDt)
    }

    @Test
    fun `parses class meeting structured key-value notice without picking host or attendees`() {
        val text = """
            紧急通知
            参会人员：软件2401全体同学
            主持人：张班长
            会议内容：期末考试诚信教育主题班会
            会议时间：12月12日 19:00
            会议地点：明理楼B302
        """.trimIndent()
        val draft = NoticeSmartParser.parse(text, knownCourses, fixedNow, zone)

        assertEquals(CampusItemCategory.TODO, draft.category)
        assertEquals("期末考试诚信教育主题班会", draft.title)
        assertEquals("明理楼B302", draft.locationHint)
        val parsedDt = LocalDateTime.ofInstant(Instant.ofEpochMilli(draft.dueAtMillis!!), zone)
        assertEquals(LocalDateTime.of(2026, 12, 12, 19, 0), parsedDt)
    }

    @Test
    fun `parses exam notice with exam room and subject`() {
        val text = """
            考试科目：高等数学A
            考试时间：2026-12-20 09:00
            考场：教一楼402
            注意事项：请携带学生证与身份证
        """.trimIndent()
        val draft = NoticeSmartParser.parse(text, knownCourses, fixedNow, zone)

        assertEquals(CampusItemCategory.TODO, draft.category)
        assertEquals("高等数学A", draft.courseName)
        assertEquals("高等数学A", draft.title)
        assertEquals("教一楼402", draft.locationHint)
        val parsedDt = LocalDateTime.ofInstant(Instant.ofEpochMilli(draft.dueAtMillis!!), zone)
        assertEquals(LocalDateTime.of(2026, 12, 20, 9, 0), parsedDt)
    }

    @Test
    fun `parses fitness test notice with gather location and skips generic header`() {
        val text = """
            重要通知
            各位同学：
            本周末体测补测将于本周六上午9:00开始，请提前15分钟到场热身。
            集合地点：东区田径场主席台
            着装要求：运动服与运动鞋
        """.trimIndent()
        val draft = NoticeSmartParser.parse(text, knownCourses, fixedNow, zone)

        assertEquals(CampusItemCategory.TODO, draft.category)
        assertEquals("体测", draft.title)
        assertEquals("东区田径场主席台", draft.locationHint)
        val parsedDt = LocalDateTime.ofInstant(Instant.ofEpochMilli(draft.dueAtMillis!!), zone)
        assertEquals(LocalDateTime.of(2026, 12, 5, 9, 0), parsedDt)
    }

    @Test
    fun `does not misparse section range or week range as month-day date`() {
        // 2026-12-01 是周二，本周三是 2026-12-02；不能把「3-4节」「1-16周」误判成 3月4日 或 1月16日
        val text = "【调课通知】高等数学A 本周三3-4节停课，1-16周其余时间正常上课。"
        val draft = NoticeSmartParser.parse(text, knownCourses, fixedNow, zone)

        assertEquals(CampusItemCategory.SCHEDULE_CHANGE, draft.category)
        assertNotNull(draft.dueAtMillis)
        val parsedDt = LocalDateTime.ofInstant(Instant.ofEpochMilli(draft.dueAtMillis!!), zone)
        assertEquals(LocalDateTime.of(2026, 12, 2, 23, 59), parsedDt)
    }

    @Test
    fun `parses Feb 29 correctly across non-leap year to next leap year`() {
        val text = "请于2月29日 18:00前提交创新项目结题材料。"
        val draft = NoticeSmartParser.parse(text, knownCourses, fixedNow, zone)

        assertNotNull(draft.dueAtMillis)
        val parsedDt = LocalDateTime.ofInstant(Instant.ofEpochMilli(draft.dueAtMillis!!), zone)
        // 2026、2027 均为平年，应顺延至 2028 年闰年 2 月 29 日
        assertEquals(LocalDateTime.of(2028, 2, 29, 18, 0), parsedDt)
    }

    @Test
    fun `handles blank input safely`() {
        val draft = NoticeSmartParser.parse("   \n  ", knownCourses, fixedNow, zone)
        assertEquals("", draft.title)
        assertNull(draft.dueAtMillis)
        assertNull(draft.locationHint)
    }
}
