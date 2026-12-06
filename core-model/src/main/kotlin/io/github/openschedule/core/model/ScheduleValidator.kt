package io.github.openschedule.core.model

import java.time.LocalDate
import java.time.LocalTime

/** 校验问题严重等级（对应 PRD L1~L4 分级容错） */
enum class IssueSeverity {
    /** L1/L2 阻断级：必须修复后才可入库 */
    BLOCKER,
    /** L3 告警级：已自动兜底或建议用户确认，允许继续导入 */
    WARNING,
    /** L4 冲突级：同周同时段存在多门课程，允许共存但需高亮标记 */
    CONFLICT
}

data class ValidationIssue(
    val severity: IssueSeverity,
    val path: String,
    val message: String
)

data class ValidationReport(
    val normalizedBundle: ScheduleBundle,
    val issues: List<ValidationIssue>,
    val skippedDuplicateCount: Int = 0
) {
    val blockers: List<ValidationIssue> get() = issues.filter { it.severity == IssueSeverity.BLOCKER }
    val warnings: List<ValidationIssue> get() = issues.filter { it.severity == IssueSeverity.WARNING }
    val conflicts: List<ValidationIssue> get() = issues.filter { it.severity == IssueSeverity.CONFLICT }
    val canImport: Boolean get() = blockers.isEmpty()
}

/** 统一的课表业务规则与冲突校验器 */
object ScheduleValidator {
    private val hhMmRegex = Regex("^([01]\\d|2[0-3]):[0-5]\\d$")

