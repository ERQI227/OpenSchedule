package io.github.openschedule.core.model

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** 从粘贴的学习通 / 微信群通知中提取出的结构化草稿 */
data class ParsedNoticeDraft(
    val category: CampusItemCategory,
    val courseName: String,
    val colorHex: String,
    val title: String,
    val content: String,
    val dueAtMillis: Long?,
    val locationHint: String?,
    val sourceText: String
)

/**
 * 纯本地离线通知智能提取引擎：
 * 面向高校学习通、雨课堂、微信群/QQ群常见作业与调课通知文本，零网络零云端，自动提取：
 * 1. 分类（待办 / 课表异动 / 通知原文）
 * 2. 关联课程名（优先模糊匹配当前课表已有课程并继承课程配色）
 * 3. 截止日期与具体时间（支持绝对日期、月日、今天/明天/后天、本周X/下周X）
 * 4. 标题与教室/调课摘要
 */
object NoticeSmartParser {

    /** 必须明确命中课表/教室/上课调整语境，避免“手机调至静音”等日常用语误判为课表异动 */
    private val scheduleChangePatterns = listOf(
        Regex("调课|停课|补课|换教室|更换教室"),
        Regex("(?:上课)?(?:教室|地点|时间|节次)\\s*(?:改为|改至|变更为|调整为|换到|换至|调至|推迟至|提前至|顺延至)"),
        Regex("(?:本周|下周|明天|今天|周[一二三四五六日天]).{0,10}(?:课|实验课|体育课).{0,10}(?:改到|改至|调至|换到|暂停|取消)")
    )

    private val todoKeywords = listOf(
        "作业", "实验报告", "实验", "提交", "截止", "DDL", "ddl", "测验", "考试",
        "签到", "论文", "大作业", "章节测试", "随堂测试", "打卡", "问卷", "报名",
        "汇报", "答辩", "任务点", "学习通", "活动时间", "到场", "准时入座",
        "观看", "班会", "开会", "讲座", "集合", "培训", "面试",
        "晚点名", "点名", "查寝", "体测", "体检", "早自习", "晚自习", "团日活动"
    )

    private val nonCourseBookPrefixes = listOf(
        "影片", "电影", "纪录片", "视频", "短片", "话剧", "书籍", "图书",
        "小说", "文章", "文件", "条例", "办法", "方案", "通知", "指南", "报告"
    )

