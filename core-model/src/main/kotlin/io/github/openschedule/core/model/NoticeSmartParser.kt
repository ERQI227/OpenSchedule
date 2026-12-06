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

    private val scheduleChangeKeywords = listOf(
        "调课", "停课", "补课", "换教室", "更换教室", "教室改为", "教室调整",
        "地点改为", "地点调整", "改到", "改至", "调至", "临时调整", "上课地点变更为",
        "上课时间调整", "提前至", "推迟至", "顺延至"
    )

    private val todoKeywords = listOf(
        "作业", "实验报告", "实验", "提交", "截止", "DDL", "ddl", "测验", "考试",
        "签到", "论文", "大作业", "章节测试", "随堂测试", "打卡", "问卷", "报名",
        "汇报", "答辩", "任务点", "学习通"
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
        val hasChange = scheduleChangeKeywords.any { lower.contains(it.lowercase()) }
        val hasTodo = todoKeywords.any { lower.contains(it.lowercase()) }
        return when {
            hasChange && !text.contains("作业") && !text.contains("实验报告") && !text.contains("提交") ->
                CampusItemCategory.SCHEDULE_CHANGE
            hasChange && (text.contains("教室") || text.contains("停课") || text.contains("调课") || text.contains("补课")) ->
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

        // 模式 2：《课程名》或【课程名】
        val bookMatch = Regex("《([^》\\n]{2,22})》").find(text)
        if (bookMatch != null) return bookMatch.groupValues[1].trim()

        val bracketMatch = Regex("【([^】\\n]{2,20})】").find(text)
        if (bracketMatch != null) {
            val candidate = bracketMatch.groupValues[1].trim()
            if (candidate !in setOf("通知", "重要通知", "作业通知", "调课通知", "学习通", "紧急", "提醒", "教务通知")) {
                return candidate
            }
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

        // 优先截取“截止/之前/前提交/于”后面的上下文，降低误命中发布时间的概率
        val deadlineAnchor = Regex("(?:截止|截稿|提交时间|截止时间|截至|DDL|ddl|改至|改到|调至|补课时间)[^\\n]{0,48}")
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
            Regex("(?:教室|地点|实训室|机房)(?:改为|改至|变更为|调整为|换到|换至|调至|[：:])\\s*([\\u4e00-\\u9fa5A-Za-z0-9\\-（）()]{2,20})"),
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
        // 1. 显式标题字段：作业标题/任务名称/主题：xxx
        Regex("(?:作业标题|作业名称|任务名称|作业|标题|主题)\\s*[：:]\\s*([^\\n，,。；;]{2,36})")
            .find(text)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }?.let { return it }

        // 2. 常见作业名片段：如「第三章作业」「实验报告3」「第4次随堂测验」「期末大作业」
        Regex("(第?[一二三四五六七八九十0-9]+[章讲次节单元]*\\s*(?:作业|实验报告|实验|测验|测试|习题|练习|打卡|论文)\\s*[0-9一二三四五]*)")
            .find(text)?.groupValues?.getOrNull(1)?.replace(Regex("\\s+"), "")
            ?.takeIf { it.length in 2..28 }?.let { return it }

        Regex("((?:实验报告|大作业|课后作业|章节测试|随堂测验|期中考试|期末考试|结课论文)\\s*[0-9一二三四五IVX]*)")
            .find(text)?.groupValues?.getOrNull(1)?.trim()
            ?.takeIf { it.length in 2..28 }?.let { return it }

        // 3. 课表异动场景自动概括
        if (category == CampusItemCategory.SCHEDULE_CHANGE) {
            if (!locationHint.isNullOrBlank()) return "上课地点变更为 $locationHint"
            if (text.contains("停课")) return "临时停课通知"
            if (text.contains("补课")) return "补课安排通知"
            if (text.contains("调课")) return "课程调课通知"
        }

        // 4. 回退取第一行有效文本，去掉已提取的课程名和【通知】前缀
        val firstLine = text.lines()
            .map { it.trim() }
            .firstOrNull { it.isNotBlank() }
            .orEmpty()
            .replace(Regex("^【[^】]+】\\s*"), "")
            .let { if (courseName.isNotBlank()) it.removePrefix(courseName).trimStart('：', ':', '-', ' ', '，') else it }
            .trim()
        return firstLine.ifBlank { text.take(28) }.take(32)
    }

    private fun buildContentSummary(text: String, locationHint: String?): String {
        val compact = text.lines().map { it.trim() }.filter { it.isNotBlank() }.joinToString("\n")
        return if (!locationHint.isNullOrBlank() && !compact.startsWith("变更地点")) {
            "地点变更：$locationHint\n$compact"
        } else {
            compact
        }
    }
}
