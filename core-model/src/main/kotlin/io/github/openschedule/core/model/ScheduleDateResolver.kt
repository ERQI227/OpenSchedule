package io.github.openschedule.core.model

import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** 指定自然日经调休/放假规则解析后的排课上下文 */
data class ResolvedScheduleDay(
    val date: LocalDate,
    val isHoliday: Boolean,
    val adjustment: ScheduleAdjustment?,
    val effectiveWeek: Int,
    val effectiveDayOfWeek: Int,
    /** 短徽标（如「休」「补周一」），用于周课表表头和长图 */
    val badgeLabel: String?,
    /** 完整提示文案（如「国庆放假 · 当日停课」），用于今日课表与横幅 */
    val detailLabel: String?,
    /** 是否超出本学期起止周范围（如寒暑假或开学前，且当日无调休补课） */
    val isOutOfTerm: Boolean = false
)

/** 解析后的单条当日生效课程（已结合调休、单节微调、节次时间与自定义时间） */
data class ResolvedCourseSession(
    val course: Course,
    val session: CourseSession,
    val startTimeStr: String,
    val endTimeStr: String,
    val startTime: LocalTime,
    val endTime: LocalTime,
    val teacher: String,
    val location: String,
    /** 单节微调角标（如「临调」「加课」），普通课程为 null */
    val overrideBadge: String? = null,
    /** 命中的单节微调记录 ID（用于一键撤销微调或删除临时加课） */
    val overrideId: Long? = null
)

/**
 * 全应用统一的日期排课解析器（Single Source of Truth）：
 * 周课表、今日课表、桌面小组件、课前/早晚提醒、.ics 日历导出、课表长图均共用此处逻辑，
 * 保证「放假停课」与「调休补课」一次配置、处处严格一致。
 */
object ScheduleDateResolver {

    /**
     * 计算第 1 周的第 1 天基准日期（严格与 weekStartDay 对齐）：
     * - weekStartDay == 1（周一）：返回开学日所在周的周一；
     * - weekStartDay == 7（周日）：返回开学日所在周的周日（周一之前 1 天，周日当天偏移 0）。
     */
    fun week1StartDate(startDateStr: String, weekStartDay: Int = 1): LocalDate? {
        val start = runCatching { LocalDate.parse(startDateStr) }.getOrNull() ?: return null
        val startDow = start.dayOfWeek.value // 1=周一..7=周日
        return if (weekStartDay == 7) {
            val daysSinceSunday = startDow % 7 // 周日=0, 周一=1, ..., 周六=6
            start.minusDays(daysSinceSunday.toLong())
        } else {
            start.minusDays((startDow - 1).toLong())
        }
    }

    /** 计算指定学期第 [week] 周中，星期 [dayOfWeek]（1=周一..7=周日）对应的自然日 */
    fun dateForWeekAndDay(schedule: ScheduleConfig, week: Int, dayOfWeek: Int): LocalDate? {
        val week1Start = week1StartDate(schedule.startDate, schedule.weekStartDay) ?: return null
        val safeWeek = week.coerceAtLeast(1)
        val safeDow = dayOfWeek.coerceIn(1, 7)
        val offsetInWeek = if (schedule.weekStartDay == 7) {
            (safeDow % 7).toLong() // 周日=0, 周一=1..周六=6
        } else {
            (safeDow - 1).toLong() // 周一=0..周日=6
        }
        return week1Start.plusDays((safeWeek - 1L) * 7L + offsetInWeek)
    }

    /** 计算某自然日在当前学期中的原始周次（未夹逼，支持判断开学前 <=0 与假期 >totalWeeks） */
    fun rawWeekIndex(startDateStr: String, date: LocalDate, weekStartDay: Int = 1): Int? {
        val week1Start = week1StartDate(startDateStr, weekStartDay) ?: return null
        val days = ChronoUnit.DAYS.between(week1Start, date)
        return Math.floorDiv(days, 7L).toInt() + 1
    }