    /** 解析单条通知文本（供粘贴提取弹窗实时预览与一键入库） */
    fun parse(
        rawText: String,
        knownCourses: List<Course> = emptyList(),
        now: LocalDateTime = LocalDateTime.now(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ParsedNoticeDraft {
        val cleaned = rawText.trim().replace("\r\n", "\n")
        if (cleaned.isBlank()) {
            return ParsedNoticeDraft(
                category = CampusItemCategory.TODO,
                courseName = "",
                colorHex = "#FFCC99",
                title = "",
                content = "",
                dueAtMillis = null,
                locationHint = null,
                sourceText = ""
            )
        }

        val category = detectCategory(cleaned)
        val matchedCourse = matchKnownCourse(cleaned, knownCourses)
        val courseName = matchedCourse?.name ?: extractFallbackCourseName(cleaned)
        val colorHex = matchedCourse?.colorHex
            ?.takeIf { CoursePalette.isValidHexColor(it) && !CoursePalette.isLegacyColor(it) }
            ?: if (courseName.isNotBlank()) CoursePalette.pickForName(courseName) else "#FFCC99"

        val dueDateTime = extractDueDateTime(cleaned, now)
        val dueAtMillis = dueDateTime?.atZone(zoneId)?.toInstant()?.toEpochMilli()
        val locationHint = extractLocationHint(cleaned)
        val title = extractTitle(cleaned, courseName, category, locationHint)
        val summaryContent = buildContentSummary(cleaned, locationHint)

        return ParsedNoticeDraft(
            category = category,
            courseName = courseName,
            colorHex = colorHex,
            title = title,
            content = summaryContent,
            dueAtMillis = dueAtMillis,
            locationHint = locationHint,
            sourceText = cleaned
        )
    }

    private fun detectCategory(text: String): CampusItemCategory {
        val lower = text.lowercase()
        val hasChange = scheduleChangePatterns.any { it.containsMatchIn(text) }
        val hasTodo = todoKeywords.any { lower.contains(it.lowercase()) }
        return when {
            hasChange && !text.contains("作业") && !text.contains("实验报告") && !text.contains("提交") ->
                CampusItemCategory.SCHEDULE_CHANGE
            hasChange && (text.contains("调课") || text.contains("停课") || text.contains("补课") || text.contains("换教室")) ->
                CampusItemCategory.SCHEDULE_CHANGE
            hasTodo -> CampusItemCategory.TODO
            else -> CampusItemCategory.NOTICE
        }
    }

    /** 优先按课程名长度降序匹配当前课表已有课程（避免短名误命中），也支持去掉罗马数字/括注后的模糊匹配 */
    private fun matchKnownCourse(text: String, courses: List<Course>): Course? {
        if (courses.isEmpty()) return null
        val sorted = courses.sortedByDescending { it.name.length }
        // 1. 精确包含
        sorted.firstOrNull { c -> c.name.isNotBlank() && text.contains(c.name, ignoreCase = true) }?.let { return it }
        // 2. 去除括号/后缀（如「高等数学A」「大学英语Ⅰ」）后核心词匹配
        val normalizedText = text.replace(Regex("[\\s（）()【】《》]"), "")
        return sorted.firstOrNull { c ->
            val core = c.name
                .replace(Regex("[（(].*?[）)]"), "")
                .replace(Regex("[ⅠⅡⅢⅣⅤ1-4A-D]+$"), "")
                .trim()
            core.length >= 2 && normalizedText.contains(core, ignoreCase = true)
        }
    }

    private fun extractFallbackCourseName(text: String): String {
        // 模式 1：课程：xxx / 科目：xxx
        val labelMatch = Regex("(?:课程|科目|班级)[名称]*\\s*[：:]\\s*([^\\n，。；;]{2,24})").find(text)
        if (labelMatch != null) return labelMatch.groupValues[1].trim()

        // 模式 2：《课程名》（跳过前面紧跟“影片/电影/书籍/条例”等非课程书名号）
        for (bookMatch in Regex("《([^》\\n]{2,22})》").findAll(text)) {
            val startIdx = (bookMatch.range.first - 6).coerceAtLeast(0)
            val prefix = text.substring(startIdx, bookMatch.range.first)
            if (nonCourseBookPrefixes.none { prefix.contains(it) }) {
                return bookMatch.groupValues[1].trim()
            }
        }

        // 模式 3：【课程名/组织名】
        val bracketMatch = Regex("【([^】\\n]{2,20})】").find(text)
        if (bracketMatch != null) {
            val candidate = bracketMatch.groupValues[1].trim()
            if (candidate !in setOf("通知", "重要通知", "作业通知", "调课通知", "学习通", "紧急", "提醒", "教务通知", "活动通知")) {
                return candidate
            }
        }

        // 模式 4：群通知开头称呼，如「青马班全体学员：」「计科2301班全体同学：」-> 提取组织名「青马班」
        val firstNonEmpty = text.lines().map { it.trim() }.firstOrNull { it.isNotBlank() }.orEmpty()
        val audienceMatch = Regex("^([\\u4e00-\\u9fa5A-Za-z0-9]{2,14}?)(?:全体学员|全体成员|全体同学|各位同学|各位学员)\\s*[：:]?$")
            .find(firstNonEmpty)
        if (audienceMatch != null) {
            return audienceMatch.groupValues[1].trim()
        }
        return ""
    }

    /** 提取截止或异动日期时间 */
    internal fun extractDueDateTime(text: String, now: LocalDateTime): LocalDateTime? {
        // 先提取明确时间（HH:mm），若无则默认 23:59（待办）
        val timeRegex = Regex("(?:(上午|下午|晚上|晚|中午)\\s*)?([01]?\\d|2[0-3])\\s*[:：点时]\\s*([0-5]\\d)?(?:分)?")
        fun parseTimeNear(segment: String): LocalTime? {
            val m = timeRegex.find(segment) ?: return null
            val period = m.groupValues[1]
            var hour = m.groupValues[2].toIntOrNull() ?: return null
            val minute = m.groupValues[3].toIntOrNull() ?: 0
            if ((period == "下午" || period == "晚上" || period == "晚") && hour in 1..11) {
                hour += 12
            } else if (period == "中午" && hour in 1..10) {
                hour += 12
            }
            if (hour !in 0..23 || minute !in 0..59) return null
            return LocalTime.of(hour, minute)
        }

        // 优先截取“活动时间/截止/之前/前提交/于”后面的上下文，降低误命中发布时间的概率
        val deadlineAnchor = Regex("(?:活动时间|上课时间|会议时间|开始时间|截止时间|提交时间|截止|截稿|截至|DDL|ddl|改至|改到|调至|补课时间)[^\\n]{0,48}")
            .find(text)?.value
        val searchOrder = listOfNotNull(deadlineAnchor, text)

        for (target in searchOrder) {
            // 1. 完整年月日：2026-12-08 / 2026/12/8 / 2026年12月8日
            val fullDateRegex = Regex("(20\\d{2})[-/.年]\\s*(\\d{1,2})[-/.月]\\s*(\\d{1,2})[日号]?")
            fullDateRegex.find(target)?.let { m ->
                val y = m.groupValues[1].toInt()
                val mo = m.groupValues[2].toInt()
                val d = m.groupValues[3].toInt()
                val date = runCatching { LocalDate.of(y, mo, d) }.getOrNull()
                if (date != null) {
                    val tail = target.substring(m.range.last + 1).take(16)
                    val time = parseTimeNear(tail) ?: LocalTime.of(23, 59)
                    return LocalDateTime.of(date, time)
                }
            }

            // 2. 月日：12月8日 / 12-08 / 12/8
            val mdRegex = Regex("(?<!\\d)(\\d{1,2})\\s*(?:月|[-/])\\s*(\\d{1,2})[日号]?(?!\\d)")
            mdRegex.find(target)?.let { m ->
                val mo = m.groupValues[1].toInt()
                val d = m.groupValues[2].toInt()
                if (mo in 1..12 && d in 1..31) {
                    var year = now.year
                    var candidate = runCatching { LocalDate.of(year, mo, d) }.getOrNull()
                    // 若该月日已经过去超过 6 个月，自动顺延到下一年（如 12 月看明年 1 月考试）
                    if (candidate != null && candidate.isBefore(now.toLocalDate().minusMonths(6))) {
                        year += 1
                        candidate = runCatching { LocalDate.of(year, mo, d) }.getOrNull()
                    }
                    if (candidate != null) {
                        val tail = target.substring(m.range.last + 1).take(16)
                        val time = parseTimeNear(tail) ?: LocalTime.of(23, 59)
                        return LocalDateTime.of(candidate, time)
                    }
                }
            }

            // 3. 相对日期：今天 / 今晚 / 明天 / 明晚 / 后天
            val relDayRegex = Regex("(今天|今日|今晚|明天|明日|明晚|后天|大后天)")
            relDayRegex.find(target)?.let { m ->
                val kw = m.groupValues[1]
                val addDays = when (kw) {
                    "今天", "今日", "今晚" -> 0L
                    "明天", "明日", "明晚" -> 1L
                    "后天" -> 2L
                    "大后天" -> 3L
                    else -> 0L
                }
                val date = now.toLocalDate().plusDays(addDays)
                val tail = target.substring(m.range.last + 1).take(16)
                val time = parseTimeNear(tail) ?: if (kw.endsWith("晚")) LocalTime.of(22, 0) else LocalTime.of(23, 59)
                return LocalDateTime.of(date, time)
            }

            // 4. 相对星期：本周五 / 这周三 / 下周一 / 周日
            val relWeekRegex = Regex("(本周|这周|下周)?(?:星期|周)([一二三四五六日天])")
            relWeekRegex.find(target)?.let { m ->
                val prefix = m.groupValues[1]
                val dow = when (m.groupValues[2]) {
                    "一" -> DayOfWeek.MONDAY
                    "二" -> DayOfWeek.TUESDAY
                    "三" -> DayOfWeek.WEDNESDAY
                    "四" -> DayOfWeek.THURSDAY
                    "五" -> DayOfWeek.FRIDAY
                    "六" -> DayOfWeek.SATURDAY
                    else -> DayOfWeek.SUNDAY
                }
                val thisMonday = now.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                var date = thisMonday.with(TemporalAdjusters.nextOrSame(dow))
                if (prefix == "下周") {
                    date = date.plusWeeks(1)
                } else if (prefix.isBlank() && date.isBefore(now.toLocalDate())) {
                    date = date.plusWeeks(1)
                }
                val tail = target.substring(m.range.last + 1).take(16)
                val time = parseTimeNear(tail) ?: LocalTime.of(23, 59)
                return LocalDateTime.of(date, time)
            }
        }
        return null
    }

    private fun extractLocationHint(text: String): String? {
        val patterns = listOf(
            Regex("(?:活动地点|上课地点|会议地点|集合地点|考试地点|教室|地点|实训室|机房)(?:改为|改至|变更为|调整为|换到|换至|调至|\\s*[：:])\\s*([\\u4e00-\\u9fa5A-Za-z0-9\\-（）()]{2,24})"),
            Regex("(?:改到|改至|换到|换至|调至)\\s*([\\u4e00-\\u9fa5]{1,8}(?:楼|教|馆|室|中心|校区)[\\u4e00-\\u9fa5A-Za-z0-9\\-]{0,12})")
        )
        for (p in patterns) {
            val found = p.find(text)?.groupValues?.getOrNull(1)?.trim()
            if (!found.isNullOrBlank()) return found
        }
        return null
    }

    private fun extractTitle(
        text: String,
        courseName: String,
        category: CampusItemCategory,
        locationHint: String?
    ): String {
        // 1. 显式标题字段：活动主题/作业标题/任务名称/主题：xxx
        Regex("(?:活动主题|活动内容|作业标题|作业名称|任务名称|会议主题|作业|标题|主题)\\s*[：:]\\s*([^\\n，,。；;]{2,36})")
            .find(text)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }?.let { return it }

        // 2. 活动/观影/会议/讲座核心动作短语：如「集中观看红色主题影片《南京照相馆》」「召开年级班会」
        Regex("(?:集中|统一|组织.{0,12}?|开展|举办|举行|召开|参加)?((?:观看|开展|举办|举行|召开|参加)[^\\n，,。；;]{2,32})")
            .find(text)?.groupValues?.getOrNull(1)?.trim()
            ?.takeIf { it.length in 4..34 }?.let { return it }

        // 3. 常见作业名片段：如「第三章作业」「实验报告3」「第4次随堂测验」「期末大作业」
        Regex("(第?[一二三四五六七八九十0-9]+[章讲次节单元]*\\s*(?:作业|实验报告|实验|测验|测试|习题|练习|打卡|论文)\\s*[0-9一二三四五]*)")
            .find(text)?.groupValues?.getOrNull(1)?.replace(Regex("\\s+"), "")
            ?.takeIf { it.length in 2..28 }?.let { return it }

        Regex("((?:实验报告|大作业|课后作业|章节测试|随堂测验|期中考试|期末考试|结课论文)\\s*[0-9一二三四五IVX]*)")
            .find(text)?.groupValues?.getOrNull(1)?.trim()
            ?.takeIf { it.length in 2..28 }?.let { return it }

        // 3.5 高校高频日常事务短语：如「本周日晚点名」「周日晚点名」「主题班会」「体测」「年级大会」「团日活动」
        Regex("((?:(?:本周|这周|下周)(?:星期|周)?[一二三四五六日天]?|(?:星期|周)[一二三四五六日天]|今晚|明晚|明天|今天)?(?:主题)?(?:晚点名|点名|班会|年级大会|团日活动|班团会|查寝|体测|体检|早自习|晚自习))")
            .find(text)?.groupValues?.getOrNull(1)?.trim()
            ?.takeIf { it.length in 2..20 }?.let { return it }

        // 4. 课表异动场景自动概括
        if (category == CampusItemCategory.SCHEDULE_CHANGE) {
            if (!locationHint.isNullOrBlank()) return "上课地点变更为 $locationHint"
            if (text.contains("停课")) return "临时停课通知"
            if (text.contains("补课")) return "补课安排通知"
            if (text.contains("调课")) return "课程调课通知"
        }

        // 5. 回退取第一行有效正文：跳过称呼行以及「时间: / 地点: / 备注:」等纯元数据键值行
        val metadataLineRegex = Regex(
            "^(?:[⚠️📌🔔📢\\u200B\\s]*)?(?:活动)?(?:时间|日期|地点|教室|对象|人员|参与人员|主讲人|联系人|群通知|通知|备注|注意事项|温馨提示|要求)\\s*[：:].*"
        )
        val greetingLineRegex = Regex("^.{2,16}(?:全体学员|全体成员|全体同学|各位同学|各位学员|大家好|同学们好)[：:！!，,。]?$")
        val meaningfulLine = text.lines()
            .map { it.trim().trim('\u200B', '\uFEFF') }
            .firstOrNull { line ->
                line.isNotBlank() &&
                    !greetingLineRegex.matches(line) &&
                    !metadataLineRegex.matches(line)
            }
            .orEmpty()
            .replace(Regex("^【[^】]+】\\s*"), "")
            .let { if (courseName.isNotBlank()) it.removePrefix(courseName).trimStart('：', ':', '-', ' ', '，') else it }
            .trim()

        // 若正文首行是长句，优先提取第一个有意义的分句作为简洁标题
        val compactClause = meaningfulLine
            .split(Regex("[，,。；;！!]"))
            .map { it.trim() }
            .firstOrNull { seg ->
                seg.length >= 4 && !greetingLineRegex.matches(seg)
            }
            ?: meaningfulLine
        return compactClause.ifBlank { text.take(28) }.take(32)
    }

    private fun buildContentSummary(text: String, locationHint: String?): String {
        val compact = text.lines().map { it.trim() }.filter { it.isNotBlank() }.joinToString("\n")
        return if (!locationHint.isNullOrBlank() && !compact.startsWith("地点：")) {
            "地点：$locationHint\n$compact"
        } else {
            compact
        }
    }
}