    fun validate(bundle: ScheduleBundle): ValidationReport {
        val issues = mutableListOf<ValidationIssue>()
        val cfg = bundle.schedule

        if (cfg.name.isBlank() || cfg.name.length > 50) {
            issues += ValidationIssue(IssueSeverity.BLOCKER, "schedule.name", "课表名称须为 1~50 个字符")
        }
        val validStartDate = runCatching { LocalDate.parse(cfg.startDate) }.isSuccess
        if (!validStartDate) {
            issues += ValidationIssue(IssueSeverity.BLOCKER, "schedule.startDate", "开学日期格式须为 YYYY-MM-DD")
        }
        val safeTotalWeeks = cfg.totalWeeks.coerceIn(1, 30)
        if (cfg.totalWeeks !in 1..30) {
            issues += ValidationIssue(IssueSeverity.BLOCKER, "schedule.totalWeeks", "总周数须在 1~30 之间")
        }
        val safeMaxNodes = cfg.maxNodesPerDay.coerceIn(1, 24)
        if (cfg.maxNodesPerDay !in 1..24) {
            issues += ValidationIssue(IssueSeverity.BLOCKER, "schedule.maxNodesPerDay", "每日最大节数须在 1~24 之间")
        }
        val safeWeekStart = if (cfg.weekStartDay == 1 || cfg.weekStartDay == 7) cfg.weekStartDay else {
            issues += ValidationIssue(IssueSeverity.WARNING, "schedule.weekStartDay", "周起始日仅支持 1(周一) 或 7(周日)，已回退为周一")
            1
        }

        // 校验作息时间段
        val normalizedSlots = mutableListOf<TimeSlot>()
        val seenNodes = mutableSetOf<Int>()
        bundle.timeSlots.sortedBy { it.node }.forEachIndexed { idx, slot ->
            val p = "timeSlots[$idx]"
            if (slot.node !in 1..safeMaxNodes) {
                issues += ValidationIssue(IssueSeverity.WARNING, p, "节次 ${slot.node} 超出每日最大节数 $safeMaxNodes，已忽略")
                return@forEachIndexed
            }
            if (!seenNodes.add(slot.node)) {
                issues += ValidationIssue(IssueSeverity.WARNING, p, "节次 ${slot.node} 重复定义，已保留首次定义")
                return@forEachIndexed
            }
            if (!isValidTimeRange(slot.startTime, slot.endTime)) {
                issues += ValidationIssue(IssueSeverity.BLOCKER, p, "第 ${slot.node} 节起止时间格式无效或结束时间早于开始时间")
            } else {
                normalizedSlots += slot
            }
        }

        // 校验课程与排课条目，并执行文件内去重
        val normalizedCourses = mutableListOf<Course>()
        val seenExactFingerprints = mutableSetOf<String>()
        var skippedDuplicates = 0

        bundle.courses.forEachIndexed { cIdx, course ->
            val cPath = "courses[$cIdx]"
            if (course.name.isBlank() || course.name.length > 100) {
                issues += ValidationIssue(IssueSeverity.BLOCKER, "$cPath.name", "课程名称须为 1~100 个字符")
            }
            val safeColor = if (CoursePalette.isValidHexColor(course.colorHex)) {
                course.colorHex
            } else {
                issues += ValidationIssue(IssueSeverity.WARNING, "$cPath.color", "色值 ${course.colorHex} 非法，已自动分配默认色")
                CoursePalette.pickForName(course.name)
            }
            if (course.sessions.isEmpty()) {
                issues += ValidationIssue(IssueSeverity.WARNING, "$cPath.sessions", "课程「${course.name}」不含排课时间，导入后仅在全局列表可见")
            }

            val validSessions = mutableListOf<CourseSession>()
            course.sessions.forEachIndexed { sIdx, session ->
                val sPath = "$cPath.sessions[$sIdx]"
                if (session.dayOfWeek !in 1..7) {
                    issues += ValidationIssue(IssueSeverity.BLOCKER, "$sPath.dayOfWeek", "星期须为 1~7 的整数")
                }
                if (session.isCustomTime) {
                    if (!isValidTimeRange(session.customStartTime, session.customEndTime)) {
                        issues += ValidationIssue(IssueSeverity.BLOCKER, sPath, "自定义起止时间无效（须为 HH:mm 且开始早于结束）")
                    }
                } else {
                    val startN = session.startNode
                    val endN = session.endNode
                    if (startN == null || endN == null || startN !in 1..safeMaxNodes || endN !in startN..safeMaxNodes) {
                        issues += ValidationIssue(
                            IssueSeverity.BLOCKER,
                            sPath,
                            "节次范围无效（startNode=$startN, endNode=$endN，允许 1..$safeMaxNodes）"
                        )
                    }
                }

                val distinctWeeks = session.weeks.distinct().sorted()
                val inRangeWeeks = distinctWeeks.filter { it in 1..safeTotalWeeks }
                if (distinctWeeks.isEmpty()) {
                    issues += ValidationIssue(IssueSeverity.BLOCKER, "$sPath.weeks", "至少需要 1 个有效上课周次")
                } else if (inRangeWeeks.size < distinctWeeks.size) {
                    issues += ValidationIssue(
                        IssueSeverity.WARNING,
                        "$sPath.weeks",
                        "课程「${course.name}」包含超出总周数($safeTotalWeeks)的周次，已自动裁剪"
                    )
                    if (inRangeWeeks.isEmpty()) {
                        issues += ValidationIssue(IssueSeverity.BLOCKER, "$sPath.weeks", "裁剪后无有效上课周次")
                    }
                }

                val normalizedSession = session.copy(weeks = inRangeWeeks)
                val fingerprint = sessionFingerprint(course.name, normalizedSession)
                if (!seenExactFingerprints.add(fingerprint)) {
                    skippedDuplicates++
                    issues += ValidationIssue(
                        IssueSeverity.WARNING,
                        sPath,
                        "检测到完全重复排课「${course.name}」(${WeekUtils.dayOfWeekName(session.dayOfWeek)} ${session.timeLabel()})，已自动去重"
                    )
                } else {
                    validSessions += normalizedSession
                }
            }

            normalizedCourses += course.copy(colorHex = safeColor, sessions = validSessions)
        }

        // L4 同周同时段冲突检测（仅针对按节次排课的课程）
        detectNodeConflicts(normalizedCourses, issues)

        // 校验调休规则（日期合法且同日去重）
        val seenAdjDates = mutableSetOf<String>()
        val normalizedAdjustments = mutableListOf<ScheduleAdjustment>()
        bundle.adjustments.forEachIndexed { idx, adj ->
            val aPath = "adjustments[$idx]"
            val dateStr = adj.date.trim()
            if (runCatching { LocalDate.parse(dateStr) }.isFailure) {
                issues += ValidationIssue(IssueSeverity.WARNING, aPath, "调休规则日期「$dateStr」格式无效，已忽略")
                return@forEachIndexed
            }
            if (!seenAdjDates.add(dateStr)) {
                issues += ValidationIssue(IssueSeverity.WARNING, aPath, "日期 $dateStr 存在重复调休规则，已保留首条")
                return@forEachIndexed
            }
            val safeSourceDate = adj.sourceDate?.trim()?.takeIf {
                it.isNotEmpty() && runCatching { LocalDate.parse(it) }.isSuccess
            }
            val safeSourceDow = adj.sourceDayOfWeek?.takeIf { it in 1..7 }
            normalizedAdjustments += adj.copy(
                date = dateStr,
                sourceDate = safeSourceDate,
                sourceDayOfWeek = safeSourceDow,
                note = adj.note.trim()
            )
        }

        // 校验待办/通知条目（标题非空、颜色合法）
        val normalizedCampusItems = bundle.campusItems.mapNotNull { item ->
            val trimmedTitle = item.title.trim()
            if (trimmedTitle.isEmpty()) return@mapNotNull null
            item.copy(
                title = trimmedTitle,
                courseName = item.courseName.trim(),
                colorHex = if (CoursePalette.isValidHexColor(item.colorHex)) item.colorHex else "#FFCC99",
                content = item.content.trim(),
                remindBeforeMinutes = item.remindBeforeMinutes.coerceAtLeast(0),
                sourceText = item.sourceText.trim()
            )
        }

        val normalizedBundle = bundle.copy(
            schedule = cfg.copy(weekStartDay = safeWeekStart),
            timeSlots = normalizedSlots.ifEmpty { DefaultTimeSlots.standard12().take(safeMaxNodes) },
            courses = normalizedCourses,
            adjustments = normalizedAdjustments,
            campusItems = normalizedCampusItems
        )
        return ValidationReport(
            normalizedBundle = normalizedBundle,
            issues = issues,
            skippedDuplicateCount = skippedDuplicates
        )
    }