    /** 解析某自然日的放假/调休状态与实际应上的周次/星期几 */
    fun resolveDay(bundle: ScheduleBundle, date: LocalDate): ResolvedScheduleDay {
        val dateStr = date.toString()
        val adjustment = bundle.adjustments.firstOrNull { it.date == dateStr }
        val totalWeeks = bundle.schedule.totalWeeks.coerceAtLeast(1)
        val weekStartDay = bundle.schedule.weekStartDay
        val rawNormalWeek = rawWeekIndex(bundle.schedule.startDate, date, weekStartDay) ?: 1
        val normalOutOfTerm = rawNormalWeek !in 1..totalWeeks
        val normalDow = date.dayOfWeek.value

        if (adjustment == null) {
            return ResolvedScheduleDay(
                date = date,
                isHoliday = false,
                adjustment = null,
                effectiveWeek = rawNormalWeek,
                effectiveDayOfWeek = normalDow,
                badgeLabel = null,
                detailLabel = null,
                isOutOfTerm = normalOutOfTerm
            )
        }

        return when (adjustment.type) {
            AdjustmentType.HOLIDAY -> {
                val notePrefix = adjustment.note.trim().ifBlank { "节假日放假" }
                ResolvedScheduleDay(
                    date = date,
                    isHoliday = true,
                    adjustment = adjustment,
                    effectiveWeek = rawNormalWeek,
                    effectiveDayOfWeek = normalDow,
                    badgeLabel = "休",
                    detailLabel = "$notePrefix · 当日停课",
                    isOutOfTerm = normalOutOfTerm
                )
            }

            AdjustmentType.SWAP_DAY -> {
                val parsedSource = adjustment.sourceDate
                    ?.takeIf { it.isNotBlank() }
                    ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                val effectiveWeek = if (parsedSource != null) {
                    rawWeekIndex(bundle.schedule.startDate, parsedSource, weekStartDay) ?: rawNormalWeek
                } else {
                    rawNormalWeek
                }
                val effectiveOutOfTerm = effectiveWeek !in 1..totalWeeks
                val effectiveDow = parsedSource?.dayOfWeek?.value
                    ?: adjustment.sourceDayOfWeek?.coerceIn(1, 7)
                    ?: normalDow
                val dowName = WeekUtils.dayOfWeekName(effectiveDow)
                val shortDow = dowName.removePrefix("周")
                val notePrefix = adjustment.note.trim().ifBlank { "调休补课" }
                val sourceDesc = if (parsedSource != null) {
                    "${parsedSource.monthValue}/${parsedSource.dayOfMonth}（第${effectiveWeek}周${dowName}）"
                } else {
                    "第${effectiveWeek}周${dowName}"
                }
                ResolvedScheduleDay(
                    date = date,
                    isHoliday = false,
                    adjustment = adjustment,
                    effectiveWeek = effectiveWeek,
                    effectiveDayOfWeek = effectiveDow,
                    badgeLabel = "补$shortDow",
                    detailLabel = "$notePrefix · 改上${sourceDesc}课程",
                    isOutOfTerm = effectiveOutOfTerm
                )
            }
        }
    }

