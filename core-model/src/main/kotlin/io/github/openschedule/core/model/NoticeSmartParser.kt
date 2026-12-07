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

private enum class FieldBucket {
    TITLE,
    TIME,
    LOCATION,
    COURSE_OR_ORG,
    EXCLUDE_META,
    OTHER
}

private data class StructuredField(
    val lineIndex: Int,
    val key: String,
    val rawValue: String,
    val cleanValue: String,
    val bucket: FieldBucket
)

/**
 * 纯本地离线通知智能提取引擎（v2：三层结构化键值对 + 语义桶 + 防误判打分架构）：
 * 1. 预处理与通用键值对解析：自动剥离 〔〕【】[]「」『』 等装饰括号，将“键：值”类群通知归类到标题/时间/地点/课程/排除五大语义桶；
 * 2. 强鲁棒字段抽取：支持同日优先提取更早的「集合/签到/提交」截止时间、中文「点半」时间与全角标点；
 * 3. 非结构化正文候选打分：过滤泛泛抬头（重要通知/各位同学）与注意事项条款，屏蔽「参加人员」误撞「参加活动」。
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
        "观看", "班会", "开会", "讲座", "集合", "出发", "培训", "面试", "实习",
        "晚点名", "点名", "查寝", "体测", "体检", "早自习", "晚自习", "团日活动",
        "清点人数", "校车", "事项"
    )

    private val nonCourseBookPrefixes = listOf(
        "影片", "电影", "纪录片", "视频", "短片", "话剧", "书籍", "图书",
        "小说", "文章", "文件", "条例", "办法", "方案", "通知", "指南", "报告"
    )

    private val genericHeaderLines = setOf(
        "通知", "重要通知", "紧急通知", "群通知", "班级通知", "年级通知",
        "活动通知", "教务通知", "温馨提示", "友情提示", "注意事项", "具体安排如下", "通知如下"
    )

    private val genericBrackets = setOf(
        "通知", "重要通知", "作业通知", "调课通知", "学习通", "紧急", "提醒",
        "教务通知", "活动通知", "班委通知", "年级通知", "紧急通知"
    )

    private val titleKeys = setOf(
        "事项", "活动事项", "通知事项", "实习事项", "主题", "活动主题", "会议主题", "讲座主题",
        "内容", "活动内容", "通知内容", "会议内容", "实习内容", "作业", "作业名称", "作业标题",
        "任务", "任务名称", "项目", "项目名称", "活动", "活动名称", "名称", "标题", "安排",
        "工作安排", "事件", "议题", "考试科目", "测验名称"
    )

    private val timeKeys = setOf(
        "时间", "活动时间", "上课时间", "会议时间", "出发时间", "集合时间", "开始时间",
        "截止时间", "提交时间", "考试时间", "补课时间", "签到时间", "讲座时间", "实习时间",
        "日期", "活动日期", "截止日期", "时间安排"
    )

    private val locationKeys = setOf(
        "地点", "活动地点", "上课地点", "会议地点", "集合地点", "考试地点", "签到地点",
        "实习地点", "报到地点", "讲座地点", "教室", "上课教室", "考场", "地址", "位置",
        "场地", "实训室", "机房", "上车地点"
    )

    private val courseOrOrgKeys = setOf(
        "课程", "课程名称", "科目", "班级", "组织", "主办", "主办方", "主办单位",
        "承办单位", "部门", "学院", "社团"
    )

    private val excludeMetaKeys = setOf(
        "参加人员", "参与人员", "参会人员", "出席人员", "人员", "参加对象", "参与对象",
        "面向对象", "对象", "方式", "出行方式", "交通方式", "签到方式", "提交方式",
        "参与方式", "形式", "跟队老师", "带队老师", "指导老师", "主讲人", "主讲",
        "主持人", "联系人", "负责人", "老师", "教师", "电话", "联系方式", "备注",
        "说明", "注意事项", "温馨提示", "要求", "纪律要求", "群通知", "通知",
        "附件", "链接", "人数", "着装要求", "携带物品"
    )

    /** 解析单条通知文本（供粘贴提取弹窗实时预览与一键入库） */
    fun parse(
        rawText: String,
        knownCourses: List<Course> = emptyList(),
        now: LocalDateTime = LocalDateTime.now(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ParsedNoticeDraft {
        val cleaned = normalizeRawText(rawText)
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

        val fields = extractStructuredFields(cleaned)
        val category = detectCategory(cleaned)
        val matchedCourse = matchKnownCourse(cleaned, knownCourses)
        val courseName = matchedCourse?.name ?: extractFallbackCourseName(cleaned, fields)
        val colorHex = matchedCourse?.colorHex
            ?.takeIf { CoursePalette.isValidHexColor(it) && !CoursePalette.isLegacyColor(it) }
            ?: if (courseName.isNotBlank()) CoursePalette.pickForName(courseName) else "#FFCC99"

        val dueDateTime = extractDueDateTime(cleaned, now, fields)
        val dueAtMillis = dueDateTime?.atZone(zoneId)?.toInstant()?.toEpochMilli()
        val locationHint = extractLocationHint(cleaned, fields)
        val title = extractTitle(cleaned, courseName, category, locationHint, fields)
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

    /** 清理不可见零宽字符并统一换行 */
    private fun normalizeRawText(raw: String): String =
        raw.replace("\r\n", "\n")
            .replace("\r", "\n")
            .replace("\u200B", "")
            .replace("\uFEFF", "")
            .trim()

    /**
     * 剥离装饰性外层括号：如 〔岗位认知实习〕 -> 岗位认知实习、〔湖北科技馆〕 -> 湖北科技馆、
     * 〔12月10日13：30出发，本周四下午〕大家需要在13:15前集合 -> 首段括号值 + 补充文本
     */
    internal fun stripOuterBrackets(raw: String): String {
        var s = raw.trim()
        val pairs = listOf(
            '〔' to '〕',
            '【' to '】',
            '[' to ']',
            '「' to '」',
            '『' to '』',
            '（' to '）',
            '(' to ')'
        )
        var changed = true
        while (changed && s.length >= 2) {
            changed = false
            for ((open, close) in pairs) {
                if (s.first() == open && s.last() == close) {
                    s = s.substring(1, s.length - 1).trim()
                    changed = true
                    break
                }
            }
        }
        return s
    }

    /** 若字段值以装饰括号开头（如 〔湖北科技馆〕(东门集合)），优先取出首括号内干净核心值 */
    private fun extractLeadingBracketOrClean(raw: String): String {
        val trimmed = raw.trim()
        val bracketPairs = listOf(
            Regex("^〔([^〕\\n]{1,40})〕"),
            Regex("^【([^】\\n]{1,40})】"),
            Regex("^\\[([^\\]\\n]{1,40})\\]"),
            Regex("^「([^」\\n]{1,40})」"),
            Regex("^『([^』\\n]{1,40})』")
        )
        for (p in bracketPairs) {
            val m = p.find(trimmed)
            if (m != null) {
                val inner = m.groupValues[1].trim()
                val rest = trimmed.substring(m.range.last + 1).trim()
                // 若后面没有补充关键正文，或首括号内已是完整值，直接返回括号内核心值
                if (rest.isEmpty() || rest.startsWith("（") || rest.startsWith("(") || inner.length >= 2) {
                    return inner
                }
            }
        }
        return stripOuterBrackets(trimmed)
    }

    /** 第 1 层：把任意“键：值”通知行解析为结构化字段并映射语义桶 */
    private fun extractStructuredFields(text: String): List<StructuredField> {
        val kvLineRegex = Regex(
            "^(?:[⚠️📌🔔📢👉📍⏰📅✅🔹🔸•\\-*\\s]*)?(?:\\d{1,2}[.、)）]\\s*)?([\\u4e00-\\u9fa5A-Za-z]{2,8})\\s*[：:]\\s*(.+)$"
        )
        val result = mutableListOf<StructuredField>()
        text.lines().forEachIndexed { idx, rawLine ->
            val line = rawLine.trim()
            if (line.isBlank()) return@forEachIndexed
            val match = kvLineRegex.find(line) ?: return@forEachIndexed
            val key = match.groupValues[1].trim()
            val rawVal = match.groupValues[2].trim()
            if (rawVal.isEmpty()) return@forEachIndexed
            // 避免把「全体学员：」「各位同学：」当成键值（这类行 value 通常为空或长句，排除称呼词）
            if (key.endsWith("学员") || key.endsWith("同学") || key.endsWith("成员")) return@forEachIndexed

            val bucket = classifyFieldKey(key)
            val cleanVal = extractLeadingBracketOrClean(rawVal)
            result += StructuredField(
                lineIndex = idx,
                key = key,
                rawValue = rawVal,
                cleanValue = cleanVal,
                bucket = bucket
            )
        }
        return result
    }

    private fun classifyFieldKey(key: String): FieldBucket {
        if (key in excludeMetaKeys) return FieldBucket.EXCLUDE_META
        if (key in titleKeys) return FieldBucket.TITLE
        if (key in timeKeys) return FieldBucket.TIME
        if (key in locationKeys) return FieldBucket.LOCATION
        if (key in courseOrOrgKeys) return FieldBucket.COURSE_OR_ORG

        // 语义尾缀泛化匹配，防止遗漏“带队教师 / 出行方式 / 参会对象”等变体键名
        return when {
            key.endsWith("人员") || key.endsWith("对象") || key.endsWith("老师") ||
                key.endsWith("教师") || key.endsWith("方式") || key.endsWith("形式") ||
                key.endsWith("要求") || key.endsWith("提示") || key.endsWith("注意") ||
                key.endsWith("联系") || key.endsWith("电话") || key.endsWith("备注") ||
                key.endsWith("人数") || key.endsWith("链接") || key.endsWith("附件") -> FieldBucket.EXCLUDE_META
            key.endsWith("地点") || key.endsWith("教室") || key.endsWith("地址") ||
                key.endsWith("考场") || key.endsWith("场地") -> FieldBucket.LOCATION
            key.endsWith("时间") || key.endsWith("日期") -> FieldBucket.TIME
            key.endsWith("事项") || key.endsWith("主题") || key.endsWith("内容") ||
                key.endsWith("任务") || key.endsWith("作业") || key.endsWith("项目") ||
                key.endsWith("标题") -> FieldBucket.TITLE
            key.endsWith("课程") || key.endsWith("科目") || key.endsWith("单位") ||
                key.endsWith("班级") -> FieldBucket.COURSE_OR_ORG
            else -> FieldBucket.OTHER
        }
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
        sorted.firstOrNull { c -> c.name.isNotBlank() && text.contains(c.name, ignoreCase = true) }?.let { return it }
        val normalizedText = text.replace(Regex("[\\s（）()【】〔〕《》「」『』]"), "")
        return sorted.firstOrNull { c ->
            val core = c.name
                .replace(Regex("[（(].*?[）)]"), "")
                .replace(Regex("[ⅠⅡⅢⅣⅤ1-4A-D]+$"), "")
                .trim()
            core.length >= 2 && normalizedText.contains(core, ignoreCase = true)
        }
    }

    private fun extractFallbackCourseName(text: String, fields: List<StructuredField>): String {
        // 1. 优先从结构化 COURSE_OR_ORG 桶提取（如 课程：高等数学 / 班级：软件2301）
        fields.firstOrNull { it.bucket == FieldBucket.COURSE_OR_ORG }?.cleanValue
            ?.takeIf { it.length in 2..24 && it !in setOf("全体人员", "全体同学", "全体学员", "全体成员") }
            ?.let { return it }

        // 2. 《课程名》（跳过前面紧跟“影片/电影/书籍/条例”等非课程书名号）
        for (bookMatch in Regex("《([^》\\n]{2,22})》").findAll(text)) {
            val startIdx = (bookMatch.range.first - 6).coerceAtLeast(0)
            val prefix = text.substring(startIdx, bookMatch.range.first)
            if (nonCourseBookPrefixes.none { prefix.contains(it) }) {
                return bookMatch.groupValues[1].trim()
            }
        }

        // 3. 【课程名/组织名】
        val bracketMatch = Regex("【([^】\\n]{2,20})】").find(text)
        if (bracketMatch != null) {
            val candidate = bracketMatch.groupValues[1].trim()
            if (candidate !in genericBrackets) {
                return candidate
            }
        }

        // 4. 群通知开头称呼，如「青马班全体学员：」「计科2301班全体同学：」-> 提取组织名「青马班」
        val firstNonEmpty = text.lines().map { it.trim() }.firstOrNull { it.isNotBlank() }.orEmpty()
        val audienceMatch = Regex("^([\\u4e00-\\u9fa5A-Za-z0-9]{2,14}?)(?:全体学员|全体成员|全体同学|各位同学|各位学员)\\s*[：:]?$")
            .find(firstNonEmpty)
        if (audienceMatch != null) {
            return audienceMatch.groupValues[1].trim()
        }
        return ""
    }

    /** 提取截止或活动日期时间（优先解析结构化时间字段，同日优先识别更早的「集合/签到/提交」截止时间） */
    internal fun extractDueDateTime(text: String, now: LocalDateTime): LocalDateTime? =
        extractDueDateTime(text, now, extractStructuredFields(text))

    private fun extractDueDateTime(
        text: String,
        now: LocalDateTime,
        fields: List<StructuredField>
    ): LocalDateTime? {
        // 兼容 13:30、13：30、下午3点半、晚上8点、13时15分
        val timeRegex = Regex("(?:(上午|下午|晚上|晚|中午)\\s*)?([01]?\\d|2[0-3])\\s*(?:[:：]\\s*([0-5]\\d)|[点时]\\s*(半|[0-5]\\d)?(?:分)?)")

        fun parseSingleTime(m: MatchResult): LocalTime? {
            val period = m.groupValues[1]
            var hour = m.groupValues[2].toIntOrNull() ?: return null
            val minFromColon = m.groupValues[3]
            val minFromWord = m.groupValues[4]
            val minute = when {
                minFromColon.isNotEmpty() -> minFromColon.toIntOrNull() ?: return null
                minFromWord == "半" -> 30
                minFromWord.isNotEmpty() -> minFromWord.toIntOrNull() ?: return null
                else -> 0
            }
            if ((period == "下午" || period == "晚上" || period == "晚") && hour in 1..11) {
                hour += 12
            } else if (period == "中午" && hour in 1..10) {
                hour += 12
            }
            if (hour !in 0..23 || minute !in 0..59) return null
            return LocalTime.of(hour, minute)
        }

        fun parseTimeWithActionPriority(contextSegment: String, afterDateSegment: String): LocalTime? {
            // 优先识别同一行/邻近语境中明确的「HH:mm前集合/签到/到场/提交/入座/截止」时间
            val earlyActionRegex = Regex(
                "(?:(上午|下午|晚上|晚|中午)\\s*)?([01]?\\d|2[0-3])\\s*(?:[:：]\\s*([0-5]\\d)|[点时]\\s*(半|[0-5]\\d)?(?:分)?)\\s*(?:前|之前|以前|准时)?\\s*(?:集合|签到|到场|入座|提交|上交|截止|报到)"
            )
            val earlyTime = earlyActionRegex.find(contextSegment)?.let { parseSingleTime(it) }
            val primaryTime = timeRegex.find(afterDateSegment)?.let { parseSingleTime(it) }
                ?: timeRegex.find(contextSegment)?.let { parseSingleTime(it) }
            return when {
                earlyTime != null && primaryTime != null ->
                    if (earlyTime.isBefore(primaryTime)) earlyTime else primaryTime
                earlyTime != null -> earlyTime
                else -> primaryTime
            }
        }

        // 搜索顺序：1) 结构化时间桶完整行；2) 时间关键词锚点片段；3) 全文
        val timeFieldValues = fields.filter { it.bucket == FieldBucket.TIME }.map { it.rawValue }
        val deadlineAnchor = Regex("(?:活动时间|上课时间|会议时间|开始时间|出发时间|集合时间|截止时间|提交时间|考试时间|截止|截稿|截至|DDL|ddl|改至|改到|调至|补课时间)[^\\n]{0,64}")
            .find(text)?.value
        val searchOrder = buildList {
            addAll(timeFieldValues)
            if (deadlineAnchor != null) add(deadlineAnchor)
            add(text)
        }

        for (target in searchOrder) {
            // 1. 完整年月日：2026-12-08 / 2026/12/8 / 2026年12月8日
            val fullDateRegex = Regex("(20\\d{2})[-/.年]\\s*(\\d{1,2})[-/.月]\\s*(\\d{1,2})[日号]?")
            fullDateRegex.find(target)?.let { m ->
                val date = runCatching {
                    LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
                }.getOrNull()
                if (date != null) {
                    val tail = target.substring(m.range.last + 1).take(24)
                    val ctx = target.substring(m.range.first).take(64)
                    val time = parseTimeWithActionPriority(ctx, tail) ?: LocalTime.of(23, 59)
                    return LocalDateTime.of(date, time)
                }
            }

            // 2. 月日：12月10日 / 12-10 / 12/10（严格排除「3-4节」「1-16周」「1-2章」等非日期区间）
            val mdRegex = Regex(
                "(?<!\\d)(?<![:：])(\\d{1,2})\\s*(?:月|[-/])\\s*(\\d{1,2})(?:[日号])?(?![\\d:：节周章讲次楼室班人分秒点时个天年座])"
            )
            for (m in mdRegex.findAll(target)) {
                val mo = m.groupValues[1].toInt()
                val d = m.groupValues[2].toInt()
                if (mo !in 1..12 || d !in 1..31) continue
                // 若使用 - 或 / 连接且无「月/日/号」字样，排除明显像时间或节次前缀（例如前面紧邻「第」）
                val matchedText = m.value
                val hasDateUnit = matchedText.contains('月') || matchedText.contains('日') || matchedText.contains('号')
                val prevChar = if (m.range.first > 0) target[m.range.first - 1] else null
                if (!hasDateUnit && prevChar == '第') continue

                // 兼容非闰年解析 2月29日：向后查找最近一个有效年份（最多 +4 年）
                var candidate: LocalDate? = null
                val threshold = now.toLocalDate().minusMonths(6)
                for (yearOffset in 0..4) {
                    val tryDate = runCatching { LocalDate.of(now.year + yearOffset, mo, d) }.getOrNull() ?: continue
                    if (yearOffset == 0 && tryDate.isBefore(threshold)) continue
                    candidate = tryDate
                    break
                }
                if (candidate != null) {
                    val tail = target.substring(m.range.last + 1).take(24)
                    val ctx = target.substring(m.range.first).take(64)
                    val time = parseTimeWithActionPriority(ctx, tail) ?: LocalTime.of(23, 59)
                    return LocalDateTime.of(candidate, time)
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
                val tail = target.substring(m.range.last + 1).take(24)
                val ctx = target.substring(m.range.first).take(64)
                val time = parseTimeWithActionPriority(ctx, tail)
                    ?: if (kw.endsWith("晚")) LocalTime.of(22, 0) else LocalTime.of(23, 59)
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
                val tail = target.substring(m.range.last + 1).take(24)
                val ctx = target.substring(m.range.first).take(64)
                val time = parseTimeWithActionPriority(ctx, tail) ?: LocalTime.of(23, 59)
                return LocalDateTime.of(date, time)
            }
        }
        return null
    }

    private fun extractLocationHint(text: String, fields: List<StructuredField>): String? {
        // 1. 优先直接从结构化 LOCATION 桶取干净值（自动剥离 〔〕【】[]「」 等装饰括号）
        fields.firstOrNull { it.bucket == FieldBucket.LOCATION }?.let { field ->
            val cleaned = field.cleanValue
                .split(Regex("[，,。；;]"))
                .firstOrNull()
                ?.trim()
                ?.take(28)
            if (!cleaned.isNullOrBlank()) return cleaned
        }

        // 2. 行内非结构化地点模式（兼容带装饰括号的“地点：〔湖北科技馆〕”和“改至 关山校区实训室8605”）
        val patterns = listOf(
            Regex("(?:活动地点|上课地点|会议地点|集合地点|考试地点|实习地点|教室|地点|考场|实训室|机房)(?:改为|改至|变更为|调整为|换到|换至|调至|\\s*[：:])\\s*([〔【\\[「『（(\\u4e00-\\u9fa5A-Za-z0-9\\-〕】\\]」』）)]{2,30})"),
            Regex("(?:改到|改至|换到|换至|调至|前往)\\s*([\\u4e00-\\u9fa5]{1,10}(?:楼|教|馆|室|中心|校区|广场|操场|礼堂)[\\u4e00-\\u9fa5A-Za-z0-9\\-]{0,12})")
        )
        for (p in patterns) {
            val found = p.find(text)?.groupValues?.getOrNull(1)?.let { extractLeadingBracketOrClean(it) }
            if (!found.isNullOrBlank()) return found.take(28)
        }
        return null
    }

    private fun extractTitle(
        text: String,
        courseName: String,
        category: CampusItemCategory,
        locationHint: String?,
        fields: List<StructuredField>
    ): String {
        // 1. 最高优先级：结构化 TITLE 桶（事项 / 主题 / 活动内容 / 作业标题 / 会议主题 / 任务名称...）
        fields.firstOrNull { it.bucket == FieldBucket.TITLE }?.cleanValue
            ?.split(Regex("[，,。；;]"))
            ?.firstOrNull()
            ?.trim()
            ?.takeIf { it.length in 2..36 }
            ?.let { return it }

        // 2. 常见作业 / 实验 / 测验 / 考试名片段：如「第三章作业」「实验报告3」「期末大作业」
        Regex("(第?[一二三四五六七八九十0-9]+[章讲次节单元]*\\s*(?:作业|实验报告|实验|测验|测试|习题|练习|打卡|论文)\\s*[0-9一二三四五]*)")
            .find(text)?.groupValues?.getOrNull(1)?.replace(Regex("\\s+"), "")
            ?.takeIf { it.length in 2..28 }?.let { return it }

        Regex("((?:实验报告|大作业|课后作业|章节测试|随堂测验|期中考试|期末考试|结课论文)\\s*[0-9一二三四五IVX]*)")
            .find(text)?.groupValues?.getOrNull(1)?.trim()
            ?.takeIf { it.length in 2..28 }?.let { return it }

        // 3. 高校高频日常事务短语：如「本周日晚点名」「主题班会」「体测」「年级大会」「团日活动」「岗位认知实习」
        Regex("((?:(?:本周|这周|下周)(?:星期|周)?[一二三四五六日天]?|(?:星期|周)[一二三四五六日天]|今晚|明晚|明天|今天)?(?:主题|岗位认知|专业认知|认识|生产|毕业)?(?:晚点名|点名|班会|年级大会|团日活动|班团会|查寝|体测|体检|早自习|晚自习|实习))")
            .find(text)?.groupValues?.getOrNull(1)?.trim()
            ?.takeIf { it.length in 2..20 }?.let { return it }

        // 4. 活动/观影/会议/讲座核心动作短语（屏蔽「参加人员/参加对象/参加方式/参会名单」等元数据误撞！）
        val actionRegex = Regex("(?:集中|统一|组织.{0,12}?|开展|举办|举行|召开|参加)?((?:观看|开展|举办|举行|召开|参加)[^\\n，,。；;：:]{2,32})")
        for (m in actionRegex.findAll(text)) {
            val phrase = m.groupValues[1].trim()
            val isMetaNoise = Regex("^参加(?:人员|对象|名单|范围|方式|人数|要求)").containsMatchIn(phrase)
            if (!isMetaNoise && phrase.length in 4..34) {
                return stripOuterBrackets(phrase)
            }
        }

        // 5. 课表异动场景自动概括
        if (category == CampusItemCategory.SCHEDULE_CHANGE) {
            if (!locationHint.isNullOrBlank()) return "上课地点变更为 $locationHint"
            if (text.contains("停课")) return "临时停课通知"
            if (text.contains("补课")) return "补课安排通知"
            if (text.contains("调课")) return "课程调课通知"
        }

        // 6. 候选行打分回退：跳过所有已解析的元数据键值行、泛泛抬头（重要通知）、称呼行与注意事项条款
        val structuredLineIndices = fields.map { it.lineIndex }.toSet()
        val greetingLineRegex = Regex("^.{2,16}(?:全体学员|全体成员|全体同学|各位同学|各位学员|大家好|同学们好)[：:！!，,。]?$")
        val numberedNoteRegex = Regex("^(?:[⚠️📌🔔📢\\s]*)?(?:\\d{1,2}[.、)）]|[一二三四五六七八九十][、.])\\s*.*")
        val closingNoiseRegex = Regex("^(?:收到请回复|@全体成员|请相互转告|谢谢配合|特此通知).*")

        val meaningfulLine = text.lines()
            .mapIndexed { idx, raw -> idx to raw.trim() }
            .firstOrNull { (idx, line) ->
                if (line.isBlank()) return@firstOrNull false
                if (idx in structuredLineIndices) return@firstOrNull false
                val bare = stripOuterBrackets(line).trimEnd('：', ':', '！', '!', '。')
                if (bare in genericHeaderLines) return@firstOrNull false
                if (greetingLineRegex.matches(line)) return@firstOrNull false
                if (numberedNoteRegex.matches(line)) return@firstOrNull false
                if (closingNoiseRegex.matches(line)) return@firstOrNull false
                true
            }
            ?.second
            .orEmpty()
            .replace(Regex("^【[^】]+】\\s*"), "")
            .let { if (courseName.isNotBlank()) it.removePrefix(courseName).trimStart('：', ':', '-', ' ', '，') else it }
            .trim()

        val compactClause = meaningfulLine
            .split(Regex("[，,。；;！!]"))
            .map { stripOuterBrackets(it.trim()) }
            .firstOrNull { seg ->
                seg.length >= 4 && !greetingLineRegex.matches(seg) && seg !in genericHeaderLines
            }
            ?: stripOuterBrackets(meaningfulLine)

        return compactClause.ifBlank { text.lines().firstOrNull { it.isNotBlank() }?.take(28).orEmpty() }.take(32)
    }

    private fun buildContentSummary(text: String, locationHint: String?): String {
        val compact = text.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .joinToString("\n")
        val prefix = if (!locationHint.isNullOrBlank() && !compact.startsWith("地点：")) {
            "地点：$locationHint\n"
        } else {
            ""
        }
        return (prefix + compact).take(400)
    }
}