    /** 构造完全重复判断指纹 */
    fun sessionFingerprint(courseName: String, s: CourseSession): String {
        val timePart = if (s.isCustomTime) {
            "C:${s.customStartTime}-${s.customEndTime}"
        } else {
            "N:${s.startNode}-${s.endNode}"
        }
        return "${courseName.trim()}|${s.dayOfWeek}|$timePart|${s.weeks.distinct().sorted().joinToString(",")}|${s.location.trim()}"
    }

    private fun detectNodeConflicts(courses: List<Course>, issues: MutableList<ValidationIssue>) {
        // key = "week|day|node" -> first course name
        val occupied = mutableMapOf<String, String>()
        val reportedPairs = mutableSetOf<String>()

        for (course in courses) {
            for (session in course.sessions) {
                if (session.isCustomTime) continue
                val start = session.startNode ?: continue
                val end = session.endNode ?: continue
                for (week in session.weeks) {
                    for (node in start..end) {
                        val key = "$week|${session.dayOfWeek}|$node"
                        val existing = occupied[key]
                        if (existing != null && existing != course.name) {
                            val pairKey = listOf(existing, course.name).sorted().joinToString("|") + "|${session.dayOfWeek}|$node"
                            if (reportedPairs.add(pairKey)) {
                                issues += ValidationIssue(
                                    IssueSeverity.CONFLICT,
                                    "conflict",
                                    "时间冲突：「$existing」与「${course.name}」在第${week}周${WeekUtils.dayOfWeekName(session.dayOfWeek)}第${node}节重叠"
                                )
                            }
                        } else {
                            occupied[key] = course.name
                        }
                    }
                }
            }
        }
    }

    private fun isValidTimeRange(start: String?, end: String?): Boolean {
        if (start.isNullOrBlank() || end.isNullOrBlank()) return false
        if (!hhMmRegex.matches(start) || !hhMmRegex.matches(end)) return false
        return runCatching {
            LocalTime.parse(start).isBefore(LocalTime.parse(end))
        }.getOrDefault(false)
    }
}