    /** 获取指定自然日实际生效的全部课程（已应用放假停课、整天调休与单节临时微调，按上课时间升序排列） */
    fun activeSessionsForDate(
        bundle: ScheduleBundle,
        date: LocalDate,
        respectCurrentWeek: Boolean = true
    ): List<ResolvedCourseSession> {
        val resolved = resolveDay(bundle, date)
        val dateStr = date.toString()
        val dayOverrides = bundle.courseOverrides.filter { it.date.trim() == dateStr }
        val slotByNode = bundle.timeSlots.associateBy { it.node }

        fun resolveTimeBounds(
            isCustomTime: Boolean,
            startNode: Int?,
            endNode: Int?,
            customStartTime: String?,
            customEndTime: String?
        ): Triple<String, String, Pair<LocalTime, LocalTime>> {
            val startStr = if (isCustomTime) {
                customStartTime?.takeIf { it.isNotBlank() } ?: "08:00"
            } else {
                slotByNode[startNode ?: 1]?.startTime ?: "08:00"
            }
            val endStr = if (isCustomTime) {
                customEndTime?.takeIf { it.isNotBlank() } ?: "09:40"
            } else {
                slotByNode[endNode ?: (startNode ?: 1)]?.endTime ?: startStr
            }
            val startTime = runCatching { LocalTime.parse(startStr) }.getOrDefault(LocalTime.of(8, 0))
            val endTime = runCatching { LocalTime.parse(endStr) }.getOrDefault(startTime.plusMinutes(45))
            return Triple(startStr, endStr, startTime to endTime)
        }

        val result = mutableListOf<ResolvedCourseSession>()

        // 1. 常规课表与整日调休课程（放假或超出学期范围时跳过常规课）
        val skipRegular = resolved.isHoliday || (respectCurrentWeek && resolved.isOutOfTerm)
        if (!skipRegular) {
            val cancels = dayOverrides.filter { it.type == CourseOverrideType.CANCEL_ONCE }
            val modifies = dayOverrides.filter { it.type == CourseOverrideType.MODIFY_ONCE }

            for (course in bundle.courses) {
                for (session in course.sessions) {
                    if (session.dayOfWeek != resolved.effectiveDayOfWeek) continue
                    if (respectCurrentWeek && !session.isActiveInWeek(resolved.effectiveWeek)) continue

                    // 1a. 单次停课命中则直接跳过
                    val isCancelled = cancels.any { ov -> matchesOverrideTarget(ov, course, session) }
                    if (isCancelled) continue

                    // 1b. 单次微调（换教室/改节次/改教师）
                    val mod = modifies.lastOrNull { ov -> matchesOverrideTarget(ov, course, session) }
                    val effectiveSession = if (mod != null) {
                        val changedTime = mod.isCustomTime || mod.newStartNode != null || mod.newEndNode != null
                        if (changedTime) {
                            session.copy(
                                isCustomTime = mod.isCustomTime,
                                startNode = if (mod.isCustomTime) null else (mod.newStartNode ?: session.startNode),
                                endNode = if (mod.isCustomTime) null else (mod.newEndNode ?: mod.newStartNode ?: session.endNode),
                                customStartTime = if (mod.isCustomTime) mod.customStartTime else null,
                                customEndTime = if (mod.isCustomTime) mod.customEndTime else null,
                                location = mod.newLocation.ifBlank { session.location },
                                teacherOverride = mod.newTeacher.ifBlank { session.teacherOverride }
                            )
                        } else {
                            session.copy(
                                location = mod.newLocation.ifBlank { session.location },
                                teacherOverride = mod.newTeacher.ifBlank { session.teacherOverride }
                            )
                        }
                    } else {
                        session
                    }

                    val (startStr, endStr, timePair) = resolveTimeBounds(
                        isCustomTime = effectiveSession.isCustomTime,
                        startNode = effectiveSession.startNode,
                        endNode = effectiveSession.endNode,
                        customStartTime = effectiveSession.customStartTime,
                        customEndTime = effectiveSession.customEndTime
                    )

                    result += ResolvedCourseSession(
                        course = course,
                        session = effectiveSession,
                        startTimeStr = startStr,
                        endTimeStr = endStr,
                        startTime = timePair.first,
                        endTime = timePair.second,
                        teacher = effectiveSession.teacherOverride.ifBlank { course.teacher }.trim(),
                        location = effectiveSession.location.trim(),
                        overrideBadge = if (mod != null) "临调" else null,
                        overrideId = mod?.id
                    )
                }
            }
        }

        // 2. 单次临时加课（EXTRA_ONCE：用户显式指定在该日期补课，即便原本无课或假期也生效）
        val extras = dayOverrides.filter { it.type == CourseOverrideType.EXTRA_ONCE }
        for (extra in extras) {
            val cleanName = extra.courseName.trim()
            if (cleanName.isBlank()) continue
            val matchedCourse = bundle.courses.firstOrNull { it.name.trim().equals(cleanName, ignoreCase = true) }
            val resolvedColor = extra.colorHex.takeIf { CoursePalette.isValidHexColor(it) }
                ?: matchedCourse?.colorHex?.takeIf { CoursePalette.isValidHexColor(it) }
                ?: CoursePalette.pickForName(cleanName)
            val weekForDate = resolved.effectiveWeek.coerceAtLeast(1)
            val syntheticSession = CourseSession(
                id = -extra.id.coerceAtLeast(1L),
                dayOfWeek = date.dayOfWeek.value,
                isCustomTime = extra.isCustomTime,
                startNode = if (extra.isCustomTime) null else (extra.newStartNode ?: 1),
                endNode = if (extra.isCustomTime) null else (extra.newEndNode ?: extra.newStartNode ?: 2),
                customStartTime = if (extra.isCustomTime) extra.customStartTime else null,
                customEndTime = if (extra.isCustomTime) extra.customEndTime else null,
                weeks = listOf(weekForDate),
                location = extra.newLocation.trim(),
                teacherOverride = extra.newTeacher.trim()
            )
            val syntheticCourse = matchedCourse ?: Course(
                id = -extra.id.coerceAtLeast(1L),
                name = cleanName,
                teacher = extra.newTeacher.trim(),
                colorHex = resolvedColor,
                note = extra.note.trim(),
                sessions = listOf(syntheticSession)
            )
            val (startStr, endStr, timePair) = resolveTimeBounds(
                isCustomTime = syntheticSession.isCustomTime,
                startNode = syntheticSession.startNode,
                endNode = syntheticSession.endNode,
                customStartTime = syntheticSession.customStartTime,
                customEndTime = syntheticSession.customEndTime
            )
            result += ResolvedCourseSession(
                course = syntheticCourse,
                session = syntheticSession,
                startTimeStr = startStr,
                endTimeStr = endStr,
                startTime = timePair.first,
                endTime = timePair.second,
                teacher = extra.newTeacher.ifBlank { matchedCourse?.teacher.orEmpty() }.trim(),
                location = extra.newLocation.trim(),
                overrideBadge = "加课",
                overrideId = extra.id
            )
        }

        return result.sortedWith(compareBy<ResolvedCourseSession> { it.startTime }.thenBy { it.course.name })
    }

    private fun matchesOverrideTarget(
        ov: CourseOverride,
        course: Course,
        session: CourseSession
    ): Boolean {
        if (!course.name.trim().equals(ov.courseName.trim(), ignoreCase = true)) return false
        if (ov.targetStartNode != null && session.startNode != ov.targetStartNode) return false
        if (ov.targetEndNode != null && session.endNode != ov.targetEndNode) return false
        return true
    }

    /**
     * 将任意排课条目（标准节次或自定义 HH:mm-HH:mm）换算到周课表网格的视觉起止节次（1..maxNodes），
     * 让自定义时间课程在周课表网格、重叠抽屉与导出长图中均能精准落位、不再隐身。
     */
    fun resolveVisualNodeRange(
        session: CourseSession,
        timeSlots: List<TimeSlot>,
        maxNodes: Int
    ): IntRange {
        val safeMax = maxNodes.coerceAtLeast(1)
        if (!session.isCustomTime) {
            val s = (session.startNode ?: 1).coerceIn(1, safeMax)
            val e = (session.endNode ?: s).coerceIn(s, safeMax)
            return s..e
        }

        val customStart = session.customStartTime?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
        val customEnd = session.customEndTime?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
        if (customStart == null || customEnd == null || !customStart.isBefore(customEnd)) {
            return 1..1
        }

        val parsedSlots = timeSlots
            .filter { it.node in 1..safeMax }
            .sortedBy { it.node }
            .mapNotNull { slot ->
                val st = runCatching { LocalTime.parse(slot.startTime) }.getOrNull() ?: return@mapNotNull null
                val et = runCatching { LocalTime.parse(slot.endTime) }.getOrNull() ?: return@mapNotNull null
                Triple(slot.node, st, et)
            }
        if (parsedSlots.isEmpty()) return 1..1

        // 1. 优先匹配所有与 [customStart, customEnd] 有时间交集的节次
        val overlappingNodes = parsedSlots.filter { (_, st, et) ->
            st.isBefore(customEnd) && et.isAfter(customStart)
        }.map { it.first }
        if (overlappingNodes.isNotEmpty()) {
            return overlappingNodes.first()..overlappingNodes.last()
        }

        // 2. 若落在课间/午休/晚间越界，按最近节次吸附，并根据时长推算跨节数
        val nearest = parsedSlots.minByOrNull { (_, st, _) ->
            kotlin.math.abs(ChronoUnit.MINUTES.between(st, customStart))
        } ?: return 1..1
        val durationMin = ChronoUnit.MINUTES.between(customStart, customEnd).coerceAtLeast(30)
        val estimatedSpan = ((durationMin + 25) / 50).toInt().coerceAtLeast(1)
        val startNode = nearest.first.coerceIn(1, safeMax)
        val endNode = (startNode + estimatedSpan - 1).coerceIn(startNode, safeMax)
        return startNode..endNode
    }
}
